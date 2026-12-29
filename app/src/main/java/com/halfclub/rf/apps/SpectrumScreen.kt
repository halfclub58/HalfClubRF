package com.halfclub.rf.apps

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halfclub.rf.MainViewModel
import com.halfclub.rf.core.model.ColormapType
import com.halfclub.rf.core.model.FrequencyMath
import com.halfclub.rf.core.ui.SpectrumWaterfallPanel
import com.halfclub.rf.core.usb.UsbSessionState

@Composable
fun SpectrumScreen(vm: MainViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val spec by vm.spectrumState.collectAsStateWithLifecycle()
    val rec by vm.recordingState.collectAsStateWithLifecycle()
    val usbState by vm.usbState.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme

    var showFreqDialog by remember { mutableStateOf(false) }
    var activeTool by remember { mutableStateOf<String?>(null) }

    if (activeTool != null) {
        com.halfclub.rf.apps.batchc.SpectrumBatchCScreen(activeTool!!, vm) { activeTool = null }
        return
    }

    val spectrumTools = remember {
        listOf(
            "ui_looking_glass_app" to "Looking Glass",
            "ui_recon" to "Recon",
            "ui_search" to "Search",
            "scanner" to "Scanner",
            "signal_hunter" to "Hunter",
            "foxhunt" to "Foxhunt",
            "detector_rx" to "Detector",
            "hopper" to "Hopper",
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            spectrumTools.forEach { (id, label) ->
                FilterChip(selected = false, onClick = { activeTool = id }, label = { Text(label) })
            }
        }
        // Hardware & DSP status header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(cs.surfaceContainer, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Usb, contentDescription = null, tint = cs.primary, modifier = Modifier.size(18.dp))
                Column {
                    val title = when (val st = usbState) {
                        is UsbSessionState.StreamingRx -> "${st.radio.name} · LIVE"
                        is UsbSessionState.Connected -> "${st.radio.name} (${st.firmware ?: "ready"})"
                        is UsbSessionState.Attached -> "${st.radio.name} detected"
                        is UsbSessionState.Error -> st.message
                        UsbSessionState.Detached -> if (settings.demoMode) "Demo IQ Stream (C++20 FFT)" else "No SDR connected"
                    }
                    Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = cs.onSurface)
                    Text(
                        "DSP: ${if (spec.nativeLoaded) "Native C++20" else "Unavailable"} · Drop: ${spec.droppedBytes} B · ${settings.ituRegion.name}",
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
            if (usbState is UsbSessionState.Attached) {
                Button(onClick = { vm.requestUsbAndStart() }) {
                    Text("Connect")
                }
            }
        }

        // Interactive Spectrum + Waterfall panel
        SpectrumWaterfallPanel(
            spectrum = spec.spectrum,
            peakHold = spec.peakHold,
            waterfall = vm.waterfall,
            centerFreqHz = settings.centerFreqHz,
            spanHz = settings.sampleRateHz.toLong(),
            zoom = spec.zoom,
            minDb = if (settings.autoScale) (spec.noiseFloorDb - 6f).coerceIn(-120f, -60f) else settings.scaleMinDb,
            maxDb = if (settings.autoScale) (spec.noiseFloorDb + 58f).coerceAtLeast(-40f) else settings.scaleMaxDb,
            noiseFloorDb = spec.noiseFloorDb,
            peakDb = spec.peakDb,
            peakFreqHz = spec.peakFreqHz,
            onZoomChange = vm::setZoom,
            onPanHz = vm::tuneBy,
            onResetView = { vm.setZoom(1f); vm.clearPeakHold() },
        )

        // Compact VFO Tuning Bar
        Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = { vm.tuneBy(-spec.stepHz) }) {
                    Icon(Icons.Default.Remove, contentDescription = "Tune down")
                }
                TextButton(onClick = { showFreqDialog = true }) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            FrequencyMath.formatMhz(settings.centerFreqHz, decimals = 4),
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = cs.primary,
                        )
                        Text(
                            "Step ${FrequencyMath.formatCompact(spec.stepHz)} · Tap to enter",
                            fontSize = 10.sp,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
                IconButton(onClick = { vm.tuneBy(spec.stepHz) }) {
                    Icon(Icons.Default.Add, contentDescription = "Tune up")
                }
            }
        }

        // Primary transport controls
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { if (spec.running) vm.stopStream() else vm.startStream() },
                modifier = Modifier.weight(1f),
            ) {
                Icon(if (spec.running) Icons.Default.Stop else Icons.Default.PlayArrow, contentDescription = null)
                Spacer(Modifier.size(6.dp))
                Text(if (spec.running) "Stop RX" else "Start RX")
            }
            Button(
                onClick = { if (rec.recording) vm.stopRecording() else vm.startRecording() },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (rec.recording) cs.error else cs.secondaryContainer,
                    contentColor = if (rec.recording) cs.onError else cs.onSecondaryContainer,
                ),
                modifier = Modifier.weight(1f),
            ) {
                Icon(if (rec.recording) Icons.Default.Stop else Icons.Default.FiberManualRecord, contentDescription = null)
                Spacer(Modifier.size(6.dp))
                Text(if (rec.recording) "Stop REC" else "REC ${settings.captureFormat.extension}")
            }
        }

        // Tuning step chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FrequencyMath.STEP_SIZES_HZ.forEach { step ->
                FilterChip(
                    selected = spec.stepHz == step,
                    onClick = { vm.setStepHz(step) },
                    label = { Text(FrequencyMath.formatCompact(step), fontSize = 11.sp) },
                )
            }
        }

        // Sample rate + Colormap + Peak hold row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(
                selected = spec.peakHoldEnabled,
                onClick = vm::togglePeakHold,
                label = { Text("Peak Hold") },
            )
            ColormapType.entries.forEach { cm ->
                FilterChip(
                    selected = settings.colormap == cm,
                    onClick = { vm.updateSettings { it.copy(colormap = cm) } },
                    label = { Text(cm.label) },
                )
            }
        }

        // Quick Gain Strip
        Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("LNA ${settings.lnaGainDb} dB", style = MaterialTheme.typography.labelMedium)
                    Text("VGA ${settings.vgaGainDb} dB", style = MaterialTheme.typography.labelMedium)
                    FilterChip(
                        selected = settings.ampEnabled,
                        onClick = { vm.updateSettings { it.copy(ampEnabled = !it.ampEnabled) } },
                        label = { Text("AMP +14 dB") },
                    )
                }
                Slider(
                    value = settings.lnaGainDb.toFloat(),
                    onValueChange = { v -> vm.updateSettings { it.copy(lnaGainDb = FrequencyMath.quantizeLnaGain(v.toInt())) } },
                    valueRange = 0f..40f,
                    steps = 4,
                )
                Slider(
                    value = settings.vgaGainDb.toFloat(),
                    onValueChange = { v -> vm.updateSettings { it.copy(vgaGainDb = FrequencyMath.quantizeVgaGain(v.toInt())) } },
                    valueRange = 0f..62f,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FrequencyMath.SAMPLE_RATES_HZ.forEach { sr ->
                        FilterChip(
                            selected = settings.sampleRateHz == sr,
                            onClick = { vm.updateSettings { it.copy(sampleRateHz = sr) } },
                            label = { Text("${sr / 1_000_000} MS/s") },
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
    }

    if (showFreqDialog) {
        var text by remember { mutableStateOf("%.4f".format(java.util.Locale.US, settings.centerFreqHz / 1e6)) }
        AlertDialog(
            onDismissRequest = { showFreqDialog = false },
            title = { Text("Tune Frequency (MHz)") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("1.0000 – 6000.0000 MHz") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    text.replace(',', '.').toDoubleOrNull()?.let { mhz ->
                        vm.tuneTo((mhz * 1_000_000.0).toLong())
                    }
                    showFreqDialog = false
                }) { Text("Tune") }
            },
            dismissButton = {
                OutlinedButton(onClick = { showFreqDialog = false }) { Text("Cancel") }
            },
        )
    }
}
