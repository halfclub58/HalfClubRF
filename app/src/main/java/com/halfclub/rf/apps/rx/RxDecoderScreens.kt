package com.halfclub.rf.apps.rx

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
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

/** Instantiates all 43 Batch B standard RX decoders in stable order. */
fun allBatchBDecoders(): List<RxDecoder> = listOf(
    // Audio / Analog (4)
    AnalogAudioDecoder(),
    FmRadioDecoder(),
    RdsRxDecoder(),
    TunerDecoder(),
    // Aviation / Marine (5)
    AdsbRxDecoder(),
    EhsRxDecoder(),
    AisRxDecoder(),
    AcarsRxDecoder(),
    Vdl2RxDecoder(),
    // Packet / Pagers / Sondes (8)
    AprsRxDecoder(),
    AfskRxDecoder(),
    KissTncDecoder(),
    PocsagRxDecoder(),
    FlexRxDecoder(),
    TwoToneRxDecoder(),
    SondeRxDecoder(),
    HorusRxDecoder(),
    // BLE / OpenDroneID / Sub-GHz / Meters (11)
    BtleRxDecoder(),
    BleScannerRxDecoder(),
    OdidRxDecoder(),
    SubGhzDecoder(),
    ProtoViewDecoder(),
    WeatherStationDecoder(),
    TpmsRxDecoder(),
    KeyfobRxDecoder(),
    ErtMeterDecoder(),
    WmbusRxDecoder(),
    SigfoxRxDecoder(),
    // ISM 2.4GHz / HF / Media / Special (15)
    NrfRxDecoder(),
    AntPlusRxDecoder(),
    WifiRxDecoder(),
    Ft8RxDecoder(),
    WsprRxDecoder(),
    RttyRxDecoder(),
    WefaxRxDecoder(),
    MorseRadioDecoder(),
    SstvRxDecoder(),
    LrptRxDecoder(),
    NoaaAptRxDecoder(),
    DabRxDecoder(),
    EpirbRxDecoder(),
    SubcarRxDecoder(),
    VorRxDecoder(),
)

private enum class RxFilter(val label: String, val ids: Set<String>?) {
    All("All (54)", null),
    Audio("Audio", setOf("analog_audio", "fmradio", "rds_rx", "tuner", "dab_rx", "subcarrx")),
    AirMarine("Air/Marine", setOf("adsbrx", "ehs_rx", "ais_rx", "acars_rx", "vdl2_rx", "vor_rx", "epirb_rx")),
    PagerPacket("Packet/Pager", setOf("aprs_rx", "afsk_rx", "kiss_tnc", "pocsag_app", "flex_rx", "two_tone_rx", "ui_sonde", "horus_rx")),
    SubGhzBle("SubGHz/BLE", setOf("ui_btle_rx", "ble_rx_app", "odid_rx", "ui_subghzd", "protoview", "ui_weatherstation", "tpmsrx", "keyfob", "ert", "wmbus_rx", "ui_sigfrx")),
    HfSat("HF/Sat/2.4G", setOf("nrf_rx", "antplus_rx", "wifi_rx", "ft8_rx", "wspr_rx", "rtty_rx", "wefax_rx", "morse_radio", "sstvrx", "lrpt_rx", "noaaapt_rx")),
    Specialized("Specialized (11)", setOf("tetra_rx", "iridium_rx", "gsm_rx", "umts_rx", "lte_rx", "nr_rx", "fpv_rx", "fpv_detect", "analogtv", "tempest_rx", "subghz_chat")),
}

@Composable
fun RxHubScreen(vm: MainViewModel) {
    var activeId by remember { mutableStateOf<String?>(null) }
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(RxFilter.All) }

    val activeController = activeId?.let { vm.rxControllers[it] }
    if (activeController != null) {
        RxDecoderDetailScreen(
            controller = activeController,
            vm = vm,
            onBack = { activeId = null },
        )
        return
    }
    val activeSpecialized = activeId?.let { vm.batchDRxControllers[it] }
    if (activeSpecialized != null) {
        com.halfclub.rf.apps.batchd.BatchDRxScreen(
            ctrl = activeSpecialized,
            vm = vm,
            onBack = { activeId = null },
        )
        return
    }

    val allRxEntries = remember {
        ToolRegistry.MayhemCatalog.filter { it.category == ToolCategory.Rx }
    }
    val filtered = remember(search, filter, allRxEntries) {
        val q = search.trim().lowercase()
        allRxEntries.filter { entry ->
            val inGroup = filter.ids == null || entry.id in filter.ids!!
            val matchesText = q.isEmpty() ||
                entry.name.lowercase().contains(q) ||
                entry.description.lowercase().contains(q) ||
                entry.id.lowercase().contains(q)
            inGroup && matchesText
        }
    }

    val cs = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("RX Decoders", style = MaterialTheme.typography.titleLarge)
        Text(
            "${vm.rxControllers.size} Batch B + ${vm.batchDRxControllers.size} Batch D passive RX modules.",
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurfaceVariant,
        )
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            label = { Text("Search decoders") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            RxFilter.entries.forEach { f ->
                FilterChip(
                    selected = filter == f,
                    onClick = { filter = f },
                    label = { Text(f.label) },
                )
            }
        }
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(filtered, key = { it.id }) { app ->
                val controller = vm.rxControllers[app.id]
                val specController = vm.batchDRxControllers[app.id]
                val running = controller?.isRunning?.collectAsStateWithLifecycle()?.value
                    ?: specController?.isRunning?.collectAsStateWithLifecycle()?.value
                    ?: false
                val clickable = controller != null || specController != null
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = clickable) { activeId = app.id },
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
                            if (controller != null) {
                                Text(
                                    "${FrequencyMath.formatMhz(controller.decoder.defaultFreqHz)} • ${controller.decoder.modulation}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = cs.primary,
                                )
                            } else if (specController != null) {
                                Text(
                                    "${FrequencyMath.formatMhz(specController.defaultFreqHz)} • Passive",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = cs.primary,
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = when {
                                running -> cs.primary
                                clickable -> cs.primaryContainer
                                else -> cs.surfaceContainerHighest
                            },
                        ) {
                            Text(
                                text = if (running) "LIVE" else app.milestone.badge,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (running) cs.onPrimary else cs.onPrimaryContainer,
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
private fun RxDecoderDetailScreen(
    controller: RxDecoderController,
    vm: MainViewModel,
    onBack: () -> Unit,
) {
    val running by controller.isRunning.collectAsStateWithLifecycle()
    val packets by controller.packets.collectAsStateWithLifecycle()
    val good by controller.goodCount.collectAsStateWithLifecycle()
    val bad by controller.badCount.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    val dec = controller.decoder

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(dec.name, style = MaterialTheme.typography.titleLarge)
                Text(
                    "${dec.id} • ${dec.modulation} • SR ${dec.defaultSampleRateHz / 1000} kS/s",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = cs.onSurfaceVariant,
                )
            }
            IconButton(onClick = { controller.clear() }) {
                Icon(Icons.Default.ClearAll, contentDescription = "Clear")
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerHigh),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("Default: ${FrequencyMath.formatMhz(dec.defaultFreqHz)}", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    Text("Radio: ${FrequencyMath.formatMhz(settings.centerFreqHz)}", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
                OutlinedButton(onClick = {
                    vm.tuneTo(dec.defaultFreqHz)
                }) {
                    Text("Tune")
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    if (running) {
                        controller.stop()
                    } else {
                        vm.registry.acquireRadio(controller.toolId)
                        controller.start()
                    }
                },
                modifier = Modifier.weight(1f),
            ) {
                Icon(if (running) Icons.Default.Stop else Icons.Default.PlayArrow, contentDescription = null)
                Text(if (running) " Stop RX" else " Start RX")
            }
            OutlinedButton(
                onClick = { controller.emitDemo(settings.centerFreqHz) },
                modifier = Modifier.weight(1f),
            ) {
                Text("Demo Frame")
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(shape = RoundedCornerShape(8.dp), color = cs.primaryContainer) {
                Text(
                    "GOOD: $good",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            Surface(shape = RoundedCornerShape(8.dp), color = cs.errorContainer) {
                Text(
                    "BAD: $bad",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            Surface(shape = RoundedCornerShape(8.dp), color = cs.surfaceContainerHighest) {
                Text(
                    "BUF: ${packets.size}",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }

        if (packets.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow),
            ) {
                Text(
                    "No decoded frames yet. Tap 'Demo Frame' to inject a synthetic packet or 'Start RX' to arm the decoder.",
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(packets) { pkt ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = if (pkt.crcOk) cs.surfaceContainerLow else cs.errorContainer.copy(alpha = 0.4f),
                        ),
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(pkt.protocol, style = MaterialTheme.typography.labelMedium, color = cs.primary, fontWeight = FontWeight.Bold)
                                Text(
                                    "${"%.0f".format(pkt.rssiDb)} dBm • ${if (pkt.crcOk) "CRC OK" else "CRC ERR"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                            Text(pkt.summary, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
                            if (pkt.details.isNotBlank()) {
                                Text(pkt.details, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}
