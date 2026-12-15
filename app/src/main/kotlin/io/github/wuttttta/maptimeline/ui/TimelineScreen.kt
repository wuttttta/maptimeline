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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
    siteState: SiteState,
    onConnectSite: (String) -> Unit,
    onSyncSite: () -> Unit,
    onDisconnectSite: () -> Unit,
    onDismissSiteError: () -> Unit,
) {
    val effectiveDay = selectedDay ?: entriesByDay.keys.firstOrNull() ?: dayKeyFormat.format(Calendar.getInstance().time)
    val dayEntries = (entriesByDay[effectiveDay] ?: emptyList()).sortedBy { it.startMs }
    var menuOpen by remember { mutableStateOf(false) }
    var showConnectDialog by remember { mutableStateOf(false) }
    val siteConnected = siteState is SiteState.Connected || (siteState is SiteState.Failed && siteState.connected)
    val busyText = when {
        siteState is SiteState.Working -> siteState.step
        isImporting -> "Importing…"
        else -> null
    }
    // With no data at all, the connect card is the whole screen and shows its own error.
    val connectCardInline = entriesByDay.isEmpty() && busyText == null && !siteConnected

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Timeline") },
                actions = {
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, contentDescription = "More") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        if (siteConnected) {
                            DropdownMenuItem(text = { Text("Sync from website") }, onClick = { menuOpen = false; onSyncSite() })
                        } else if (siteState !is SiteState.Working) {
                            DropdownMenuItem(text = { Text("Load from website…") }, onClick = { menuOpen = false; showConnectDialog = true })
                        }
                        DropdownMenuItem(text = { Text("Import data…") }, onClick = { menuOpen = false; onImportClick() })
                        DropdownMenuItem(text = { Text("Export data…") }, onClick = { menuOpen = false; onExportClick() })
                        DropdownMenuItem(text = { Text("Clear all data") }, onClick = { menuOpen = false; onClearClick() })
                        if (siteConnected) {
                            DropdownMenuItem(text = { Text("Forget website key") }, onClick = { menuOpen = false; onDisconnectSite() })
                        }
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

            if (busyText != null) {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(busyText)
                    }
                }
            }

            if (siteState is SiteState.Failed && !connectCardInline) {
                Text(
                    siteState.message + "  (tap to dismiss)",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth().clickable { onDismissSiteError() }.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }

            if (connectCardInline) {
                Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    ConnectSiteForm(
                        error = (siteState as? SiteState.Failed)?.message,
                        onConnect = onConnectSite,
                    )
                }
            } else if (dayEntries.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        if (entriesByDay.isEmpty()) "No data yet: sync or import from the ⋮ menu" else "No data for this day",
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

    if (showConnectDialog) {
        AlertDialog(
            onDismissRequest = { showConnectDialog = false },
            title = { Text("Load from website") },
            text = { ConnectSiteForm(error = null, onConnect = { showConnectDialog = false; onConnectSite(it) }) },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { showConnectDialog = false }) { Text("Cancel") } },
        )
    }
}

/** Key (or the website link with the key after '#') for the site's encrypted data. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConnectSiteForm(error: String?, onConnect: (String) -> Unit) {
    var input by remember { mutableStateOf("") }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Your timeline", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            "Loads the same encrypted data as the website. Paste its key, or the whole link with the key " +
                "after #. The key stays on this phone and unlocks the data here; it is never sent anywhere.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            label = { Text("Key or link") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            isError = error != null,
            modifier = Modifier.fillMaxWidth(),
        )
        if (error != null) {
            Spacer(Modifier.height(4.dp))
            Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(12.dp))
        Button(onClick = { onConnect(input) }, enabled = input.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text("Load timeline")
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Or import a Takeout zip or Timeline.json from the ⋮ menu.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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

