package io.github.wuttttta.maptimeline

import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.viewmodel.initializer
import io.github.wuttttta.maptimeline.export.ExportFormat
import io.github.wuttttta.maptimeline.ui.ImportState
import io.github.wuttttta.maptimeline.ui.MapTimelineViewModel
import io.github.wuttttta.maptimeline.ui.TimelineScreen
import io.github.wuttttta.maptimeline.ui.theme.MapTimelineTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appContext = applicationContext
        setContent {
            val viewModel: MapTimelineViewModel = viewModel(
                factory = viewModelFactory { initializer { MapTimelineViewModel(appContext) } },
            )
            MapTimelineTheme { MapTimelineApp(viewModel) }
        }
    }
}

@androidx.compose.runtime.Composable
private fun MapTimelineApp(viewModel: MapTimelineViewModel) {
    val context = LocalContext.current
    val entriesByDay by viewModel.entriesByDay.collectAsStateWithLifecycle()
    val selectedDay by viewModel.selectedDay.collectAsStateWithLifecycle()
    val importState by viewModel.importState.collectAsStateWithLifecycle()
    val siteState by viewModel.siteState.collectAsStateWithLifecycle()

    var showExportPicker by remember { mutableStateOf(false) }
    var pendingFormat by remember { mutableStateOf<ExportFormat?>(null) }
    var pendingScopeAllDays by remember { mutableStateOf(true) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val name = DocumentFile.fromSingleUri(context, uri)?.name ?: ""
        val mime = context.contentResolver.getType(uri) ?: ""
        val looksLikeZip = name.endsWith(".zip", ignoreCase = true) || mime.contains("zip")
        viewModel.importFile(uri, looksLikeZip)
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri: Uri? ->
        val format = pendingFormat
        if (uri != null && format != null) {
            viewModel.export(format, onlySelectedDay = !pendingScopeAllDays, uri = uri) { ok ->
                Toast.makeText(context, if (ok) "Exported" else "Export failed", Toast.LENGTH_SHORT).show()
            }
        }
        pendingFormat = null
    }

    when (val s = importState) {
        is ImportState.Done -> {
            val msg = if (s.addedOrUpdated > 0) "Imported ${s.addedOrUpdated} new/updated entries" else "Nothing new in this file"
            Toast.makeText(context, msg + if (s.warnings.isNotEmpty()) " (${s.warnings.first()})" else "", Toast.LENGTH_LONG).show()
            viewModel.clearImportState()
        }
        is ImportState.Failed -> {
            Toast.makeText(context, "Import failed: ${s.message}", Toast.LENGTH_LONG).show()
            viewModel.clearImportState()
        }
        else -> {}
    }

    TimelineScreen(
        entriesByDay = entriesByDay,
        selectedDay = selectedDay,
        onSelectDay = viewModel::selectDay,
        onImportClick = { importLauncher.launch(arrayOf("application/zip", "application/json", "application/octet-stream", "*/*")) },
        onExportClick = { showExportPicker = true },
        onClearClick = { showClearConfirm = true },
        isImporting = importState is ImportState.Loading,
        siteState = siteState,
        onConnectSite = viewModel::connectSite,
        onSyncSite = viewModel::syncSite,
        onDisconnectSite = viewModel::disconnectSite,
        onDismissSiteError = viewModel::clearSiteError,
    )

    if (showExportPicker) {
        ExportFormatDialog(
            onDismiss = { showExportPicker = false },
            onConfirm = { format, allDays ->
                showExportPicker = false
                pendingFormat = format
                pendingScopeAllDays = allDays
                val scope = if (allDays) "all" else (selectedDay ?: "all")
                exportLauncher.launch("timeline_$scope.${format.extension}")
            },
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Clear all data?") },
            text = { Text("This removes everything imported into this app. The files you imported from are untouched.") },
            confirmButton = { TextButton(onClick = { showClearConfirm = false; viewModel.clearAllData() }) { Text("Clear") } },
            dismissButton = { TextButton(onClick = { showClearConfirm = false }) { Text("Cancel") } },
        )
    }
}

@androidx.compose.runtime.Composable
private fun ExportFormatDialog(onDismiss: () -> Unit, onConfirm: (ExportFormat, Boolean) -> Unit) {
    var format by remember { mutableStateOf(ExportFormat.GPX) }
    var allDays by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Export data") },
        text = {
            Column {
                Text("Format")
                Column(Modifier.padding(bottom = 8.dp)) {
                    for (f in ExportFormat.entries) {
                        androidx.compose.foundation.layout.Row(
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 2.dp),
                        ) {
                            RadioButton(selected = format == f, onClick = { format = f })
                            Text(f.label)
                        }
                    }
                }
                Text("Range")
                androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    RadioButton(selected = allDays, onClick = { allDays = true })
                    Text("All days")
                }
                androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    RadioButton(selected = !allDays, onClick = { allDays = false })
                    Text("Selected day only")
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(format, allDays) }) { Text("Export") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

