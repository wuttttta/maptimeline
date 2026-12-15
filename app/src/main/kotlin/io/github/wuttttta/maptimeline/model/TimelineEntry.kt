package io.github.wuttttta.maptimeline.model

/** One path point of an activity (movement) entry. */
data class GeoPoint(val lat: Double, val lng: Double, val atMs: Long? = null)

/**
 * A single normalized timeline entry: either a place visit or a movement activity.
 * This mirrors the shape the web sibling project (cryptid11/timeline) settled on in
 * site-src/export.js, so the two codebases agree on what a "visit" and an "activity" are.
 */
sealed class TimelineEntry {
    abstract val startMs: Long
    abstract val endMs: Long

    data class Visit(
        override val startMs: Long,
        override val endMs: Long,
        val lat: Double,
        val lng: Double,
        val name: String,
        val placeId: String,
        val address: String,
        val semanticType: String,
    ) : TimelineEntry()

    data class Activity(
        override val startMs: Long,
        override val endMs: Long,
        val activityType: String,
        val distanceMeters: Double?,
        val path: List<GeoPoint>,
    ) : TimelineEntry()
}

/** The result of importing one file: entries plus counts the user can sanity-check against the source. */
data class ImportResult(
    val entries: List<TimelineEntry>,
    val sourceLabel: String,
    val warnings: List<String> = emptyList(),
)
