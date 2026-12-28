package com.halfclub.rf.apps

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halfclub.rf.BuildConfig
import com.halfclub.rf.MainViewModel
import com.halfclub.rf.core.model.ColormapType
import com.halfclub.rf.core.model.FrequencyMath
import com.halfclub.rf.core.model.ItuRegion
import com.halfclub.rf.core.model.ThemeMode

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val spec by vm.spectrumState.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme

    var ppmText by remember(settings.ppmCorrection) { mutableStateOf(settings.ppmCorrection.toString()) }
    var convText by remember(settings.converterOffsetHz) { mutableStateOf((settings.converterOffsetHz / 1_000L).toString()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Settings & Radio Calibration", style = MaterialTheme.typography.titleLarge)

        // Theme & field ergonomics
        Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Display & Field Mode", style = MaterialTheme.typography.titleMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { vm.updateSettings { it.copy(themeMode = mode) } },
                            label = { Text(mode.label) },
                        )
                    }
                }
                Text("Waterfall Colormap", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ColormapType.entries.forEach { cm ->
                        FilterChip(
                            selected = settings.colormap == cm,
                            onClick = { vm.updateSettings { it.copy(colormap = cm) } },
                            label = { Text(cm.label) },
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Auto-scale dB floor")
                    Switch(
                        checked = settings.autoScale,
                        onCheckedChange = { v -> vm.updateSettings { it.copy(autoScale = v) } },
                    )
                }
            }
        }

        // Hardware & calibration (persisted via DataStore)
        Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("HackRF Calibration (Persistent)", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = ppmText,
                    onValueChange = {
                        ppmText = it
                        it.toDoubleOrNull()?.let { ppm -> vm.updateSettings { s -> s.copy(ppmCorrection = ppm) } }
                    },
                    label = { Text("Crystal PPM correction") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = convText,
                    onValueChange = {
                        convText = it
                        it.toLongOrNull()?.let { khz -> vm.updateSettings { s -> s.copy(converterOffsetHz = khz * 1_000L) } }
                    },
                    label = { Text("Up/Down-converter offset (kHz, e.g. 125000)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("ITU Region (FM de-emphasis & TX policy)", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ItuRegion.entries.forEach { region ->
                        FilterChip(
                            selected = settings.ituRegion == region,
                            onClick = { vm.updateSettings { it.copy(ituRegion = region) } },
                            label = { Text("${region.name} (${region.fmDeemphasisUs}µs)") },
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Bias Tee (3.3 V antenna port)")
                        Text("Only enable for active antennas/LNAs", style = MaterialTheme.typography.labelSmall, color = cs.error)
                    }
                    Switch(
                        checked = settings.biasTeeEnabled,
                        onCheckedChange = { v -> vm.updateSettings { it.copy(biasTeeEnabled = v) } },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Demo IQ stream when detached")
                    Switch(
                        checked = settings.demoMode,
                        onCheckedChange = { v ->
                            vm.updateSettings { it.copy(demoMode = v) }
                            if (v) vm.startStream() else vm.stopStream()
                        },
                    )
                }
                Text("TX VGA Gain: ${settings.txVgaGainDb} dB", style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = settings.txVgaGainDb.toFloat(),
                    onValueChange = { v -> vm.updateSettings { it.copy(txVgaGainDb = FrequencyMath.quantizeTxGain(v.toInt())) } },
                    valueRange = 0f..47f,
                )
            }
        }

        // Engine & Attribution
        Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("About HalfClubRF", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Version ${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})",
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelMedium,
                )
                Text(
                    "Native C++20/NDK DSP: ${if (spec.nativeLoaded) "Loaded (16KB page aligned)" else "Not loaded"}",
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.primary,
                )
                Text(
                    "Inspired by PortaPack Mayhem, All-Radio-Tools, hackrf_android, and libhackrf. " +
                        "Licensed under GPL-3.0 obligations; see docs/ATTRIBUTION_NOTES.md.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                )
                Text(
                    "Responsible Use: RX is passive; future TX features are strictly limited to authorized amateur bands with licence & callsign checks.",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = cs.tertiary,
                )
            }
        }
    }
}
