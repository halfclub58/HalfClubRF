package com.halfclub.rf.apps.batchd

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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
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
import com.halfclub.rf.core.model.FrequencyMath
import com.halfclub.rf.core.registry.ToolCategory
import com.halfclub.rf.core.registry.ToolRegistry

@Composable
fun TxHubScreen(vm: MainViewModel) {
    var activeId by remember { mutableStateOf<String?>(null) }
    val active = activeId?.let { vm.batchDTxControllers[it] }
    if (active != null) {
        TxToolDetailScreen(active, vm) { activeId = null }
        return
    }

    val entries = remember { ToolRegistry.MayhemCatalog.filter { it.category == ToolCategory.Tx } }
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("TX Modules (Authorized Only)", style = MaterialTheme.typography.titleLarge)
        Text(
            "Band- & callsign-gated dry-run baseband synthesis (${entries.size} modules). No unlicensed TX allowed.",
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurfaceVariant,
        )
        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(entries, key = { it.id }) { app ->
                val ctrl = vm.batchDTxControllers[app.id]
                val armed = ctrl?.armed?.collectAsStateWithLifecycle()?.value ?: false
                Card(
                    modifier = Modifier.fillMaxWidth().clickable(enabled = ctrl != null) { activeId = app.id },
                    colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(app.name, style = MaterialTheme.typography.titleMedium)
                            Text(app.description, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                            if (ctrl != null) {
                                Text(
                                    "${FrequencyMath.formatMhz(ctrl.defaultFreqHz)} • ${ctrl.modeLabel}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = cs.primary,
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (armed) cs.errorContainer else cs.primaryContainer,
                        ) {
                            Text(
                                if (armed) "ARMED" else app.milestone.badge,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TxToolDetailScreen(
    ctrl: AuthorizedTxController,
    vm: MainViewModel,
    onBack: () -> Unit,
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val armed by ctrl.armed.collectAsStateWithLifecycle()
    val summary by ctrl.lastSummary.collectAsStateWithLifecycle()
    val previewBytes by ctrl.previewBytes.collectAsStateWithLifecycle()
    var callsign by remember { mutableStateOf("") }
    var payloadInput by remember { mutableStateOf("") }
    val cs = MaterialTheme.colorScheme
    val (allowed, gateMsg) = TxBandGuard.checkAuthorized(settings.centerFreqHz, callsign, ctrl.requireCallsign)

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            Column {
                Text(ctrl.displayName, style = MaterialTheme.typography.titleLarge)
                Text("${ctrl.toolId} • ${ctrl.modeLabel}", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = if (allowed) cs.primaryContainer else cs.errorContainer)) {
            Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Band Gate: $gateMsg", style = MaterialTheme.typography.labelLarge)
                Text("Current freq: ${FrequencyMath.formatMhz(settings.centerFreqHz)}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = { vm.tuneTo(ctrl.defaultFreqHz) }) {
                    Text("Tune Default (${FrequencyMath.formatMhz(ctrl.defaultFreqHz)})")
                }
            }
        }
        if (ctrl.requireCallsign) {
            OutlinedTextField(
                value = callsign,
                onValueChange = { callsign = it.uppercase() },
                label = { Text("Amateur Callsign (required)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        OutlinedTextField(
            value = payloadInput,
            onValueChange = { payloadInput = it },
            label = { Text("Message / Tone Hz / Mode / Bits") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = {
                    if (armed) {
                        ctrl.stop()
                    } else {
                        vm.registry.acquireRadio(ctrl.toolId)
                        ctrl.tryArm(settings.centerFreqHz, callsign)
                    }
                },
                modifier = Modifier.weight(1f),
            ) {
                Icon(if (armed) Icons.Default.Stop else Icons.Default.PlayArrow, contentDescription = null)
                Text(if (armed) " Disarm" else " Arm (Dry-Run)")
            }
            OutlinedButton(
                onClick = { ctrl.generatePreview(payloadInput, settings.centerFreqHz, callsign) },
                modifier = Modifier.weight(1f),
            ) {
                Text("Build Baseband")
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Status: $summary", fontFamily = FontFamily.Monospace)
                Text("Preview buffer: $previewBytes bytes", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun BatchDRxScreen(
    ctrl: SpecializedRxController,
    vm: MainViewModel,
    onBack: () -> Unit,
) {
    val running by ctrl.isRunning.collectAsStateWithLifecycle()
    val events by ctrl.events.collectAsStateWithLifecycle()
    val summary by ctrl.lastSummary.collectAsStateWithLifecycle()
    var input by remember { mutableStateOf("") }
    val cs = MaterialTheme.colorScheme

    Column(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            Column(modifier = Modifier.weight(1f)) {
                Text(ctrl.displayName, style = MaterialTheme.typography.titleLarge)
                Text(ctrl.protocolNote, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerHigh)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(FrequencyMath.formatMhz(ctrl.defaultFreqHz), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                OutlinedButton(onClick = { vm.tuneTo(ctrl.defaultFreqHz) }) { Text("Tune") }
            }
        }
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            label = { Text("Optional ARFCN / text input") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = {
                    if (running) ctrl.stop() else {
                        vm.registry.acquireRadio(ctrl.toolId)
                        ctrl.start()
                    }
                },
                modifier = Modifier.weight(1f),
            ) { Text(if (running) "Stop RX" else "Start RX") }
            OutlinedButton(onClick = { ctrl.emitSampleEvent(input) }, modifier = Modifier.weight(1f)) {
                Text("Sample")
            }
            OutlinedButton(onClick = { ctrl.clear() }) { Text("Clear") }
        }
        Text("Last: $summary", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = cs.primary)
        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(events) { line ->
                Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow)) {
                    Text(line, modifier = Modifier.padding(10.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
