package io.github.wuttttta.maptimeline.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DirectionsWalk
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.DirectionsBike
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Train
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.wuttttta.maptimeline.model.TimelineEntry
import io.github.wuttttta.maptimeline.ui.theme.ActivityDot
import io.github.wuttttta.maptimeline.ui.theme.VisitDot
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.SortedMap
import java.util.concurrent.TimeUnit

private val dayKeyFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
private val dayTitleFormat = SimpleDateFormat("EEEE, MMMM d, yyyy", Locale.US)
private val timeFormat = SimpleDateFormat("h:mm a", Locale.US)

private fun shiftDay(dayKey: String, byDays: Int): String {
    val cal = Calendar.getInstance()
    cal.time = dayKeyFormat.parse(dayKey) ?: return dayKey
    cal.add(Calendar.DAY_OF_YEAR, byDays)
    return dayKeyFormat.format(cal.time)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimelineScreen(
    entriesByDay: SortedMap<String, List<TimelineEntry>>,
    selectedDay: String?,
    onSelectDay: (String) -> Unit,
    onImportClick: () -> Unit,
    onExportClick: () -> Unit,
    onClearClick: () -> Unit,
    isImporting: Boolean,
) {
    val effectiveDay = selectedDay ?: entriesByDay.keys.firstOrNull() ?: dayKeyFormat.format(Calendar.getInstance().time)
    val dayEntries = (entriesByDay[effectiveDay] ?: emptyList()).sortedBy { it.startMs }
    var menuOpen by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Timeline") },
                actions = {
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, contentDescription = "More") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text("Import data…") }, onClick = { menuOpen = false; onImportClick() })
                        DropdownMenuItem(text = { Text("Export data…") }, onClick = { menuOpen = false; onExportClick() })
                        DropdownMenuItem(text = { Text("Clear all data") }, onClick = { menuOpen = false; onClearClick() })
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            DateNavRow(
                dayKey = effectiveDay,
                hasData = entriesByDay.containsKey(effectiveDay),
                onPrev = { onSelectDay(shiftDay(effectiveDay, -1)) },
                onNext = { onSelectDay(shiftDay(effectiveDay, 1)) },
            )

            if (dayEntries.isNotEmpty()) {
                MapViewComposable(entries = dayEntries, modifier = Modifier.fillMaxWidth().height(220.dp))
            }

            if (isImporting) {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("Importing…")
                    }
                }
            }

            if (dayEntries.isEmpty() && !isImporting) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        if (entriesByDay.isEmpty()) "No data yet — import a Takeout export or Timeline.json" else "No data for this day",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                    items(dayEntries) { entry -> TimelineItemRow(entry) }
                }
            }
        }
    }
}

@Composable
private fun DateNavRow(dayKey: String, hasData: Boolean, onPrev: () -> Unit, onNext: () -> Unit) {
    val title = dayKeyFormat.parse(dayKey)?.let { dayTitleFormat.format(it) } ?: dayKey
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        IconButton(onClick = onPrev) { Icon(Icons.Default.ChevronLeft, contentDescription = "Previous day") }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
            if (!hasData) Text("no data this day", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onNext) { Icon(Icons.Default.ChevronRight, contentDescription = "Next day") }
    }
}

private fun iconFor(activityType: String): ImageVector = when {
    activityType.contains("WALK") || activityType.contains("HIK") -> Icons.Default.DirectionsWalk
    activityType.contains("RUN") -> Icons.Default.DirectionsRun
    activityType.contains("BIC") || activityType.contains("CYCL") -> Icons.Default.DirectionsBike
    activityType.contains("BUS") || activityType.contains("TRAM") || activityType.contains("SUBWAY") -> Icons.Default.DirectionsBus
    activityType.contains("TRAIN") || activityType.contains("RAIL") -> Icons.Default.Train
    activityType.contains("FLY") || activityType.contains("FLIGHT") -> Icons.Default.Flight
    else -> Icons.Default.DirectionsCar
}

/** One day-list row: the connecting rail (the recognizable Google Timeline visual) plus a card.
 *  The Row is measured at IntrinsicSize.Min so the rail's fillMaxHeight() resolves against the
 *  card's own wrap-content height instead of an unbounded one — the standard Compose pattern for
 *  "make this child exactly as tall as its wrap-content sibling". */
@Composable
private fun TimelineItemRow(entry: TimelineEntry) {
    val dotColor = if (entry is TimelineEntry.Visit) VisitDot else ActivityDot
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(start = 8.dp, end = 12.dp),
    ) {
        Box(Modifier.width(28.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                drawLine(
                    color = Color(0xFFDADCE0),
                    start = androidx.compose.ui.geometry.Offset(size.width / 2, 0f),
                    end = androidx.compose.ui.geometry.Offset(size.width / 2, size.height),
                    strokeWidth = 4f,
                )
            }
            Box(Modifier.size(14.dp).clip(CircleShape).background(dotColor))
        }
        Spacer(Modifier.width(8.dp))
        Card(
            Modifier.weight(1f).padding(vertical = 6.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        ) {
            Column(Modifier.padding(12.dp)) {
                when (entry) {
                    is TimelineEntry.Visit -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Place, contentDescription = null, tint = dotColor, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(entry.name.ifBlank { entry.semanticType.ifBlank { "Visit" } }, fontWeight = FontWeight.Medium)
                        }
                        if (entry.address.isNotBlank()) Text(entry.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(timeRange(entry), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    is TimelineEntry.Activity -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(iconFor(entry.activityType), contentDescription = null, tint = dotColor, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(entry.activityType.lowercase().replaceFirstChar { it.uppercase() }, fontWeight = FontWeight.Medium)
                        }
                        val distanceKm = entry.distanceMeters?.let { "%.1f km".format(it / 1000.0) }
                        Text(
                            timeRange(entry) + (distanceKm?.let { " · $it" } ?: ""),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

private fun timeRange(e: TimelineEntry): String {
    val mins = TimeUnit.MILLISECONDS.toMinutes(e.endMs - e.startMs)
    return "${timeFormat.format(e.startMs)} – ${timeFormat.format(e.endMs)} ($mins min)"
}

