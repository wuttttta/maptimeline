package io.github.wuttttta.maptimeline.parse

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Coordinate / timestamp parsing shared by both import formats. Ported from the web project's
 * site-src/import.js (geoToE7 / isoOffset / haversine), which was built and tested against real
 * Takeout and on-device exports — see cryptid11/timeline for the reference implementation.
 */
object GeoUtils {
    private val geoNumberPattern = Regex("""(-?\d+(?:\.\d+)?)\s*°?\s*,\s*(-?\d+(?:\.\d+)?)""")

    /** A location value: {"latE7","lngE7"}, "geo:lat,lng", "lat°, lng°", or {"latitude","longitude"}. */
    fun location(value: Any?): Pair<Double, Double>? {
        return when (value) {
            null -> null
            is String -> {
                val m = geoNumberPattern.find(value.removePrefix("geo:")) ?: return null
                val lat = m.groupValues[1].toDoubleOrNull() ?: return null
                val lng = m.groupValues[2].toDoubleOrNull() ?: return null
                lat to lng
            }
            is JSONObject -> {
                when {
                    value.has("latE7") -> (value.getLong("latE7") / 1e7) to (value.getLong("lngE7") / 1e7)
                    value.has("latitude") -> value.getDouble("latitude") to value.getDouble("longitude")
                    value.has("latLng") -> location(value.opt("latLng"))
                    else -> null
                }
            }
            else -> null
        }
    }

    /** ISO-8601 with an explicit offset, e.g. "2025-04-04T16:00:00.000+07:00". Returns epoch millis, or null. */
    fun parseIso(value: String?): Long? {
        if (value.isNullOrBlank()) return null
        val formats = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
        )
        for (pattern in formats) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US)
                if (pattern.endsWith("'Z'")) sdf.timeZone = TimeZone.getTimeZone("UTC")
                return sdf.parse(value)?.time
            } catch (_: Exception) {
            }
        }
        return null
    }

    fun isoUtc(ms: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date(ms))
    }

    /** Great-circle distance in meters. */
    fun haversineMeters(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
        val r = 6371000.0
        val rad = Math.PI / 180
        val dLat = (b.first - a.first) * rad
        val dLng = (b.second - a.second) * rad
        val s = sin(dLat / 2).pow(2) + cos(a.first * rad) * cos(b.first * rad) * sin(dLng / 2).pow(2)
        return 2 * r * asin(sqrt(s))
    }

    fun pathDistanceMeters(points: List<Pair<Double, Double>>): Double {
        var d = 0.0
        for (i in 1 until points.size) d += haversineMeters(points[i - 1], points[i])
        return d
    }
}
