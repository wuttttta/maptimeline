package io.github.wuttttta.maptimeline.parse

import io.github.wuttttta.maptimeline.model.GeoPoint
import io.github.wuttttta.maptimeline.model.ImportResult
import io.github.wuttttta.maptimeline.model.TimelineEntry
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Parses the OLD Google Takeout format: a zip containing
 * "Location History (Timeline)/Semantic Location History/<year>/<YEAR>_<MONTH>.json" files, each
 * `{"timelineObjects": [{"placeVisit": {...}} | {"activitySegment": {...}}, ...]}`.
 *
 * This is the complete format for anything exported before Google moved Timeline on-device in
 * 2024 (see OnDeviceParser for the format that replaced it).
 */
object TakeoutParser {
    private val monthFileName = Regex("""\d{4}_[A-Za-z]+\.json$""")

    fun parseZip(input: InputStream): ImportResult {
        val entries = mutableListOf<TimelineEntry>()
        var monthFiles = 0
        var skipped = 0
        ZipInputStream(input).use { zip ->
            var ze = zip.nextEntry
            while (ze != null) {
                val name = ze.name
                if (!ze.isDirectory && name.contains("Semantic Location History") && monthFileName.containsMatchIn(name)) {
                    monthFiles++
                    try {
                        val json = JSONObject(zip.readBytes().decodeToString())
                        val (parsed, bad) = parseTimelineObjects(json.optJSONArray("timelineObjects") ?: JSONArray())
                        entries += parsed
                        skipped += bad
                    } catch (_: Exception) {
                        skipped++
                    }
                }
                zip.closeEntry()
                ze = zip.nextEntry
            }
        }
        val warnings = buildList {
            if (monthFiles == 0) add("No \"Semantic Location History\" monthly files found in this zip")
            if (skipped > 0) add("$skipped entr(y/ies) could not be parsed and were skipped")
        }
        return ImportResult(entries.sortedBy { it.startMs }, "Takeout export (${monthFiles} month file(s))", warnings)
    }

    private fun parseTimelineObjects(objects: JSONArray): Pair<List<TimelineEntry>, Int> {
        val out = mutableListOf<TimelineEntry>()
        var skipped = 0
        for (i in 0 until objects.length()) {
            val entry = parseObject(objects.getJSONObject(i))
            if (entry != null) out += entry else skipped++
        }
        return out to skipped
    }

    /** One `timelineObjects` item; also used for the website's bundle (data/SiteBundle). */
    fun parseObject(o: JSONObject): TimelineEntry? = when {
        o.has("placeVisit") -> parseVisit(o.getJSONObject("placeVisit"))
        o.has("activitySegment") -> parseActivity(o.getJSONObject("activitySegment"))
        else -> null
    }

    /** "startTimestamp" (ISO), or the pre-2022 "startTimestampMs" (epoch ms). */
    private fun time(o: JSONObject, field: String): Long? =
        GeoUtils.parseIso(o.optString(field, null)) ?: GeoUtils.parseIso(o.optString(field + "Ms", null))

    private fun e7Location(o: JSONObject?): Pair<Double, Double>? {
        if (o == null) return null
        if (!o.has("latitudeE7") || !o.has("longitudeE7")) return null
        return (o.getLong("latitudeE7") / 1e7) to (o.getLong("longitudeE7") / 1e7)
    }

    private fun parseVisit(visit: JSONObject): TimelineEntry.Visit? {
        val location = visit.optJSONObject("location") ?: return null
        val loc = e7Location(location) ?: return null
        val duration = visit.optJSONObject("duration") ?: return null
        val startMs = time(duration, "startTimestamp") ?: return null
        val endMs = time(duration, "endTimestamp") ?: startMs
        return TimelineEntry.Visit(
            startMs = startMs,
            endMs = endMs,
            lat = loc.first,
            lng = loc.second,
            name = location.optString("name", ""),
            placeId = location.optString("placeId", ""),
            address = location.optString("address", ""),
            semanticType = location.optString("semanticType", ""),
        )
    }

    private fun parseActivity(segment: JSONObject): TimelineEntry.Activity? {
        val duration = segment.optJSONObject("duration") ?: return null
        val startMs = time(duration, "startTimestamp") ?: return null
        val endMs = time(duration, "endTimestamp") ?: startMs

        val type = segment.optString("activityType", null)
            ?: segment.optJSONArray("activities")?.optJSONObject(0)?.optString("activityType")
            ?: segment.optJSONObject("waypointPath")?.optString("travelMode")
            ?: "UNKNOWN"

        val distance = if (segment.has("distance")) segment.optDouble("distance") else null

        val rawPoints = segment.optJSONObject("simplifiedRawPath")?.optJSONArray("points")
            ?: segment.optJSONObject("timelinePath")?.optJSONArray("points")
            ?: segment.optJSONObject("waypointPath")?.optJSONArray("waypoints")

        val path = mutableListOf<GeoPoint>()
        if (rawPoints != null) {
            for (i in 0 until rawPoints.length()) {
                val p = rawPoints.getJSONObject(i)
                val loc = e7Location(p) ?: continue
                val t = time(p, "timestamp")
                path += GeoPoint(loc.first, loc.second, t)
            }
        }
        if (path.size < 2) {
            path.clear()
            e7Location(segment.optJSONObject("startLocation"))?.let { path += GeoPoint(it.first, it.second, startMs) }
            e7Location(segment.optJSONObject("endLocation"))?.let { path += GeoPoint(it.first, it.second, endMs) }
        }
        if (path.size < 2) return null
        return TimelineEntry.Activity(startMs, endMs, type.uppercase(), distance, path)
    }
}
