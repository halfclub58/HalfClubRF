package com.halfclub.rf.apps

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halfclub.rf.MainViewModel
import com.halfclub.rf.apps.utilities.AudioTestScreen
import com.halfclub.rf.apps.utilities.BubbleLevelScreen
import com.halfclub.rf.apps.utilities.CalendarLogScreen
import com.halfclub.rf.apps.utilities.EqScreen
import com.halfclub.rf.apps.utilities.FileManagerScreen
import com.halfclub.rf.apps.utilities.IqTrimScreen
import com.halfclub.rf.apps.utilities.MetronomeScreen
import com.halfclub.rf.apps.utilities.MorsePracticeScreen
import com.halfclub.rf.apps.utilities.NotepadScreen
import com.halfclub.rf.apps.utilities.OokEditorScreen
import com.halfclub.rf.apps.utilities.PasswordGenScreen
import com.halfclub.rf.apps.utilities.PlaylistEditorScreen
import com.halfclub.rf.apps.utilities.RfCalculatorScreen
import com.halfclub.rf.apps.utilities.StopwatchScreen
import com.halfclub.rf.apps.utilities.WavViewerScreen
import com.halfclub.rf.core.model.FrequencyMath
import com.halfclub.rf.core.registry.MayhemAppEntry
import com.halfclub.rf.core.registry.ToolCategory
import com.halfclub.rf.core.registry.ToolMilestone
import com.halfclub.rf.core.registry.ToolRegistry
import com.halfclub.rf.core.storage.FreqmanEntry
import com.halfclub.rf.core.storage.FreqmanEntryType

@Composable
fun RoadmapCategoryScreen(category: ToolCategory, onOpenActive: (String) -> Unit = {}) {
    val entries = remember(category) { ToolRegistry.MayhemCatalog.filter { it.category == category } }
    val cs = MaterialTheme.colorScheme

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("${category.label} Modules", style = MaterialTheme.typography.titleLarge)
        Text(
            "Mayhem-inspired modular tool registry (${entries.size} planned/active entries). All TX features enforce amateur-band + licence gating.",
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurfaceVariant,
        )
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
            items(entries, key = { it.id }) { app ->
                AppCatalogCard(app = app, onClick = {
                    if (app.milestone == ToolMilestone.ActiveV01) onOpenActive(app.id)
                })
            }
        }
    }
}

@Composable
private fun AppCatalogCard(app: MayhemAppEntry, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = app.milestone == ToolMilestone.ActiveV01, onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(app.name, style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                Text(app.description, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = when (app.milestone) {
                    ToolMilestone.ActiveV01 -> cs.primaryContainer
                    ToolMilestone.PlannedV10 -> cs.secondaryContainer
                    ToolMilestone.PlannedV20 -> cs.surfaceContainerHighest
                },
            ) {
                Text(
                    app.milestone.badge,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = when (app.milestone) {
                        ToolMilestone.ActiveV01 -> cs.onPrimaryContainer
                        ToolMilestone.PlannedV10 -> cs.onSecondaryContainer
                        ToolMilestone.PlannedV20 -> cs.onSurfaceVariant
                    },
                )
            }
        }
    }
}

@Composable
fun UtilitiesScreen(vm: MainViewModel) {
    val cs = MaterialTheme.colorScheme
    val settings by vm.settings.collectAsStateWithLifecycle()
    var activeToolId by remember { mutableStateOf<String?>(null) }

    val utilEntries = remember {
        ToolRegistry.MayhemCatalog.filter { it.category == ToolCategory.Utilities }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val current = activeToolId
        if (current != null) {
            val title = utilEntries.firstOrNull { it.id == current }?.name ?: current
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { activeToolId = null }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Text(title, style = MaterialTheme.typography.titleLarge, color = cs.primary)
            }
            when (current) {
                "fileman", "fileshare" -> FileManagerScreen(vm.appFilesDir) { activeToolId = null }
                "iq_trim" -> IqTrimScreen(vm.capturesDir, settings.centerFreqHz, settings.sampleRateHz) { vm.refreshCaptures() }
                "wav_view" -> WavViewerScreen(vm.audioDir)
                "notepad" -> NotepadScreen(vm.notesDir)
                "playlist_editor" -> PlaylistEditorScreen(vm.playlistsDir, vm.capturesDir, settings.centerFreqHz)
                "ook_editor" -> OokEditorScreen(vm.subDir)
                "audio_test" -> AudioTestScreen(vm.audioTestController)
                "metronome" -> MetronomeScreen(vm.metronomeController)
                "morse_practice" -> MorsePracticeScreen(vm.morseController)
                "gfxeq" -> EqScreen()
                "random_password" -> PasswordGenScreen()
                "calculator" -> RfCalculatorScreen()
                "calendar" -> CalendarLogScreen(vm.notesDir)
                "stopwatch" -> StopwatchScreen()
                "level" -> BubbleLevelScreen()
                "freqman" -> FreqmanPanel(vm)
                "antenna_calc" -> AntennaCalcPanel(settings.centerFreqHz)
                "time_sink" -> com.halfclub.rf.apps.batchc.TimeSinkScreen(vm)
                "wardrivemap" -> com.halfclub.rf.apps.batchc.WardriveMapScreen(vm)
                "remote" -> com.halfclub.rf.apps.batchc.RemoteBridgeScreen(vm)
                else -> Text("Module not found")
            }
        } else {
            Text("Utilities & Offline Tools (${utilEntries.size})", style = MaterialTheme.typography.titleLarge)
            Text(
                "All 16 Batch A Mayhem utilities + FREQMAN & Antenna Calculator — zero live RF required.",
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant,
            )
            utilEntries.forEach { app ->
                AppCatalogCard(app = app, onClick = { activeToolId = app.id })
            }
        }
    }
}

@Composable
private fun AntennaCalcPanel(defaultFreqHz: Long) {
    val cs = MaterialTheme.colorScheme
    var antFreqMhz by remember { mutableStateOf("%.3f".format(java.util.Locale.US, defaultFreqHz / 1e6)) }
    val antHz = ((antFreqMhz.replace(',', '.').toDoubleOrNull() ?: 433.92) * 1e6).toLong()

    Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow)) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = antFreqMhz,
                onValueChange = { antFreqMhz = it },
                label = { Text("Frequency (MHz)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("λ Full Wave: ${"%.1f".format(FrequencyMath.wavelengthMeters(antHz) * 100)} cm", style = MaterialTheme.typography.labelMedium)
            Text("¼λ Monopole (VF 0.95): ${"%.1f".format(FrequencyMath.quarterWaveMeters(antHz) * 100)} cm", style = MaterialTheme.typography.labelMedium, color = cs.primary)
            Text("½λ Dipole Total (VF 0.95): ${"%.1f".format(FrequencyMath.halfWaveDipoleMeters(antHz) * 100)} cm", style = MaterialTheme.typography.labelMedium, color = cs.primary)
        }
    }
}

@Composable
private fun FreqmanPanel(vm: MainViewModel) {
    val cs = MaterialTheme.colorScheme
    val entries by vm.freqmanEntries.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var showAddDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("FREQMAN Bank (${entries.size})", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { showExportDialog = true }) { Text("TXT I/O") }
                Button(onClick = { showAddDialog = true }) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Text("Add")
                }
            }
        }
        entries.forEach { entry ->
            Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (entry.frequencyA > 0L) {
                                vm.tuneTo(entry.frequencyA)
                                vm.selectCategory(ToolCategory.Spectrum)
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(entry.description.ifBlank { entry.type.name }, fontWeight = FontWeight.SemiBold)
                        val freqLine = if (entry.type == FreqmanEntryType.Range) {
                            "${FrequencyMath.formatMhz(entry.frequencyA)} – ${FrequencyMath.formatMhz(entry.frequencyB)}"
                        } else {
                            FrequencyMath.formatMhz(entry.frequencyA)
                        }
                        Text(
                            "$freqLine  ${entry.modulation.orEmpty()} ${entry.bandwidth.orEmpty()}".trim(),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.primary,
                        )
                    }
                    IconButton(onClick = { vm.removeFreqmanEntry(entry) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete bookmark")
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var freqText by remember { mutableStateOf("%.3f".format(java.util.Locale.US, settings.centerFreqHz / 1e6)) }
        var desc by remember { mutableStateOf("") }
        var mod by remember { mutableStateOf("NFM") }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Add FREQMAN Bookmark") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = freqText, onValueChange = { freqText = it }, label = { Text("Frequency (MHz)") }, singleLine = true)
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Description") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("NFM", "WFM", "AM", "SPEC").forEach { m ->
                            AssistChip(onClick = { mod = m }, label = { Text(if (mod == m) "✓ $m" else m) })
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val hz = ((freqText.replace(',', '.').toDoubleOrNull() ?: 0.0) * 1e6).toLong()
                    if (hz > 0L) vm.addFreqmanEntry(FreqmanEntry(FreqmanEntryType.Single, hz, modulation = mod, description = desc.ifBlank { "Saved" }))
                    showAddDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("Cancel") } },
        )
    }

    if (showExportDialog) {
        var txt by remember { mutableStateOf(vm.exportFreqmanText()) }
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            title = { Text("PortaPack FREQMAN .TXT") },
            text = {
                OutlinedTextField(value = txt, onValueChange = { txt = it }, label = { Text("Paste or edit Mayhem FREQMAN lines") }, minLines = 6, maxLines = 12)
            },
            confirmButton = { TextButton(onClick = { vm.importFreqmanText(txt); showExportDialog = false }) { Text("Apply / Import") } },
            dismissButton = { TextButton(onClick = { showExportDialog = false }) { Text("Close") } },
        )
    }
}
