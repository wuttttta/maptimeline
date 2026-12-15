package io.github.wuttttta.maptimeline.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

/** Day key in the device's local timezone, e.g. "2026-09-01". */
private val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

private fun groupByDay(entries: List<TimelineEntry>): SortedMap<String, List<TimelineEntry>> {
    val map = TreeMap<String, MutableList<TimelineEntry>>(compareByDescending { it })
    for (e in entries) map.getOrPut(dayFormat.format(e.startMs)) { mutableListOf() }.add(e)
    return map
}

class MapTimelineViewModel(private val appContext: Context) : ViewModel() {
    private val repository = TimelineRepository(appContext)

    private val _selectedDay = MutableStateFlow<String?>(null)
    val selectedDay: StateFlow<String?> = _selectedDay.asStateFlow()

    private val _importState = MutableStateFlow<ImportState>(ImportState.Idle)
    val importState: StateFlow<ImportState> = _importState.asStateFlow()

    /** All entries grouped by local day, most recent day first. */
    val entriesByDay: StateFlow<SortedMap<String, List<TimelineEntry>>> =
        repository.entries
            .map { groupByDay(it) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, groupByDay(emptyList()))

    init {
        repository.loadFromDisk()
    }

    fun selectDay(day: String?) {
        _selectedDay.value = day
    }

    fun importFile(uri: Uri, looksLikeZip: Boolean) {
        _importState.value = ImportState.Loading
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    appContext.contentResolver.openInputStream(uri)?.use { input ->
                        if (looksLikeZip) TakeoutParser.parseZip(input) else OnDeviceParser.parse(input)
                    } ?: error("Could not open the selected file")
                }
            }
            result.onSuccess { r ->
                val before = repository.entries.value.size
                repository.merge(r.entries)
                val after = repository.entries.value.size
                _importState.value = ImportState.Done(after - before, r.warnings)
            }.onFailure { e ->
                _importState.value = ImportState.Failed(e.message ?: "Import failed")
            }
        }
    }

    fun clearImportState() {
        _importState.value = ImportState.Idle
    }

    fun clearAllData() {
        repository.clear()
    }

    fun export(format: ExportFormat, onlySelectedDay: Boolean, uri: Uri, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val all = repository.entries.value
                    val list = if (onlySelectedDay && _selectedDay.value != null) {
                        all.filter { dayFormat.format(it.startMs) == _selectedDay.value }
                    } else all
                    appContext.contentResolver.openOutputStream(uri)?.use { out -> Exporters.write(format, list, out) }
                        ?: error("Could not open output file")
                }.isSuccess
            }
            onDone(ok)
        }
    }
}
