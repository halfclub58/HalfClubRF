package com.halfclub.rf.apps.batchd

import com.halfclub.rf.core.registry.SdrToolController
import com.halfclub.rf.core.registry.ToolCategory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.PI
import kotlin.math.sin

/** Base typed controller for all Batch D TX and specialized RX modules. */
abstract class BaseBatchDController(
    override val toolId: String,
    override val displayName: String,
    override val category: ToolCategory,
    val defaultFreqHz: Long,
) : SdrToolController {
    protected val _running = MutableStateFlow(false)
    override val isRunning: StateFlow<Boolean> = _running.asStateFlow()

    private val _lastSummary = MutableStateFlow("Idle")
    val lastSummary: StateFlow<String> = _lastSummary.asStateFlow()

    protected fun setSummary(msg: String) {
        _lastSummary.value = msg
    }

    open fun start() {
        _running.value = true
    }

    override fun stop() {
        _running.value = false
    }
}

/**
 * Safety & licensing gate for authorized amateur/lab TX modules.
 * All TX controllers generate baseband preview buffers only and refuse to arm
 * outside whitelisted amateur/ISM bands or without a valid callsign when required.
 */
object TxBandGuard {
    data class BandRange(val name: String, val startHz: Long, val endHz: Long, val isAmateur: Boolean)

    val AllowedBands: List<BandRange> = listOf(
        BandRange("80m Ham", 3_500_000L, 4_000_000L, true),
        BandRange("40m Ham", 7_000_000L, 7_300_000L, true),
        BandRange("20m Ham", 14_000_000L, 14_350_000L, true),
        BandRange("15m Ham", 21_000_000L, 21_450_000L, true),
        BandRange("10m Ham", 28_000_000L, 29_700_000L, true),
        BandRange("2m Ham", 144_000_000L, 148_000_000L, true),
        BandRange("70cm Ham", 420_000_000L, 450_000_000L, true),
        BandRange("23cm Ham", 1_240_000_000L, 1_300_000_000L, true),
        BandRange("ISM 433 Lab", 433_050_000L, 434_790_000L, false),
        BandRange("ISM 868 Lab", 868_000_000L, 868_600_000L, false),
        BandRange("ISM 915 Lab", 902_000_000L, 928_000_000L, false),
    )

    private val callsignRegex = Regex("^[A-Z0-9]{1,3}[0-9][A-Z0-9]{1,4}(-[0-9]{1,2})?$")

    fun matchingBand(freqHz: Long): BandRange? =
        AllowedBands.firstOrNull { freqHz in it.startHz..it.endHz }

    fun isValidCallsign(callsign: String): Boolean =
        callsignRegex.matches(callsign.trim().uppercase())

    fun checkAuthorized(freqHz: Long, callsign: String, requireCallsign: Boolean): Pair<Boolean, String> {
        val band = matchingBand(freqHz)
            ?: return false to "BLOCKED: ${freqHz / 1e6} MHz outside authorized ham/lab bands"
        if (requireCallsign && !isValidCallsign(callsign)) {
            return false to "BLOCKED: Enter a valid amateur callsign first"
        }
        return true to "OK (${band.name}, dry-run baseband)"
    }
}

/** Shared baseband DSP synthesis helpers for TX previews. */
object TxBaseband {
    private val morseMap = mapOf(
        'A' to ".-", 'B' to "-...", 'C' to "-.-.", 'D' to "-..", 'E' to ".",
        'F' to "..-.", 'G' to "--.", 'H' to "....", 'I' to "..", 'J' to ".---",
        'K' to "-.-", 'L' to ".-..", 'M' to "--", 'N' to "-.", 'O' to "---",
        'P' to ".--.", 'Q' to "--.-", 'R' to ".-.", 'S' to "...", 'T' to "-",
        'U' to "..-", 'V' to "...-", 'W' to ".--", 'X' to "-..-", 'Y' to "-.--",
        'Z' to "--..", '0' to "-----", '1' to ".----", '2' to "..---", '3' to "...--",
        '4' to "....-", '5' to ".....", '6' to "-....", '7' to "--...", '8' to "---..",
        '9' to "----.", '/' to "-..-.",
    )

    private val baudotLtrs = mapOf(
        'E' to 1, '\n' to 2, 'A' to 3, ' ' to 4, 'S' to 5, 'I' to 6, 'U' to 7,
        '\r' to 8, 'D' to 9, 'R' to 10, 'J' to 11, 'N' to 12, 'F' to 13, 'C' to 14,
        'K' to 15, 'T' to 16, 'Z' to 17, 'L' to 18, 'W' to 19, 'H' to 20, 'Y' to 21,
        'P' to 22, 'Q' to 23, 'O' to 24, 'B' to 25, 'G' to 26, 'M' to 28, 'X' to 29,
        'V' to 30,
    )

    fun encodeMorse(text: String): String =
        text.uppercase().trim().split(Regex("\\s+")).joinToString(" / ") { word ->
            word.mapNotNull { morseMap[it] }.joinToString(" ")
        }

    fun encodeBaudot(text: String): ByteArray {
        val out = ArrayList<Byte>()
        for (ch in text.uppercase()) {
            baudotLtrs[ch]?.let { out.add(it.toByte()) }
        }
        return out.toByteArray()
    }

    /** Generates signed 8-bit sine tone samples for bench verification. */
    fun sineToneCs8(freqHz: Double, sampleRateHz: Double, count: Int, amp: Int = 90): ByteArray {
        val out = ByteArray(count * 2)
        val clampedAmp = amp.coerceIn(1, 120)
        for (n in 0 until count) {
            val phase = 2.0 * PI * freqHz * n / sampleRateHz
            out[2 * n] = (kotlin.math.cos(phase) * clampedAmp).toInt().toByte()
            out[2 * n + 1] = (sin(phase) * clampedAmp).toInt().toByte()
        }
        return out
    }

    /** Encodes a minimal AX.25 UI APRS beacon string (callsign + lat/lon + comment). */
    fun formatAprsPacket(callsign: String, latDeg: Double, lonDeg: Double, comment: String): String {
        val latDir = if (latDeg >= 0) "N" else "S"
        val lonDir = if (lonDeg >= 0) "E" else "W"
        val latAbs = kotlin.math.abs(latDeg)
        val lonAbs = kotlin.math.abs(lonDeg)
        val latD = latAbs.toInt()
        val latM = (latAbs - latD) * 60.0
        val lonD = lonAbs.toInt()
        val lonM = (lonAbs - lonD) * 60.0
        val pos = "%02d%05.2f%s/%03d%05.2f%s".format(latD, latM, latDir, lonD, lonM, lonDir)
        return "${callsign.uppercase()}>APRS,WIDE1-1:!${pos}>${comment.trim()}"
    }

    /** Computes SSTV VIS header byte with even parity for Robot36 (0x08), Martin1 (0x2C), Scottie1 (0x3C). */
    fun sstvVisHeader(mode: String): Byte {
        val base = when (mode.lowercase()) {
            "martin1", "martin m1" -> 44
            "scottie1", "scottie s1" -> 60
            else -> 8 // Robot36
        }
        val parity = Integer.bitCount(base) and 1
        return (base or (parity shl 7)).toByte()
    }

    /** Formats a minimal Flipper `.sub` RAW preview from microsecond durations. */
    fun formatFlipperSub(freqHz: Long, rawPulses: IntArray): String = buildString {
        appendLine("Filetype: Flipper SubGhz RAW File")
        appendLine("Version: 1")
        appendLine("Frequency: $freqHz")
        appendLine("Preset: FuriHalSubGhzPresetOok650Async")
        appendLine("Protocol: RAW")
        append("RAW_Data: ")
        appendLine(rawPulses.joinToString(" "))
    }

    /** Encodes a simple MDC-1200-style 4-byte ID burst preview with checksum. */
    fun encodeMdcFrame(unitId: Int, opCode: Int = 0x01): ByteArray {
        val hi = (unitId ushr 8) and 0xFF
        val lo = unitId and 0xFF
        val sum = (opCode xor hi xor lo) and 0xFF
        return byteArrayOf(0xAA.toByte(), opCode.toByte(), hi.toByte(), lo.toByte(), sum.toByte())
    }
}

/** Parameterized authorized TX baseband controller. */
class AuthorizedTxController(
    toolId: String,
    displayName: String,
    defaultFreqHz: Long,
    val requireCallsign: Boolean = true,
    val modeLabel: String,
) : BaseBatchDController(toolId, displayName, ToolCategory.Tx, defaultFreqHz) {
    private val _armed = MutableStateFlow(false)
    val armed: StateFlow<Boolean> = _armed.asStateFlow()

    private val _previewBytes = MutableStateFlow(0)
    val previewBytes: StateFlow<Int> = _previewBytes.asStateFlow()

    fun tryArm(freqHz: Long, callsign: String): Pair<Boolean, String> {
        val (ok, msg) = TxBandGuard.checkAuthorized(freqHz, callsign, requireCallsign)
        _armed.value = ok
        _running.value = ok
        setSummary(msg)
        return ok to msg
    }

    fun generatePreview(textInput: String, freqHz: Long, callsign: String): ByteArray {
        val (ok, msg) = TxBandGuard.checkAuthorized(freqHz, callsign, requireCallsign)
        if (!ok) {
            _armed.value = false
            setSummary(msg)
            return ByteArray(0)
        }
        val buf = when (toolId) {
            "aprs_tx" -> TxBaseband.formatAprsPacket(callsign, 12.9716, 77.5946, textInput.ifBlank { "HalfClubRF test" }).toByteArray(Charsets.US_ASCII)
            "sstvtx" -> byteArrayOf(TxBaseband.sstvVisHeader(textInput.ifBlank { "robot36" })) + TxBaseband.sineToneCs8(1900.0, 48_000.0, 128)
            "morse_tx", "morseradiotx" -> TxBaseband.encodeMorse(textInput.ifBlank { "CQ DE $callsign" }).toByteArray(Charsets.US_ASCII)
            "rtty_tx" -> TxBaseband.encodeBaudot(textInput.ifBlank { "CQ DE $callsign K" })
            "siggen" -> TxBaseband.sineToneCs8(textInput.toDoubleOrNull() ?: 1000.0, 48_000.0, 256)
            "mdc_tx" -> TxBaseband.encodeMdcFrame(textInput.toIntOrNull(16) ?: 0x1234)
            "two_tone_pager" -> TxBaseband.sineToneCs8(584.8, 8000.0, 128) + TxBaseband.sineToneCs8(1122.5, 8000.0, 128)
            "waterfall_designer" -> textInput.ifBlank { callsign }.uppercase().toByteArray(Charsets.US_ASCII)
            "flippertx" -> TxBaseband.formatFlipperSub(freqHz, intArrayOf(500, -500, 1000, -500)).toByteArray(Charsets.UTF_8)
            "ui_encoders" -> textInput.ifBlank { "10101010" }.filter { it == '0' || it == '1' }.toByteArray(Charsets.US_ASCII)
            else -> TxBaseband.sineToneCs8(700.0, 48_000.0, 160) // mictx, soundboard
        }
        _previewBytes.value = buf.size
        setSummary("Generated ${buf.size} B baseband ($modeLabel) — dry-run")
        return buf
    }

    override fun stop() {
        _armed.value = false
        super.stop()
        setSummary("Disarmed")
    }
}

/** Instantiates all 13 Batch D authorized TX controllers in deterministic order. */
fun allBatchDTxControllers(): List<AuthorizedTxController> = listOf(
    AuthorizedTxController("ui_mictx", "Mic TX (PTT)", 145_500_000L, true, "NFM/AM/SSB"),
    AuthorizedTxController("aprs_tx", "APRS TX", 144_800_000L, true, "AX.25 AFSK1200"),
    AuthorizedTxController("sstvtx", "SSTV TX", 14_230_000L, true, "Robot36/Martin/Scottie"),
    AuthorizedTxController("siggen", "Signal Generator", 433_920_000L, false, "CW/Tone/Sweep"),
    AuthorizedTxController("morse_tx", "Morse Keyer TX", 7_030_000L, true, "CW OOK"),
    AuthorizedTxController("morseradiotx", "Morse Radio TX", 14_055_000L, true, "CW Text"),
    AuthorizedTxController("rtty_tx", "RTTY TX", 14_085_000L, true, "FSK 45.45Bd"),
    AuthorizedTxController("waterfall_designer", "Waterfall Designer", 433_920_000L, true, "Spectral Text"),
    AuthorizedTxController("soundboard", "Soundboard TX", 433_920_000L, true, "Audio PTT"),
    AuthorizedTxController("mdc_tx", "MDC-1200 TX", 433_920_000L, true, "MSK 1200Bd"),
    AuthorizedTxController("two_tone_pager", "Two-Tone Encoder", 433_920_000L, true, "Lab A/B Tone"),
    AuthorizedTxController("ui_encoders", "OOK Encoders", 433_920_000L, false, "ISM/Lab OOK"),
    AuthorizedTxController("flippertx", "Flipper .sub TX", 433_920_000L, false, "ISM/Lab .sub"),
)
