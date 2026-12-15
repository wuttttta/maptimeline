package io.github.wuttttta.maptimeline.export

import io.github.wuttttta.maptimeline.model.TimelineEntry
import io.github.wuttttta.maptimeline.parse.GeoUtils
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Same formats and escaping rules as the web sibling's site-src/export.js (GPX/GeoJSON/CSV/KML),
 * so a file this app writes and a file that site writes are interchangeable.
 */
enum class ExportFormat(val label: String, val extension: String, val mimeType: String) {
    GPX("GPX (tracks + places)", "gpx", "application/gpx+xml"),
    GEOJSON("GeoJSON", "geojson", "application/geo+json"),
    CSV("CSV (spreadsheet)", "csv", "text/csv"),
    KML("KML (Google Earth)", "kml", "application/vnd.google-earth.kml+xml"),
}

object Exporters {

    fun write(format: ExportFormat, entries: List<TimelineEntry>, out: OutputStream) {
        val text = when (format) {
            ExportFormat.GPX -> gpx(entries)
            ExportFormat.GEOJSON -> geoJson(entries)
            ExportFormat.CSV -> csv(entries)
            ExportFormat.KML -> kml(entries)
        }
        out.write(if (format == ExportFormat.CSV) ("﻿" + text).toByteArray(Charsets.UTF_8) else text.toByteArray(Charsets.UTF_8))
    }

    private fun xml(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&apos;")

    /** Defuses a CSV text cell that a spreadsheet would otherwise run as a formula. */
    private fun csvCell(raw: Any?): String {
        if (raw == null) return ""
        var s = raw.toString()
        if (raw is String && Regex("^[=+\\-@\t\r]").containsMatchIn(s)) s = "'$s"
        return if (Regex("[\",\n\r]").containsMatchIn(s)) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }

    private fun r6(v: Double) = Math.round(v * 1e6) / 1e6
    private fun minutes(e: TimelineEntry) = (e.endMs - e.startMs) / 60_000

    private fun gpx(entries: List<TimelineEntry>): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<gpx version=\"1.1\" creator=\"maptimeline\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        for (e in entries) {
            if (e !is TimelineEntry.Visit) continue
            val desc = "${minutes(e)} min" + if (e.address.isNotBlank()) "; ${e.address}" else ""
            sb.append("  <wpt lat=\"${r6(e.lat)}\" lon=\"${r6(e.lng)}\">\n")
            sb.append("    <time>${GeoUtils.isoUtc(e.startMs)}</time>\n")
            sb.append("    <name>${xml(e.name.ifBlank { "visit" })}</name>\n")
            sb.append("    <desc>${xml(desc)}</desc>\n")
            if (e.semanticType.isNotBlank()) sb.append("    <type>${xml(e.semanticType)}</type>\n")
            sb.append("  </wpt>\n")
        }
        for (e in entries) {
            if (e !is TimelineEntry.Activity) continue
            sb.append("  <trk>\n    <name>${xml(e.activityType)}</name>\n    <type>${xml(e.activityType)}</type>\n    <trkseg>\n")
            for (p in e.path) {
                sb.append("      <trkpt lat=\"${r6(p.lat)}\" lon=\"${r6(p.lng)}\">")
                if (p.atMs != null) sb.append("<time>${GeoUtils.isoUtc(p.atMs)}</time>")
                sb.append("</trkpt>\n")
            }
            sb.append("    </trkseg>\n  </trk>\n")
        }
        sb.append("</gpx>\n")
        return sb.toString()
    }

    private fun geoJson(entries: List<TimelineEntry>): String {
        val features = entries.joinToString(",") { e ->
            val common = "\"start\":\"${GeoUtils.isoUtc(e.startMs)}\",\"end\":\"${GeoUtils.isoUtc(e.endMs)}\",\"durationMin\":${minutes(e)}"
            when (e) {
                is TimelineEntry.Visit -> """{"type":"Feature","geometry":{"type":"Point","coordinates":[${r6(e.lng)},${r6(e.lat)}]},"properties":{$common,"kind":"visit","name":${jsonStr(e.name)},"placeId":${jsonStr(e.placeId)},"address":${jsonStr(e.address)}}}"""
                is TimelineEntry.Activity -> {
                    val coords = e.path.joinToString(",") { "[${r6(it.lng)},${r6(it.lat)}]" }
                    val geom = if (e.path.size > 1) """{"type":"LineString","coordinates":[$coords]}""" else """{"type":"Point","coordinates":[${r6(e.path[0].lng)},${r6(e.path[0].lat)}]}"""
                    """{"type":"Feature","geometry":$geom,"properties":{$common,"kind":"activity","activityType":${jsonStr(e.activityType)},"distanceM":${e.distanceMeters ?: "null"}}}"""
                }
            }
        }
        return """{"type":"FeatureCollection","features":[$features]}"""
    }

    private fun jsonStr(s: String): String = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""

    private fun csv(entries: List<TimelineEntry>): String {
        val localFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getDefault() }
        val header = listOf(
            "kind", "start_utc", "end_utc", "start_local", "end_local", "duration_min",
            "name", "place_id", "address", "lat", "lon", "end_lat", "end_lon", "activity_type", "distance_m",
        )
        val rows = mutableListOf(header.joinToString(","))
        for (e in entries) {
            val cells: List<Any?> = when (e) {
                is TimelineEntry.Visit -> listOf(
                    "visit", GeoUtils.isoUtc(e.startMs), GeoUtils.isoUtc(e.endMs), localFmt.format(e.startMs), localFmt.format(e.endMs),
                    minutes(e), e.name, e.placeId, e.address, r6(e.lat), r6(e.lng), "", "", "", "",
                )
                is TimelineEntry.Activity -> listOf(
                    "activity", GeoUtils.isoUtc(e.startMs), GeoUtils.isoUtc(e.endMs), localFmt.format(e.startMs), localFmt.format(e.endMs),
                    minutes(e), "", "", "", r6(e.path.first().lat), r6(e.path.first().lng), r6(e.path.last().lat), r6(e.path.last().lng),
                    e.activityType, e.distanceMeters,
                )
            }
            rows += cells.joinToString(",") { csvCell(it) }
        }
        return rows.joinToString("\r\n") + "\r\n"
    }

    private fun kml(entries: List<TimelineEntry>): String {
        val visits = StringBuilder()
        val acts = StringBuilder()
        for (e in entries) {
            val span = "<TimeSpan><begin>${GeoUtils.isoUtc(e.startMs)}</begin><end>${GeoUtils.isoUtc(e.endMs)}</end></TimeSpan>"
            when (e) {
                is TimelineEntry.Visit -> visits.append(
                    "    <Placemark><name>${xml(e.name.ifBlank { "visit" })}</name>$span" +
                        "<Point><coordinates>${r6(e.lng)},${r6(e.lat)},0</coordinates></Point></Placemark>\n",
                )
                is TimelineEntry.Activity -> {
                    val coords = e.path.joinToString(" ") { "${r6(it.lng)},${r6(it.lat)},0" }
                    acts.append(
                        "    <Placemark><name>${xml(e.activityType)}</name>$span" +
                            "<LineString><tessellate>1</tessellate><coordinates>$coords</coordinates></LineString></Placemark>\n",
                    )
                }
            }
        }
        return buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<kml xmlns=\"http://www.opengis.net/kml/2.2\">\n<Document>\n  <name>Timeline export</name>\n")
            if (visits.isNotEmpty()) append("  <Folder><name>Visits</name>\n$visits  </Folder>\n")
            if (acts.isNotEmpty()) append("  <Folder><name>Activities</name>\n$acts  </Folder>\n")
            append("</Document>\n</kml>\n")
        }
    }
}
