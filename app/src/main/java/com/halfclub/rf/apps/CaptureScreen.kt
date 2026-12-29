package com.halfclub.rf.apps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halfclub.rf.MainViewModel
import com.halfclub.rf.core.model.CaptureFormat
import com.halfclub.rf.core.model.FrequencyMath

@Composable
fun CaptureScreen(vm: MainViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val rec by vm.recordingState.collectAsStateWithLifecycle()
    val captures by vm.captures.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    var label by remember { mutableStateOf("") }
    var showReplay by remember { mutableStateOf(false) }

    if (showReplay) {
        com.halfclub.rf.apps.batchc.ReplayPlaylistScreen(vm) { showReplay = false }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("IQ Capture & Sidecar Export", style = MaterialTheme.typography.titleLarge)
            FilterChip(selected = false, onClick = { showReplay = true }, label = { Text("Replay") })
        }
        Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Target: ${FrequencyMath.formatMhz(settings.centerFreqHz)} @ ${settings.sampleRateHz / 1_000_000} MS/s",
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.primary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CaptureFormat.entries.forEach { fmt ->
                        FilterChip(
                            selected = settings.captureFormat == fmt,
                            onClick = { vm.updateSettings { it.copy(captureFormat = fmt) } },
                            label = { Text(fmt.label) },
                        )
                    }
                }
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Capture label (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = { if (rec.recording) vm.stopRecording() else vm.startRecording(label) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (rec.recording) cs.error else cs.primary,
                        contentColor = if (rec.recording) cs.onError else cs.onPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(if (rec.recording) Icons.Default.Stop else Icons.Default.FiberManualRecord, contentDescription = null)
                    Spacer(Modifier.size(8.dp))
                    Text(if (rec.recording) "Stop & Write .TXT + .sigmf-meta" else "Start IQ Capture")
                }
                if (rec.recording || rec.statusMessage != null) {
                    val mb = rec.bytesWritten / (1024.0 * 1024.0)
                    Text(
                        if (rec.recording) "${rec.activeFileName} · ${"%.2f".format(mb)} MB · ${rec.samplesWritten} samples"
                        else rec.statusMessage.orEmpty(),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (rec.recording) cs.error else cs.onSurfaceVariant,
                    )
                }
            }
        }

        Text("Saved Captures (${captures.size})", style = MaterialTheme.typography.titleMedium)
        Text(
            "Every recording writes PortaPack Mayhem (.TXT) and SigMF v1.2.0 (.sigmf-meta) sidecars automatically.",
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurfaceVariant,
        )

        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
            items(captures, key = { it.file.absolutePath }) { item ->
                Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.file.name, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                            val kb = item.bytes / 1024.0
                            val badges = buildList {
                                add("${"%.1f".format(kb)} KB")
                                if (item.hasTxtSidecar) add(".TXT")
                                if (item.hasSigMfSidecar) add("SigMF")
                            }.joinToString(" · ")
                            Text(badges, style = MaterialTheme.typography.labelSmall, color = cs.primary)
                        }
                        IconButton(onClick = { vm.deleteCapture(item) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete capture")
                        }
                    }
                }
            }
        }
    }
}
