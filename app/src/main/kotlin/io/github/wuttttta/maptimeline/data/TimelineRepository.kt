package io.github.wuttttta.maptimeline.data

import android.content.Context
import io.github.wuttttta.maptimeline.model.GeoPoint
import io.github.wuttttta.maptimeline.model.TimelineEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Keeps every imported entry in one local cache file (no server, nothing uploaded — the whole
 * point of this app, same as the web sibling). Importing again merges in, rather than replaces:
 * the newest entry wins when two share a kind and the same start minute, so re-importing an
 * overlapping export (e.g. a newer on-device Timeline.json after an older Takeout zip) only adds
 * what is actually new.
 */
class TimelineRepository(context: Context) {
    private val cacheFile = File(context.filesDir, "timeline_cache.json")
    private val _entries = MutableStateFlow<List<TimelineEntry>>(emptyList())
    val entries: StateFlow<List<TimelineEntry>> = _entries.asStateFlow()

    fun loadFromDisk() {
        if (!cacheFile.exists()) return
        _entries.value = decode(cacheFile.readText())
    }

    /** Merges [newEntries] into the store (by kind + start-minute) and persists the result. */
    fun merge(newEntries: List<TimelineEntry>) {
        val byKey = LinkedHashMap<String, TimelineEntry>()
        for (e in _entries.value) byKey[key(e)] = e
        for (e in newEntries) byKey[key(e)] = e
        val merged = byKey.values.sortedBy { it.startMs }
        _entries.value = merged
        cacheFile.writeText(encode(merged))
    }

    fun clear() {
        _entries.value = emptyList()
        cacheFile.delete()
    }

    private fun key(e: TimelineEntry): String {
        val kind = if (e is TimelineEntry.Visit) "v" else "a"
        return "$kind:${e.startMs / 60_000}"
    }

    private fun encode(list: List<TimelineEntry>): String {
        val arr = JSONArray()
        for (e in list) {
            val o = JSONObject()
            o.put("start", e.startMs)
            o.put("end", e.endMs)
            when (e) {
                is TimelineEntry.Visit -> {
                    o.put("kind", "visit")
                    o.put("lat", e.lat); o.put("lng", e.lng)
                    o.put("name", e.name); o.put("placeId", e.placeId)
                    o.put("address", e.address); o.put("semanticType", e.semanticType)
                }
                is TimelineEntry.Activity -> {
                    o.put("kind", "activity")
                    o.put("activityType", e.activityType)
                    o.put("distance", e.distanceMeters)
                    val pathArr = JSONArray()
                    for (p in e.path) {
                        val po = JSONObject()
                        po.put("lat", p.lat); po.put("lng", p.lng)
                        if (p.atMs != null) po.put("t", p.atMs)
                        pathArr.put(po)
                    }
                    o.put("path", pathArr)
                }
            }
            arr.put(o)
        }
        return arr.toString()
    }

    private fun decode(text: String): List<TimelineEntry> {
        val arr = JSONArray(text)
        val out = mutableListOf<TimelineEntry>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val start = o.getLong("start")
            val end = o.getLong("end")
            when (o.getString("kind")) {
                "visit" -> out += TimelineEntry.Visit(
                    start, end, o.getDouble("lat"), o.getDouble("lng"),
                    o.optString("name"), o.optString("placeId"), o.optString("address"), o.optString("semanticType"),
                )
                "activity" -> {
                    val pathArr = o.getJSONArray("path")
                    val path = (0 until pathArr.length()).map { j ->
                        val po = pathArr.getJSONObject(j)
                        GeoPoint(po.getDouble("lat"), po.getDouble("lng"), if (po.has("t")) po.getLong("t") else null)
                    }
                    out += TimelineEntry.Activity(
                        start, end, o.optString("activityType", "UNKNOWN"),
                        if (o.isNull("distance")) null else o.optDouble("distance"), path,
                    )
                }
            }
        }
        return out
    }
}
