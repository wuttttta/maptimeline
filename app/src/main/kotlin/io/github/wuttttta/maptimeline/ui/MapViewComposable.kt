package io.github.wuttttta.maptimeline.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import io.github.wuttttta.maptimeline.model.TimelineEntry
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.util.GeoPoint as OsmGeoPoint

/**
 * OpenStreetMap tiles via osmdroid: no API key or billing account, unlike the Google Maps Android
 * SDK (whose key must be restricted to this app's own release signing certificate — see README).
 */
@Composable
fun MapViewComposable(entries: List<TimelineEntry>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    AndroidView(
        modifier = modifier,
        factory = {
            MapView(context).apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
                onResume()
            }
        },
        update = { map ->
            map.overlays.clear()
            val allPoints = mutableListOf<OsmGeoPoint>()
            for (e in entries) {
                when (e) {
                    is TimelineEntry.Visit -> {
                        val p = OsmGeoPoint(e.lat, e.lng)
                        map.overlays.add(Marker(map).apply { position = p; title = e.name.ifBlank { "Visit" } })
                        allPoints += p
                    }
                    is TimelineEntry.Activity -> {
                        val pts = e.path.map { OsmGeoPoint(it.lat, it.lng) }
                        if (pts.size > 1) map.overlays.add(Polyline().apply { setPoints(pts) })
                        allPoints += pts
                    }
                }
            }
            map.invalidate()
            if (allPoints.size >= 2) {
                val box = BoundingBox.fromGeoPoints(allPoints)
                map.post { map.zoomToBoundingBox(box, false, 48) }
            } else if (allPoints.size == 1) {
                map.controller.setZoom(15.0)
                map.controller.setCenter(allPoints.first())
            }
        },
        onRelease = { it.onDetach() },
    )
}
