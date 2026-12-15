package io.github.wuttttta.maptimeline.data

import android.content.Context
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.google.gson.stream.JsonWriter
import io.github.wuttttta.maptimeline.model.GeoPoint
import io.github.wuttttta.maptimeline.model.TimelineEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Two local sets, both kept only on this phone:
 *  - the website's data (replaced as a whole on every sync, so a rebuilt site drops what it dropped)
 *  - files imported by hand (merged in: the newest import wins on the same kind + start minute)
 * The app shows both together, imports winning where they overlap the website's data.
 *
 * Files are written and read as streams: the full history is tens of MB, too big for one string.
 */
class TimelineRepository(context: Context) {
    private val siteFile = File(context.filesDir, "site_cache.json")
    private val importFile = File(context.filesDir, "timeline_cache.json") // name kept from v1.0.2
    private var site: List<TimelineEntry> = emptyList()
    private var imported: List<TimelineEntry> = emptyList()

    private val _entries = MutableStateFlow<List<TimelineEntry>>(emptyList())
    val entries: StateFlow<List<TimelineEntry>> = _entries.asStateFlow()

    val hasSiteData: Boolean get() = site.isNotEmpty()

    fun loadFromDisk() {
        site = read(siteFile)
        imported = read(importFile)
        publish()
    }

    fun replaceSiteData(list: List<TimelineEntry>) {
        write(siteFile, list)
        site = list
        publish()
    }

    /** Returns how many entries were new or changed. */
    fun mergeImport(newEntries: List<TimelineEntry>): Int {
        val byKey = LinkedHashMap<String, TimelineEntry>()
        for (e in imported) byKey[key(e)] = e
        var changed = 0
        for (e in newEntries) if (byKey.put(key(e), e) != e) changed++
        val merged = byKey.values.sortedBy { it.startMs }
        write(importFile, merged)
        imported = merged
        publish()
        return changed
    }

    fun clear() {
        site = emptyList(); imported = emptyList()
        siteFile.delete(); importFile.delete()
        publish()
    }

    private fun publish() {
        val byKey = LinkedHashMap<String, TimelineEntry>()
        for (e in site) byKey[key(e)] = e
        for (e in imported) byKey[key(e)] = e
        _entries.value = byKey.values.sortedBy { it.startMs }
    }

    private fun key(e: TimelineEntry): String {
        val kind = if (e is TimelineEntry.Visit) "v" else "a"
        return "$kind:${e.startMs / 60_000}"
    }

    private fun write(file: File, list: List<TimelineEntry>) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        JsonWriter(tmp.bufferedWriter()).use { w ->
            w.beginArray()
            for (e in list) {
                w.beginObject()
                w.name("start").value(e.startMs)
                w.name("end").value(e.endMs)
                when (e) {
                    is TimelineEntry.Visit -> {
                        w.name("kind").value("visit")
                        w.name("lat").value(e.lat)
                        w.name("lng").value(e.lng)
                        w.name("name").value(e.name)
                        w.name("placeId").value(e.placeId)
                        w.name("address").value(e.address)
                        w.name("semanticType").value(e.semanticType)
                    }
                    is TimelineEntry.Activity -> {
                        w.name("kind").value("activity")
                        w.name("activityType").value(e.activityType)
                        if (e.distanceMeters != null && e.distanceMeters.isFinite()) w.name("distance").value(e.distanceMeters)
                        w.name("path").beginArray()
                        for (p in e.path) {
                            w.beginObject()
                            w.name("lat").value(p.lat)
                            w.name("lng").value(p.lng)
                            if (p.atMs != null) w.name("t").value(p.atMs)
                            w.endObject()
                        }
                        w.endArray()
                    }
                }
                w.endObject()
            }
            w.endArray()
        }
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    private fun read(file: File): List<TimelineEntry> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val out = ArrayList<TimelineEntry>()
            JsonReader(file.bufferedReader()).use { r ->
                r.beginArray()
                while (r.hasNext()) readEntry(r)?.let { out += it }
                r.endArray()
            }
            out
        }.getOrElse { emptyList() } // a corrupt cache is dropped, not a crash loop
    }

    private fun readEntry(r: JsonReader): TimelineEntry? {
        var start = 0L; var end = 0L; var kind = ""
        var lat = 0.0; var lng = 0.0
        var name = ""; var placeId = ""; var address = ""; var semanticType = ""
        var activityType = "UNKNOWN"; var distance: Double? = null
        val path = ArrayList<GeoPoint>()
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "start" -> start = r.nextLong()
                "end" -> end = r.nextLong()
                "kind" -> kind = r.nextString()
                "lat" -> lat = r.nextDouble()
                "lng" -> lng = r.nextDouble()
                "name" -> name = r.nextString()
                "placeId" -> placeId = r.nextString()
                "address" -> address = r.nextString()
                "semanticType" -> semanticType = r.nextString()
                "activityType" -> activityType = r.nextString()
                "distance" -> { if (r.peek() == JsonToken.NULL) r.nextNull() else distance = r.nextDouble() }
                "path" -> {
                    r.beginArray()
                    while (r.hasNext()) {
                        var plat = 0.0; var plng = 0.0; var t: Long? = null
                        r.beginObject()
                        while (r.hasNext()) {
                            when (r.nextName()) {
                                "lat" -> plat = r.nextDouble()
                                "lng" -> plng = r.nextDouble()
                                "t" -> t = r.nextLong()
                                else -> r.skipValue()
                            }
                        }
                        r.endObject()
                        path += GeoPoint(plat, plng, t)
                    }
                    r.endArray()
                }
                else -> r.skipValue()
            }
        }
        r.endObject()
        return when (kind) {
            "visit" -> TimelineEntry.Visit(start, end, lat, lng, name, placeId, address, semanticType)
            "activity" -> TimelineEntry.Activity(start, end, activityType, distance, path)
            else -> null
        }
    }
}
