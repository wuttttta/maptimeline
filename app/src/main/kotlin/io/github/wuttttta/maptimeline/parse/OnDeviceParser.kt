package io.github.wuttttta.maptimeline.parse

import io.github.wuttttta.maptimeline.model.GeoPoint
import io.github.wuttttta.maptimeline.model.ImportResult
import io.github.wuttttta.maptimeline.model.TimelineEntry
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream

/**
 * Parses the on-device "Timeline.json" exported from Settings > Location > Timeline > Export
 * Timeline data. This is the COMPLETE modern format (semanticSegments + rawSignals); Takeout's
 * server-side "Timeline Edits.json" is a much sparser dump and is intentionally not read here
 * (see the README: that gap is why this project and its web sibling exist at all).
 *
 * Shape (top level): { "semanticSegments": [...], "rawSignals": [...], "userLocationProfile": {} }
 * A segment is one of: {"visit": {...}}, {"activity": {...}}, {"timelinePath": [...]},
 * {"timelineMemory": {...}} (trip metadata, skipped here), each alongside "startTime"/"endTime".
 */
object OnDeviceParser {

    fun parse(input: InputStream): ImportResult {
        val root = JSONObject(input.bufferedReader().readText())
        val segmentsJson = root.optJSONArray("semanticSegments") ?: JSONArray()
        val rawPositions = parseRawPositions(root.optJSONArray("rawSignals"))

        val entries = mutableListOf<TimelineEntry>()
        val covered = mutableListOf<LongRange>()
        var skipped = 0

        for (i in 0 until segmentsJson.length()) {
            val seg = segmentsJson.getJSONObject(i)
            val startMs = GeoUtils.parseIso(seg.optString("startTime", null))
            val endMs = GeoUtils.parseIso(seg.optString("endTime", null))
            if (startMs == null || endMs == null) {
                skipped++
                continue
            }

            val entry = when {
                seg.has("visit") -> parseVisit(seg.getJSONObject("visit"), startMs, endMs)
                seg.has("activity") -> parseActivity(seg.getJSONObject("activity"), startMs, endMs, rawPositions)
                seg.has("timelinePath") -> parseTimelinePath(seg.getJSONArray("timelinePath"), startMs, endMs)
                else -> null // timelineMemory, or an unrecognized future segment kind
            }
            if (entry != null) {
                entries += entry
                covered += startMs..endMs
            } else if (!seg.has("timelineMemory")) {
                skipped++
            }
        }

        entries += syntheticTracksForGaps(rawPositions, covered)

        val warnings = if (skipped > 0) listOf("$skipped segment(s) could not be parsed and were skipped") else emptyList()
        return ImportResult(entries.sortedBy { it.startMs }, "Timeline.json", warnings)
    }

    private fun parseVisit(visit: JSONObject, startMs: Long, endMs: Long): TimelineEntry.Visit? {
        val top = visit.optJSONObject("topCandidate") ?: return null
        val loc = GeoUtils.location(top.opt("placeLocation")) ?: return null
        return TimelineEntry.Visit(
            startMs = startMs,
            endMs = endMs,
            lat = loc.first,
            lng = loc.second,
            name = top.optString("name", ""),
            placeId = top.optString("placeId", ""),
            address = "",
            semanticType = top.optString("semanticType", ""),
        )
    }

    private fun parseActivity(
        activity: JSONObject,
        startMs: Long,
        endMs: Long,
        rawPositions: List<Pair<Long, Pair<Double, Double>>>,
    ): TimelineEntry.Activity? {
        val start = GeoUtils.location(activity.opt("start")) ?: return null
        val end = GeoUtils.location(activity.opt("end")) ?: return null
        val type = activity.optJSONObject("topCandidate")?.optString("type", "UNKNOWN") ?: "UNKNOWN"
        val distance = if (activity.has("distanceMeters")) activity.optDouble("distanceMeters") else null

        val windowed = rawPositions.filter { it.first in startMs..endMs }.map { GeoPoint(it.second.first, it.second.second, it.first) }
        val path = if (windowed.size > 1) windowed else listOf(GeoPoint(start.first, start.second, startMs), GeoPoint(end.first, end.second, endMs))
        return TimelineEntry.Activity(startMs, endMs, type.uppercase(), distance, path)
    }

    private fun parseTimelinePath(pathJson: JSONArray, startMs: Long, endMs: Long): TimelineEntry.Activity? {
        val points = mutableListOf<GeoPoint>()
        for (i in 0 until pathJson.length()) {
            val p = pathJson.getJSONObject(i)
            val loc = GeoUtils.location(p.opt("point")) ?: continue
            val t = GeoUtils.parseIso(p.optString("time", null))
                ?: (startMs + (p.optDouble("durationMinutesOffsetFromStartTime", 0.0) * 60000).toLong())
            points += GeoPoint(loc.first, loc.second, t)
        }
        if (points.size < 2) return null
        val dist = GeoUtils.pathDistanceMeters(points.map { it.lat to it.lng })
        return TimelineEntry.Activity(startMs, endMs, "UNKNOWN", dist, points)
    }

    private fun parseRawPositions(rawSignals: JSONArray?): List<Pair<Long, Pair<Double, Double>>> {
        if (rawSignals == null) return emptyList()
        val out = mutableListOf<Pair<Long, Pair<Double, Double>>>()
        for (i in 0 until rawSignals.length()) {
            val position = rawSignals.getJSONObject(i).optJSONObject("position") ?: continue
            val t = GeoUtils.parseIso(position.optString("timestamp", null)) ?: continue
            val loc = GeoUtils.location(position.opt("LatLng") ?: position.opt("latLng") ?: position.opt("point")) ?: continue
            out += t to loc
        }
        return out.sortedBy { it.first }
    }

    /**
     * Raw GPS points not inside any parsed segment become their own "UNKNOWN" activity tracks
     * (split wherever two consecutive points are more than 30 minutes apart), so a day covered
     * only by sparse raw signals still shows something instead of nothing.
     */
    private fun syntheticTracksForGaps(positions: List<Pair<Long, Pair<Double, Double>>>, covered: List<LongRange>): List<TimelineEntry.Activity> {
        if (positions.isEmpty()) return emptyList()
        val merged = covered.sortedBy { it.first }.fold(mutableListOf<LongRange>()) { acc, r ->
            val last = acc.lastOrNull()
            if (last != null && r.first <= last.last) acc[acc.lastIndex] = last.first..maxOf(last.last, r.last) else acc += r
            acc
        }
        fun isCovered(t: Long) = merged.any { t in it }

        val out = mutableListOf<TimelineEntry.Activity>()
        var group = mutableListOf<Pair<Long, Pair<Double, Double>>>()
        fun flush() {
            if (group.size >= 2 && group.last().first - group.first().first >= 120_000) {
                val pts = group.map { GeoPoint(it.second.first, it.second.second, it.first) }
                val dist = GeoUtils.pathDistanceMeters(group.map { it.second })
                out += TimelineEntry.Activity(group.first().first, group.last().first, "UNKNOWN", dist, pts)
            }
            group = mutableListOf()
        }
        for (p in positions) {
            if (isCovered(p.first)) {
                flush()
                continue
            }
            if (group.isNotEmpty() && p.first - group.last().first > 30 * 60_000) flush()
            group += p
        }
        flush()
        return out
    }
}
