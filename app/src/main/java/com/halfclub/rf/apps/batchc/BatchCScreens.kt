package com.halfclub.rf.apps.batchc

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halfclub.rf.MainViewModel
import com.halfclub.rf.core.model.FrequencyMath
import java.io.File

/** Dispatches the 8 Spectrum-tab Batch C tools by toolId. */
@Composable
fun SpectrumBatchCScreen(toolId: String, vm: MainViewModel, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val title = vm.batchCControllers[toolId]?.displayName ?: toolId
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(title, style = MaterialTheme.typography.titleLarge, color = cs.primary)
        }
        when (toolId) {
            "ui_looking_glass_app" -> LookingGlassPanel(vm)
            "ui_recon" -> ReconPanel(vm)
            "ui_search" -> SearchPanel(vm)
            "scanner" -> ScannerPanel(vm)
            "signal_hunter" -> SignalHunterPanel(vm)
            "foxhunt" -> FoxhuntPanel(vm)
            "detector_rx" -> DetectorPanel(vm)
            "hopper" -> HopperPanel(vm)
            else -> Text("Unknown spectrum module: $toolId")
        }
    }
}

@Composable
fun ReplayPlaylistScreen(vm: MainViewModel, onBack: () -> Unit) {
    val ctrl = vm.batchCControllers["ui_playlist"] as? IqReplayController ?: return
    val items by ctrl.items.collectAsStateWithLifecycle()
    val status by ctrl.status.collectAsStateWithLifecycle()
    val bytesFed by ctrl.bytesFed.collectAsStateWithLifecycle()
    val running by ctrl.isRunning.collectAsStateWithLifecycle()
    val mode by ctrl.demodMode.collectAsStateWithLifecycle()
    val captures by vm.captures.collectAsStateWithLifecycle()
    var targetRxId by remember { mutableStateOf("analog_audio") }
    val cs = MaterialTheme.colorScheme

    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { ctrl.stop() }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { ctrl.stop(); onBack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text("IQ Replay / Audio Demod", style = MaterialTheme.typography.titleLarge, color = cs.primary)
        }
        Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Status: $status", fontFamily = FontFamily.Monospace)
                Text("Total Fed: $bytesFed bytes • Playlist items: ${items.size}", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AudioDemodMode.entries.forEach { m ->
                        FilterChip(selected = mode == m, onClick = { ctrl.setDemodMode(m) }, label = { Text(m.label) })
                    }
                }
                OutlinedTextField(
                    value = targetRxId,
                    onValueChange = { targetRxId = it },
                    label = { Text("Target RX decoder ID (Batch B/D)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        val playlists = vm.playlistsDir.listFiles()?.filter { it.extension.equals("ppl", true) }.orEmpty()
                        val first = playlists.firstOrNull()
                        if (first != null) {
                            ctrl.setItems(IqReplayEngine.parsePlaylist(first.readText()))
                        } else {
                            ctrl.setItems(
                                captures.map { PlaylistReplayItem(it.file.absolutePath, vm.settings.value.centerFreqHz, vm.settings.value.sampleRateHz, 1) },
                            )
                        }
                    }) { Text("Load .ppl") }
                    OutlinedButton(onClick = {
                        val demo = File(vm.capturesDir, "DEMO_FM_TONE.cs8")
                        demo.writeBytes(IqAudioDemodulator.generateFmToneCs8())
                        vm.refreshCaptures()
                        ctrl.recordReplayBytes(demo.length(), "DEMO_FM_TONE.cs8")
                    }) { Text("Gen Demo") }
                    OutlinedButton(onClick = { if (running) ctrl.stop() else ctrl.reset() }) {
                        Text(if (running) "Stop" else "Reset")
                    }
                }
            }
        }
        captures.forEach { cap ->
            Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(cap.file.name, style = MaterialTheme.typography.labelLarge)
                        Text("${cap.bytes / 1024} KB", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                    OutlinedButton(onClick = {
                        val rx = vm.rxControllers[targetRxId]
                        val specRx = vm.batchDRxControllers[targetRxId]
                        val fed = IqReplayEngine.replayFileChunks(cap.file) { chunk ->
                            rx?.feedBytes(chunk, vm.settings.value.centerFreqHz)
                            specRx?.emitSampleEvent()
                        }
                        ctrl.recordReplayBytes(fed, rx?.toolId ?: specRx?.toolId ?: "stats-only")
                    }) { Text("Feed") }
                    Button(onClick = {
                        val rx = vm.rxControllers[targetRxId]
                        vm.registry.acquireRadio(ctrl.toolId)
                        ctrl.startAudioReplay(
                            file = cap.file,
                            sampleRateHz = vm.settings.value.sampleRateHz,
                            targetLabel = rx?.toolId ?: mode.label,
                            onChunk = { chunk -> rx?.feedBytes(chunk, vm.settings.value.centerFreqHz) },
                        )
                    }) { Text("Audio") }
                }
            }
        }
    }
}

@Composable
private fun LookingGlassPanel(vm: MainViewModel) {
    val ctrl = vm.batchCControllers["ui_looking_glass_app"] as? LookingGlassController ?: return
    val startMhz by ctrl.startMhz.collectAsStateWithLifecycle()
    val stopMhz by ctrl.stopMhz.collectAsStateWithLifecycle()
    val snap by ctrl.snapshot.collectAsStateWithLifecycle()
    var sText by remember(startMhz) { mutableStateOf(startMhz.toString()) }
    var eText by remember(stopMhz) { mutableStateOf(stopMhz.toString()) }
    val cs = MaterialTheme.colorScheme

    Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow)) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = sText,
                    onValueChange = { sText = it },
                    label = { Text("Start MHz") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = eText,
                    onValueChange = { eText = it },
                    label = { Text("Stop MHz") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    ctrl.setRange(sText.toIntOrNull() ?: 80, eText.toIntOrNull() ?: 500)
                    ctrl.runSyntheticSweep()
                }) { Text("Run 20 MS/s Sweep") }
                snap?.let { s ->
                    OutlinedButton(onClick = { vm.tuneTo(s.peakFreqHz) }) {
                        Text("Tune Peak")
                    }
                }
            }
            snap?.let { s ->
                Text(
                    "Peak: ${FrequencyMath.formatMhz(s.peakFreqHz)} (${"%.1f".format(s.peakDb)} dB) • ${s.segments} segs",
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.primary,
                )
                Canvas(modifier = Modifier.fillMaxWidth().height(120.dp)) {
                    if (s.binsDb.size > 1) {
                        val path = Path()
                        s.binsDb.forEachIndexed { idx, db ->
                            val x = idx.toFloat() / (s.binsDb.size - 1) * size.width
                            val norm = ((db + 110f) / 70f).coerceIn(0f, 1f)
                            val y = size.height * (1f - norm)
                            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(path, color = cs.primary, style = Stroke(width = 3f))
                    }
                }
            }
        }
    }
}

@Composable
private fun ReconPanel(vm: MainViewModel) {
    val ctrl = vm.batchCControllers["ui_recon"] as? ReconController ?: return
    val squelch by ctrl.squelchDb.collectAsStateWithLifecycle()
    val autoRec by ctrl.autoRecord.collectAsStateWithLifecycle()
    val hits by ctrl.hits.collectAsStateWithLifecycle()
    val entries by vm.freqmanEntries.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme

    Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow)) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Squelch: ${squelch.toInt()} dB", fontFamily = FontFamily.Monospace)
            Slider(value = squelch, onValueChange = { ctrl.setSquelch(it) }, valueRange = -110f..-20f)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text("Auto-record hits")
                Switch(checked = autoRec, onCheckedChange = { ctrl.setAutoRecord(it) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val expanded = BandReconEngine.expandFreqman(entries)
                    val target = expanded.firstOrNull() ?: vm.settings.value.centerFreqHz
                    ctrl.feedSample(target, squelch + 12f, "FREQMAN hit")
                }) { Text("Test Hit") }
                OutlinedButton(onClick = { ctrl.clearHits() }) { Text("Clear (${hits.size})") }
            }
        }
    }
    hits.forEach { h ->
        Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer)) {
            Row(modifier = Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text(FrequencyMath.formatMhz(h.freqHz), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    Text(h.description, style = MaterialTheme.typography.bodySmall)
                }
                Text("${"%.1f".format(h.rssiDb)} dB${if (h.autoRecorded) " • REC" else ""}", fontFamily = FontFamily.Monospace, color = cs.primary)
            }
        }
    }
}

@Composable
private fun SearchPanel(vm: MainViewModel) {
    val ctrl = vm.batchCControllers["ui_search"] as? SearchController ?: return
    val minSnr by ctrl.minSnrDb.collectAsStateWithLifecycle()
    val peaks by ctrl.peaks.collectAsStateWithLifecycle()
    val spec by vm.spectrumState.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme

    Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow)) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Min SNR: ${minSnr.toInt()} dB", fontFamily = FontFamily.Monospace)
            Slider(value = minSnr, onValueChange = { ctrl.setMinSnr(it) }, valueRange = 5f..45f)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val data = spec.spectrum ?: FloatArray(64) { if (it == 20 || it == 48) -52f else -92f }
                    ctrl.scanSpectrum(data, settings.centerFreqHz, settings.sampleRateHz.toLong())
                }) { Text("Scan Current FFT") }
                OutlinedButton(onClick = { ctrl.clear() }) { Text("Clear") }
            }
        }
    }
    peaks.forEach { p ->
        Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer)) {
            Row(modifier = Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("${FrequencyMath.formatMhz(p.freqHz)}  SNR +${"%.1f".format(p.snrDb)} dB", fontFamily = FontFamily.Monospace)
                OutlinedButton(onClick = { vm.tuneTo(p.freqHz) }) { Text("Tune") }
            }
        }
    }
}

@Composable
private fun ScannerPanel(vm: MainViewModel) {
    val ctrl = vm.batchCControllers["scanner"] as? ScannerController ?: return
    val channels by ctrl.channels.collectAsStateWithLifecycle()
    val idx by ctrl.currentIndex.collectAsStateWithLifecycle()
    val entries by vm.freqmanEntries.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = {
            if (channels.isEmpty()) {
                ctrl.setChannels(entries.filter { it.frequencyA > 0L }.mapIndexed { i, e ->
                    ScanChannel(e.frequencyA, e.description.ifBlank { "CH ${i + 1}" }, priority = i == 0)
                })
            }
            ctrl.step()?.let { vm.tuneTo(it.freqHz) }
        }) { Text("Step Next") }
        OutlinedButton(onClick = {
            ctrl.setChannels(entries.filter { it.frequencyA > 0L }.mapIndexed { i, e ->
                ScanChannel(e.frequencyA, e.description.ifBlank { "CH ${i + 1}" }, priority = i == 0)
            })
        }) { Text("Load Bank") }
    }
    channels.forEachIndexed { i, ch ->
        Card(colors = CardDefaults.cardColors(containerColor = if (i == idx) cs.primaryContainer else cs.surfaceContainer)) {
            Row(modifier = Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("${ch.label}${if (ch.priority) " ★" else ""}", fontWeight = FontWeight.SemiBold)
                    Text(FrequencyMath.formatMhz(ch.freqHz), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(selected = ch.priority, onClick = { ctrl.togglePriority(ch.freqHz) }, label = { Text("PRI") })
                    FilterChip(selected = ch.lockedOut, onClick = { ctrl.toggleLockout(ch.freqHz) }, label = { Text("LOCK") })
                }
            }
        }
    }
}

@Composable
private fun SignalHunterPanel(vm: MainViewModel) {
    val ctrl = vm.batchCControllers["signal_hunter"] as? SignalHunterController ?: return
    val samples by ctrl.samples.collectAsStateWithLifecycle()
    val peak by ctrl.peakRssi.collectAsStateWithLifecycle()
    val spec by vm.spectrumState.collectAsStateWithLifecycle()
    var heading by remember { mutableFloatStateOf(0f) }
    val cs = MaterialTheme.colorScheme

    Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow)) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Heading: ${heading.toInt()}° • Peak: ${"%.1f".format(peak)} dB", fontFamily = FontFamily.Monospace)
            Slider(value = heading, onValueChange = { heading = it }, valueRange = 0f..359f)
            Text("Est. Bearing: ${ctrl.estimatedBearing()?.let { "${"%.1f".format(it)}°" } ?: "—"}", style = MaterialTheme.typography.titleMedium, color = cs.primary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { ctrl.addSample(heading.toDouble(), spec.peakDb) }) { Text("Log Bearing") }
                OutlinedButton(onClick = { ctrl.clear() }) { Text("Clear (${samples.size})") }
            }
        }
    }
}

@Composable
private fun FoxhuntPanel(vm: MainViewModel) {
    val ctrl = vm.batchCControllers["foxhunt"] as? FoxhuntController ?: return
    val rssi by ctrl.currentRssi.collectAsStateWithLifecycle()
    val bearings by ctrl.bearings.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme

    Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow)) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("RSSI: ${"%.1f".format(rssi)} dBm • Click interval: ${SignalHunterEngine.geigerIntervalMs(rssi)} ms", fontFamily = FontFamily.Monospace)
            Slider(value = rssi, onValueChange = { ctrl.updateRssi(it) }, valueRange = -115f..-15f)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { ctrl.logBearing((bearings.size * 35.0) % 360.0) }) { Text("Pin Bearing") }
                OutlinedButton(onClick = { ctrl.clear() }) { Text("Clear (${bearings.size})") }
            }
        }
    }
    bearings.forEach { b ->
        Text("• ${"%.0f".format(b.headingDeg)}° @ ${"%.1f".format(b.rssiDb)} dBm", fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun DetectorPanel(vm: MainViewModel) {
    val ctrl = vm.batchCControllers["detector_rx"] as? DetectorController ?: return
    val baseline by ctrl.baselineDb.collectAsStateWithLifecycle()
    val level by ctrl.currentLevel.collectAsStateWithLifecycle()
    val events by ctrl.events.collectAsStateWithLifecycle()
    val spec by vm.spectrumState.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme

    Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow)) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(shape = RoundedCornerShape(8.dp), color = if (level == DetectorLevel.Quiet) cs.secondaryContainer else cs.errorContainer) {
                Text("LEVEL: ${level.label}", modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp), fontWeight = FontWeight.Bold)
            }
            Text("Baseline: ${"%.1f".format(baseline)} dB • Live Peak: ${"%.1f".format(spec.peakDb)} dB", fontFamily = FontFamily.Monospace)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { ctrl.calibrate(spec.noiseFloorDb) }) { Text("Calibrate") }
                OutlinedButton(onClick = { ctrl.evaluatePeak(spec.peakDb) }) { Text("Sample") }
                OutlinedButton(onClick = { ctrl.clear() }) { Text("Clear") }
            }
        }
    }
    events.forEach { e ->
        Text("${e.level.label}: +${"%.1f".format(e.deltaDb)} dB (peak ${"%.1f".format(e.peakDb)} dB)", fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun HopperPanel(vm: MainViewModel) {
    val ctrl = vm.batchCControllers["hopper"] as? HopperController ?: return
    val events by ctrl.events.collectAsStateWithLifecycle()
    val summary = remember(events) { FreqHopperEngine.summarize(events) }
    val cs = MaterialTheme.colorScheme

    Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow)) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "Hops: ${summary.hopCount} • Channels: ${summary.uniqueChannels} • Rate: ${"%.1f".format(summary.hopsPerSec)} /s",
                fontFamily = FontFamily.Monospace,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val f = 2_402_000_000L + ((events.size % 5) * 2_000_000L)
                    ctrl.recordHop(f, -55f - (events.size % 8))
                }) { Text("Log Hop") }
                OutlinedButton(onClick = { ctrl.clear() }) { Text("Clear") }
            }
        }
    }
    summary.occupancy.forEach { (freq, count) ->
        Text("${FrequencyMath.formatMhz(freq)} : $count hits", fontFamily = FontFamily.Monospace)
    }
}

@Composable
fun TimeSinkScreen(vm: MainViewModel) {
    val ctrl = vm.batchCControllers["time_sink"] as? TimeSinkController ?: return
    val stats by ctrl.stats.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Samples: ${stats.sampleCount} • RMS: ${"%.3f".format(stats.rms)} • Peak: ${"%.3f".format(stats.peak)}", fontFamily = FontFamily.Monospace)
                Text("DC Offset I/Q: ${"%.3f".format(stats.meanI)} / ${"%.3f".format(stats.meanQ)} • Crest: ${"%.1f".format(stats.crestFactorDb)} dB", style = MaterialTheme.typography.bodySmall)
                Button(onClick = { ctrl.loadDemo() }) { Text("Refresh Demo I/Q") }
            }
        }
        Canvas(modifier = Modifier.fillMaxWidth().height(130.dp)) {
            val mid = size.height / 2f
            val n = stats.iTrace.size
            if (n > 1) {
                val pi = Path()
                val pq = Path()
                for (k in 0 until n) {
                    val x = k.toFloat() / (n - 1) * size.width
                    val yi = mid - stats.iTrace[k] * (mid * 0.85f)
                    val yq = mid - stats.qTrace[k] * (mid * 0.85f)
                    if (k == 0) { pi.moveTo(x, yi); pq.moveTo(x, yq) } else { pi.lineTo(x, yi); pq.lineTo(x, yq) }
                }
                drawPath(pi, color = cs.primary, style = Stroke(2.5f))
                drawPath(pq, color = cs.tertiary, style = Stroke(2.5f))
            }
        }
        Canvas(modifier = Modifier.fillMaxWidth().height(150.dp)) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val r = minOf(cx, cy) * 0.85f
            for (k in stats.iTrace.indices) {
                drawCircle(
                    color = cs.primary,
                    radius = 3.5f,
                    center = Offset(cx + stats.iTrace[k] * r, cy - stats.qTrace[k] * r),
                )
            }
        }
    }
}

@Composable
fun WardriveMapScreen(vm: MainViewModel) {
    val ctrl = vm.batchCControllers["wardrivemap"] as? WardriveController ?: return
    val points by ctrl.points.collectAsStateWithLifecycle()
    var csvStatus by remember { mutableStateOf("") }
    val cs = MaterialTheme.colorScheme

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                ctrl.addPoint(
                    WardrivePoint(
                        "AA:BB:CC:00:00:%02X".format(points.size and 0xFF),
                        "FieldAP-${points.size + 1}",
                        "[WPA2-PSK-CCMP]",
                        1 + (points.size % 11),
                        -60 - (points.size % 25),
                        12.97 + (points.size * 0.001),
                        77.59 + ((points.size % 4) * 0.001),
                        "WIFI",
                    ),
                )
            }) { Text("Log Pin") }
            OutlinedButton(onClick = {
                val out = File(vm.notesDir, "wardrive.csv")
                out.writeText(ctrl.exportCsv())
                csvStatus = "Exported ${points.size} rows -> ${out.name}"
            }) { Text("Export WiGLE") }
            OutlinedButton(onClick = { ctrl.clear() }) { Text("Clear") }
        }
        if (csvStatus.isNotBlank()) Text(csvStatus, style = MaterialTheme.typography.labelSmall, color = cs.primary)
        Text("Points logged: ${points.size}", fontFamily = FontFamily.Monospace)
        points.take(20).forEach { p ->
            Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer)) {
                Text(
                    "${p.ssid} (${p.bssidOrId}) ch=${p.channel} ${p.rssiDbm}dBm @ %.4f,%.4f".format(p.lat, p.lon),
                    modifier = Modifier.padding(10.dp),
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
fun RemoteBridgeScreen(vm: MainViewModel) {
    val ctrl = vm.batchCControllers["remote"] as? RemoteController ?: return
    val log by ctrl.log.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var cmdText by remember { mutableStateOf("STATUS") }
    val cs = MaterialTheme.colorScheme

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = cmdText,
            onValueChange = { cmdText = it },
            label = { Text("Command (FREQ <hz>, SR <hz>, STATUS, GET_PEAK, STOP)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                when (val cmd = RemoteBridgeEngine.parseCommand(cmdText)) {
                    is RemoteCommand.SetFreq -> {
                        vm.tuneTo(cmd.freqHz)
                        ctrl.appendLog("OK FREQ ${cmd.freqHz}")
                    }
                    is RemoteCommand.SetSampleRate -> {
                        vm.updateSettings { it.copy(sampleRateHz = cmd.sampleRateHz.coerceIn(2_000_000, 20_000_000)) }
                        ctrl.appendLog("OK SR ${cmd.sampleRateHz}")
                    }
                    RemoteCommand.Status -> ctrl.appendLog("OK FREQ=${settings.centerFreqHz} SR=${settings.sampleRateHz}")
                    RemoteCommand.GetPeak -> ctrl.appendLog("OK PEAK=${vm.spectrumState.value.peakFreqHz} (${"%.1f".format(vm.spectrumState.value.peakDb)}dB)")
                    RemoteCommand.StopAll -> {
                        vm.registry.stopAll()
                        ctrl.appendLog("OK STOP_ALL")
                    }
                    is RemoteCommand.Invalid -> ctrl.appendLog("ERR UNKNOWN '${cmd.raw}'")
                }
            }) { Text("Run") }
            OutlinedButton(onClick = { ctrl.clearLog() }) { Text("Clear") }
        }
        log.forEach { line ->
            Text(line, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
    }
}
