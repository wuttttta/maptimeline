package io.github.wuttttta.maptimeline.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.wuttttta.maptimeline.data.SiteBundle
import io.github.wuttttta.maptimeline.data.TimelineRepository
import io.github.wuttttta.maptimeline.export.ExportFormat
import io.github.wuttttta.maptimeline.export.Exporters
import io.github.wuttttta.maptimeline.model.TimelineEntry
import io.github.wuttttta.maptimeline.parse.OnDeviceParser
import io.github.wuttttta.maptimeline.parse.TakeoutParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.SortedMap
import java.util.TreeMap

sealed class ImportState {
    object Idle : ImportState()
    object Loading : ImportState()
    data class Done(val addedOrUpdated: Int, val warnings: List<String>) : ImportState()
    data class Failed(val message: String) : ImportState()
}

/** The website (cryptid11/timeline) whose encrypted data.enc the app loads. */
sealed class SiteState {
    object NotConnected : SiteState()
    data class Working(val step: String) : SiteState()
    object Connected : SiteState()
    /** [connected]: a key is saved and only this check failed (e.g. offline); else the key was refused. */
    data class Failed(val message: String, val connected: Boolean) : SiteState()
}

private fun dayKeyFormat() = SimpleDateFormat("yyyy-MM-dd", Locale.US) // not thread-safe: one per use

private fun groupByDay(entries: List<TimelineEntry>): SortedMap<String, List<TimelineEntry>> {
    val fmt = dayKeyFormat()
    val map = TreeMap<String, List<TimelineEntry>>(compareByDescending { it })
    for ((day, list) in entries.groupBy { fmt.format(it.startMs) }) map[day] = list
    return map
}

class MapTimelineViewModel(private val appContext: Context) : ViewModel() {
    private val repository = TimelineRepository(appContext)
    private val prefs = appContext.getSharedPreferences("site", Context.MODE_PRIVATE)

    private val _selectedDay = MutableStateFlow<String?>(null)
    val selectedDay: StateFlow<String?> = _selectedDay.asStateFlow()

    private val _importState = MutableStateFlow<ImportState>(ImportState.Idle)
    val importState: StateFlow<ImportState> = _importState.asStateFlow()

    private val _siteState = MutableStateFlow<SiteState>(SiteState.NotConnected)
    val siteState: StateFlow<SiteState> = _siteState.asStateFlow()

    /** All entries grouped by local day, most recent day first. */
    val entriesByDay: StateFlow<SortedMap<String, List<TimelineEntry>>> =
        repository.entries
            .map { groupByDay(it) }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.Eagerly, groupByDay(emptyList()))

    init {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repository.loadFromDisk() }
            savedTarget()?.let { sync(it, force = false, saveKey = false) }
        }
    }

    private fun savedTarget(): SiteBundle.Target? {
        val secret = prefs.getString("secret", null) ?: return null
        val url = prefs.getString("url", null) ?: "${SiteBundle.DEFAULT_SITE}/data.enc"
        return SiteBundle.Target(url, secret)
    }

    /** [input]: the key, or the website link with the key after '#'. */
    fun connectSite(input: String) {
        val target = SiteBundle.parseInput(input)
        if (target == null) {
            _siteState.value = SiteState.Failed("Paste the key, or the full link including the part after #", connected = false)
            return
        }
        viewModelScope.launch { sync(target, force = true, saveKey = true) }
    }

    fun syncSite() {
        val target = savedTarget() ?: return
        viewModelScope.launch { sync(target, force = true, saveKey = false) }
    }

    /** Forgets the key; data already loaded stays until "Clear all data". */
    fun disconnectSite() {
        prefs.edit().clear().apply()
        _siteState.value = SiteState.NotConnected
    }

    private suspend fun sync(target: SiteBundle.Target, force: Boolean, saveKey: Boolean) {
        if (_siteState.value is SiteState.Working) return
        _siteState.value = SiteState.Working("Checking the website…")
        // Without local data the ETag means nothing: download even if the site did not change.
        val etag = if (force || !repository.hasSiteData) null else prefs.getString("etag", null)
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val (blob, newEtag) = download(target.dataUrl, etag) ?: return@runCatching null
                _siteState.value = SiteState.Working("Unlocking ${blob.size / 1_000_000} MB…")
                val gzip = SiteBundle.decrypt(blob, target.secret)
                _siteState.value = SiteState.Working("Reading your timeline…")
                val parsed = SiteBundle.parse(ByteArrayInputStream(gzip))
                repository.replaceSiteData(parsed.entries)
                newEtag
            }
        }
        result.onSuccess { newEtag ->
            with(prefs.edit()) {
                if (saveKey) { putString("secret", target.secret); putString("url", target.dataUrl) }
                if (newEtag != null) putString("etag", newEtag)
                apply()
            }
            _siteState.value = SiteState.Connected
        }.onFailure { e ->
            val refused = e is SiteBundle.WrongKeyException
            if (refused && !saveKey) prefs.edit().clear().apply() // the site was rebuilt with a new key
            _siteState.value = SiteState.Failed(
                if (refused) e.message!! else "Couldn't load the website's data: ${e.message ?: e.javaClass.simpleName}",
                connected = !refused && savedTarget() != null,
            )
        }
    }

    /** Null when the server says the data is unchanged (304). */
    private fun download(url: String, etag: String?): Pair<ByteArray, String?>? {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 60_000
        if (etag != null) conn.setRequestProperty("If-None-Match", etag)
        try {
            return when (val code = conn.responseCode) {
                HttpURLConnection.HTTP_NOT_MODIFIED -> null
                HttpURLConnection.HTTP_OK -> conn.inputStream.use { it.readBytes() } to conn.getHeaderField("ETag")
                else -> error("the website answered HTTP $code")
            }
        } finally {
            conn.disconnect()
        }
    }

    fun selectDay(day: String?) {
        _selectedDay.value = day
    }

    fun importFile(uri: Uri, looksLikeZip: Boolean) {
        _importState.value = ImportState.Loading
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val r = appContext.contentResolver.openInputStream(uri)?.use { input ->
                        if (looksLikeZip) TakeoutParser.parseZip(input) else OnDeviceParser.parse(input)
                    } ?: error("Could not open the selected file")
                    repository.mergeImport(r.entries) to r.warnings
                }
            }
            result.onSuccess { (changed, warnings) ->
                _importState.value = ImportState.Done(changed, warnings)
            }.onFailure { e ->
                _importState.value = ImportState.Failed(e.message ?: "Import failed")
            }
        }
    }

    fun clearImportState() {
        _importState.value = ImportState.Idle
    }

    fun clearSiteError() {
        val s = _siteState.value
        if (s is SiteState.Failed) _siteState.value = if (s.connected) SiteState.Connected else SiteState.NotConnected
    }

    /** Clears every entry; the website key stays, so "Sync from website" can load it again. */
    fun clearAllData() {
        viewModelScope.launch(Dispatchers.IO) { repository.clear() }
        prefs.edit().remove("etag").apply()
    }

    fun export(format: ExportFormat, onlySelectedDay: Boolean, uri: Uri, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val all = repository.entries.value
                    val day = _selectedDay.value ?: entriesByDay.value.keys.firstOrNull()
                    val list = if (onlySelectedDay && day != null) {
                        val fmt = dayKeyFormat()
                        all.filter { fmt.format(it.startMs) == day }
                    } else all
                    appContext.contentResolver.openOutputStream(uri)?.use { out -> Exporters.write(format, list, out) }
                        ?: error("Could not open output file")
                }.isSuccess
            }
            onDone(ok)
        }
    }
}
