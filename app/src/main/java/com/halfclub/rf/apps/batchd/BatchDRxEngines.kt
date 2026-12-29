package com.halfclub.rf.apps.batchd

import com.halfclub.rf.apps.rx.RxDspBits
import com.halfclub.rf.core.registry.ToolCategory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Standard 5.8 GHz analog FPV frequency table (Raceband + FatShark + Band A/B/E). */
object FpvBandTable {
    data class FpvChannel(val band: String, val ch: Int, val freqMhz: Int)

    val Raceband: List<FpvChannel> = listOf(
        FpvChannel("R", 1, 5658),
        FpvChannel("R", 2, 5695),
        FpvChannel("R", 3, 5732),
        FpvChannel("R", 4, 5769),
        FpvChannel("R", 5, 5806),
        FpvChannel("R", 6, 5843),
        FpvChannel("R", 7, 5880),
        FpvChannel("R", 8, 5917),
    )

    fun nearestChannel(freqHz: Long): FpvChannel {
        val mhz = freqHz / 1_000_000L
        return Raceband.minByOrNull { kotlin.math.abs(it.freqMhz - mhz) } ?: Raceband.first()
    }
}

/** Cellular ARFCN/EARFCN/UARFCN downlink frequency calculators (passive energy scan only). */
object CellularChannelMath {
    fun gsmArfcnToDownlinkMhz(arfcn: Int): Double = when (arfcn) {
        in 1..124 -> 935.0 + 0.2 * arfcn
        in 512..885 -> 1805.2 + 0.2 * (arfcn - 512)
        else -> 935.0
    }

    fun umtsUarfcnToDownlinkMhz(uarfcn: Int): Double = when (uarfcn) {
        in 10562..10838 -> 0.2 * uarfcn // Band 1
        in 2937..3088 -> 0.2 * uarfcn + 340.0 // Band 8
        else -> 2110.0
    }

    fun lteEarfcnToDownlinkMhz(earfcn: Int): Double = when (earfcn) {
        in 0..599 -> 2110.0 + 0.1 * earfcn // Band 1
        in 1200..1949 -> 1805.0 + 0.1 * (earfcn - 1200) // Band 3
        in 2750..3449 -> 2620.0 + 0.1 * (earfcn - 2750) // Band 7
        else -> 1805.0
    }

    fun nrArfcnToMhz(nrArfcn: Int): Double = when {
        nrArfcn in 0..599999 -> nrArfcn * 0.005
        nrArfcn in 600000..2016666 -> 3000.0 + (nrArfcn - 600000) * 0.015
        else -> 3500.0
    }
}

/** Passive Sub-GHz framed chat codec with CRC-16/CCITT integrity check. */
object SubGhzChatCodec {
    fun encode(callsign: String, message: String): ByteArray {
        val text = "${callsign.trim().uppercase().take(10)}:${message.trim().take(80)}"
        val body = text.toByteArray(Charsets.UTF_8)
        val crc = RxDspBits.crc16Ccitt(body)
        return byteArrayOf(0x5A, body.size.toByte()) + body + byteArrayOf(
            ((crc ushr 8) and 0xFF).toByte(),
            (crc and 0xFF).toByte(),
        )
    }

    fun decode(frame: ByteArray): Pair<String, String>? {
        if (frame.size < 6 || (frame[0].toInt() and 0xFF) != 0x5A) return null
        val len = frame[1].toInt() and 0xFF
        if (frame.size < 2 + len + 2) return null
        val body = frame.copyOfRange(2, 2 + len)
        val rxCrc = ((frame[2 + len].toInt() and 0xFF) shl 8) or (frame[3 + len].toInt() and 0xFF)
        if (RxDspBits.crc16Ccitt(body) != rxCrc) return null
        val text = body.toString(Charsets.UTF_8)
        val sep = text.indexOf(':')
        if (sep <= 0) return null
        return text.substring(0, sep) to text.substring(sep + 1)
    }
}

/** Generic passive specialized RX controller for Batch D niche protocols & energy scans. */
class SpecializedRxController(
    toolId: String,
    displayName: String,
    defaultFreqHz: Long,
    val protocolNote: String,
) : BaseBatchDController(toolId, displayName, ToolCategory.Rx, defaultFreqHz) {
    private val _events = MutableStateFlow<List<String>>(emptyList())
    val events: StateFlow<List<String>> = _events.asStateFlow()

    fun emitSampleEvent(customInput: String = ""): String {
        val msg = when (toolId) {
            "tetra_rx" -> "TETRA signaling: MCC=404 MNC=45 LA=1024 CC=42 (no voice)"
            "iridium_rx" -> "Iridium IBC: 1626.270 MHz RA burst sync=OK SNR=+9dB"
            "gsm_rx" -> {
                val arfcn = customInput.toIntOrNull() ?: 50
                "GSM ARFCN $arfcn -> ${"%.1f".format(CellularChannelMath.gsmArfcnToDownlinkMhz(arfcn))} MHz (passive scan)"
            }
            "umts_rx" -> {
                val u = customInput.toIntOrNull() ?: 10662
                "UMTS UARFCN $u -> ${"%.1f".format(CellularChannelMath.umtsUarfcnToDownlinkMhz(u))} MHz (energy scan)"
            }
            "lte_rx" -> {
                val e = customInput.toIntOrNull() ?: 1300
                "LTE EARFCN $e -> ${"%.1f".format(CellularChannelMath.lteEarfcnToDownlinkMhz(e))} MHz (PSS/SSS energy)"
            }
            "nr_rx" -> {
                val n = customInput.toIntOrNull() ?: 633334
                "5G NR ARFCN $n -> ${"%.2f".format(CellularChannelMath.nrArfcnToMhz(n))} MHz (SSB energy)"
            }
            "fpv_rx" -> {
                val ch = FpvBandTable.nearestChannel(defaultFreqHz)
                "FPV tuned ${ch.band}${ch.ch} (${ch.freqMhz} MHz) • NTSC/PAL carrier monitor"
            }
            "fpv_detect" -> {
                val ch = FpvBandTable.Raceband.first()
                "FPV spike detected on ${ch.band}${ch.ch} (${ch.freqMhz} MHz) +22 dB"
            }
            "analogtv" -> "Analog TV HSync=15.625 kHz (PAL 625i) • Video SNR=+11dB"
            "tempest_rx" -> "TEMPEST raster sync lock: 1920x1080@60Hz (passive EM lab)"
            "subghz_chat" -> {
                val pkt = SubGhzChatCodec.encode("FIELD1", customInput.ifBlank { "HELLO 73" })
                val dec = SubGhzChatCodec.decode(pkt)
                if (dec != null) "[${dec.first}] ${dec.second} (CRC16 OK)" else "CRC ERR"
            }
            else -> "Passive RX observation recorded"
        }
        _events.value = (listOf(msg) + _events.value).take(80)
        setSummary(msg)
        return msg
    }

    fun clear() {
        _events.value = emptyList()
        setSummary("Cleared")
    }
}

/** Instantiates all 11 Batch D specialized/niche passive RX controllers. */
fun allBatchDRxControllers(): List<SpecializedRxController> = listOf(
    SpecializedRxController("tetra_rx", "TETRA Signaling", 390_000_000L, "Cell/call signaling only (no voice decryption)"),
    SpecializedRxController("iridium_rx", "Iridium RX", 1_626_270_000L, "1.6 GHz DQPSK burst / ring-alert monitor"),
    SpecializedRxController("gsm_rx", "GSM Energy Scan", 945_000_000L, "Passive BCCH/ARFCN power scan"),
    SpecializedRxController("umts_rx", "UMTS Energy Scan", 2_132_400_000L, "Passive UARFCN power scan"),
    SpecializedRxController("lte_rx", "LTE Energy Scan", 1_815_000_000L, "Passive EARFCN/PSS energy scan"),
    SpecializedRxController("nr_rx", "5G NR Energy Scan", 3_500_000_000L, "Passive NR-ARFCN SSB energy scan"),
    SpecializedRxController("fpv_rx", "FPV Video Monitor", 5_806_000_000L, "5.8 GHz analog Raceband channel monitor"),
    SpecializedRxController("fpv_detect", "FPV Detector", 5_732_000_000L, "5.8 GHz analog FPV spike detector"),
    SpecializedRxController("analogtv", "Analog TV Analyzer", 471_250_000L, "PAL/NTSC HSync/VSync line analyzer"),
    SpecializedRxController("tempest_rx", "TEMPEST Lab RX", 148_500_000L, "Passive EM raster sync visualizer"),
    SpecializedRxController("subghz_chat", "Sub-GHz Chat", 433_920_000L, "CRC-16 framed ISM/ham text packets"),
)
