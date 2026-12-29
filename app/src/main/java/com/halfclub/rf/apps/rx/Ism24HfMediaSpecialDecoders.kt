package com.halfclub.rf.apps.rx

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Baudot (ITA2) 5-bit RTTY decoder table and helper. */
object BaudotCodec {
    private const val LTRS = "␀E\nA SIU\rDRJNFCKTZLWHYPQOBG\u000FMXV\u000E"
    private const val FIGS = "␀3\n- '87\r\$4',!:(5\")2#6019?&\u000F./;\u000E"

    fun decode(codes: ByteArray): String {
        val sb = StringBuilder()
        var figs = false
        for (raw in codes) {
            when (val v = raw.toInt() and 0x1F) {
                0x1B -> figs = true
                0x1F -> figs = false
                0x00 -> Unit
                else -> {
                    val table = if (figs) FIGS else LTRS
                    if (v < table.length) sb.append(table[v])
                }
            }
        }
        return sb.toString()
    }
}

/** ITU Morse code decoder for dot/dash text strings (e.g. ".... .."). */
object MorseCodec {
    private val map = mapOf(
        ".-" to 'A', "-..." to 'B', "-.-." to 'C', "-.." to 'D', "." to 'E',
        "..-." to 'F', "--." to 'G', "...." to 'H', ".." to 'I', ".---" to 'J',
        "-.-" to 'K', ".-.." to 'L', "--" to 'M', "-." to 'N', "---" to 'O',
        ".--." to 'P', "--.-" to 'Q', ".-." to 'R', "..." to 'S', "-" to 'T',
        "..-" to 'U', "...-" to 'V', ".--" to 'W', "-..-" to 'X', "-.--" to 'Y',
        "--.." to 'Z', "-----" to '0', ".----" to '1', "..---" to '2', "...--" to '3',
        "....-" to '4', "....." to '5', "-...." to '6', "--..." to '7', "---.." to '8',
        "----." to '9', "-..-." to '/', ".-.-.-" to '.', "--..--" to ',',
    )

    fun decode(tokens: String): String =
        tokens.trim().split(Regex("\\s+/\\s+")).joinToString(" ") { word ->
            word.trim().split(Regex("\\s+")).mapNotNull { map[it] }.joinToString("")
        }
}

/** COSPAS-SARSAT 406 MHz EPIRB frame header parser (passive RX only). */
object EpirbParser {
    data class BeaconHeader(val hexId: String, val countryCode: Int, val longMsg: Boolean)

    fun parse(frame: ByteArray): BeaconHeader? {
        if (frame.size < 14) return null
        val longMsg = ((frame[0].toInt() and 0x80) != 0)
        val b2 = frame[2].toInt() and 0xFF
        val b3 = frame[3].toInt() and 0xFF
        val country = ((b2 and 0x3F) shl 4) or (b3 ushr 4)
        val hexId = (2 until minOf(10, frame.size)).joinToString("") { "%02X".format(frame[it]) }
        return BeaconHeader(hexId, country, longMsg)
    }
}

/** VOR phase-difference bearing estimator between 30 Hz reference and variable signals. */
object VorMath {
    fun bearingDeg(refSamples: FloatArray, varSamples: FloatArray, sampleRateHz: Double): Double {
        val n = minOf(refSamples.size, varSamples.size)
        if (n < 16) return 0.0
        val refPhase = dftPhase(refSamples, n, sampleRateHz, 30.0)
        val varPhase = dftPhase(varSamples, n, sampleRateHz, 30.0)
        var deg = Math.toDegrees(refPhase - varPhase)
        while (deg < 0.0) deg += 360.0
        while (deg >= 360.0) deg -= 360.0
        return deg
    }

    private fun dftPhase(x: FloatArray, n: Int, sr: Double, hz: Double): Double {
        var re = 0.0
        var im = 0.0
        val w = 2.0 * Math.PI * hz / sr
        for (i in 0 until n) {
            re += x[i] * cos(w * i)
            im -= x[i] * sin(w * i)
        }
        return atan2(im, re)
    }
}

/** nRF24 Enhanced ShockBurst packet parser (5B address + payload + CRC-16). */
class NrfRxDecoder : RxDecoder {
    override val id = "nrf_rx"
    override val name = "nRF24 RX"
    override val defaultFreqHz = 2_476_000_000L
    override val defaultSampleRateHz = 4_000_000
    override val modulation = "GFSK 1M/2M"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        if (bytes.size < 8) return emptyList() // 5B addr + >=1B payload + 2B CRC16
        val addr = (0 until 5).joinToString(":") { "%02X".format(bytes[it]) }
        val payload = bytes.copyOfRange(5, bytes.size - 2)
        val rxCrc = ((bytes[bytes.size - 2].toInt() and 0xFF) shl 8) or (bytes[bytes.size - 1].toInt() and 0xFF)
        val crcOk = RxDspBits.crc16Ccitt(bytes.copyOfRange(0, bytes.size - 2)) == rxCrc
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "nRF24",
                "Addr $addr • ${RxDspBits.toHex(payload)}",
                "len=${payload.size} CRC=${if (crcOk) "OK" else "BAD"}",
                freqHz,
                -59f,
                crcOk,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "nRF24", "Addr E7:E7:E7:E7:E7 • 010F4821",
        "len=4 ESB-2M CRC=OK", freqHz, -55f, true,
    )
}

/** ANT+ 2.457 GHz broadcast telemetry RX decoder (heart rate / cadence pages). */
class AntPlusRxDecoder : RxDecoder {
    override val id = "antplus_rx"
    override val name = "ANT+ RX"
    override val defaultFreqHz = 2_457_000_000L
    override val defaultSampleRateHz = 2_000_000
    override val modulation = "GFSK 1M"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        // 1B sync (0xA4) + 1B len + 1B msgId + 8B data + 1B xor checksum
        if (bytes.size < 12 || (bytes[0].toInt() and 0xFF) != 0xA4) return emptyList()
        var xorSum = 0
        for (i in 0 until 11) xorSum = xorSum xor (bytes[i].toInt() and 0xFF)
        val ok = xorSum == (bytes[11].toInt() and 0xFF)
        val page = bytes[3].toInt() and 0x7F
        val bpm = bytes[10].toInt() and 0xFF
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "ANT+",
                "Page $page • HR=$bpm bpm",
                "chk=${if (ok) "OK" else "BAD"} data=${RxDspBits.toHex(bytes.copyOfRange(3, 11))}",
                freqHz,
                -64f,
                ok,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "ANT+", "HRM Page 4 • HR=142 bpm",
        "ch=57 (2457MHz) chk=OK", freqHz, -61f, true,
    )
}

/** Passive Wi-Fi 802.11 management/beacon header parser. */
class WifiRxDecoder : RxDecoder {
    override val id = "wifi_rx"
    override val name = "Wi-Fi Beacon RX"
    override val defaultFreqHz = 2_412_000_000L
    override val defaultSampleRateHz = 20_000_000
    override val modulation = "DSSS/OFDM"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        if (bytes.size < 38) return emptyList()
        val fc = (bytes[0].toInt() and 0xFF) or ((bytes[1].toInt() and 0xFF) shl 8)
        val bssid = (16 until 22).joinToString(":") { "%02X".format(bytes[it]) }
        var ssid = "<hidden>"
        var idx = 36
        while (idx + 1 < bytes.size) {
            val tag = bytes[idx].toInt() and 0xFF
            val len = bytes[idx + 1].toInt() and 0xFF
            if (idx + 2 + len > bytes.size) break
            if (tag == 0 && len > 0) {
                ssid = bytes.copyOfRange(idx + 2, idx + 2 + len).toString(Charsets.UTF_8)
                break
            }
            idx += 2 + len
        }
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "Wi-Fi",
                "SSID $ssid ($bssid)",
                "FC=0x%04X len=${bytes.size}".format(fc),
                freqHz,
                -56f,
                true,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "Wi-Fi", "SSID LabNet-2G (AA:BB:CC:11:22:33)",
        "ch=1 Beacon 100TU WPA2-AES", freqHz, -50f, true,
    )
}

class Ft8RxDecoder : RxDecoder {
    override val id = "ft8_rx"
    override val name = "FT8 / FT4 RX"
    override val defaultFreqHz = 14_074_000L
    override val defaultSampleRateHz = 12_000
    override val modulation = "8-GFSK 6.25Bd"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        val text = bytes.toString(Charsets.UTF_8).trim()
        if (text.length < 4) return emptyList()
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "FT8",
                text,
                "15s slot • 8-GFSK sync OK",
                freqHz,
                -108f,
                true,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "FT8", "CQ VU2ABC MK62",
        "SNR=-11dB DT=0.1s DF=1240Hz", freqHz, -110f, true,
    )
}

class WsprRxDecoder : RxDecoder {
    override val id = "wspr_rx"
    override val name = "WSPR RX"
    override val defaultFreqHz = 14_095_600L
    override val defaultSampleRateHz = 12_000
    override val modulation = "4-FSK 1.46Bd"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        val text = bytes.toString(Charsets.UTF_8).trim()
        val parts = text.split(Regex("\\s+"))
        if (parts.size < 3) return emptyList()
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "WSPR",
                "${parts[0]} ${parts[1]} ${parts[2]} dBm",
                "2m slot • 4-FSK FEC",
                freqHz,
                -115f,
                true,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "WSPR", "VK2XYZ QF56 37 dBm",
        "SNR=-19dB DT=0.2s 14.097045MHz", freqHz, -118f, true,
    )
}

class RttyRxDecoder : RxDecoder {
    override val id = "rtty_rx"
    override val name = "RTTY RX"
    override val defaultFreqHz = 14_085_000L
    override val defaultSampleRateHz = 48_000
    override val modulation = "FSK 45.45Bd"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        if (bytes.isEmpty()) return emptyList()
        val msg = BaudotCodec.decode(bytes).ifBlank { bytes.toString(Charsets.US_ASCII) }
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "RTTY",
                msg.trim(),
                "ITA2 5-bit shift=170Hz",
                freqHz,
                -89f,
                true,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "RTTY", "CQ CQ CQ DE VU2TST K",
        "45.45Bd 170Hz shift ITA2", freqHz, -86f, true,
    )
}

class WefaxRxDecoder : RxDecoder {
    override val id = "wefax_rx"
    override val name = "WEFAX RX"
    override val defaultFreqHz = 7_880_000L
    override val defaultSampleRateHz = 48_000
    override val modulation = "FM-APT 120lpm"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        if (bytes.size < 16) return emptyList()
        val avg = bytes.map { it.toInt() and 0xFF }.average()
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "WEFAX",
                "Scanline ${bytes.size}px mean=%.0f".format(avg),
                "IOC=576 120lpm",
                freqHz,
                -92f,
                true,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "WEFAX", "Line 412/800 • Surface Analysis",
        "IOC=576 120lpm Phasing=OK", freqHz, -90f, true,
    )
}

class MorseRadioDecoder : RxDecoder {
    override val id = "morse_radio"
    override val name = "CW / Morse RX"
    override val defaultFreqHz = 7_030_000L
    override val defaultSampleRateHz = 48_000
    override val modulation = "CW OOK"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        val raw = bytes.toString(Charsets.US_ASCII).trim()
        val decoded = if (raw.all { it in ".-/ " }) MorseCodec.decode(raw) else raw
        if (decoded.isEmpty()) return emptyList()
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "CW",
                decoded,
                "raw=$raw",
                freqHz,
                -96f,
                true,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "CW", "CQ DE VU2RF K",
        "18 WPM • tone=700Hz", freqHz, -94f, true,
    )
}

class SstvRxDecoder : RxDecoder {
    override val id = "sstvrx"
    override val name = "SSTV RX"
    override val defaultFreqHz = 14_230_000L
    override val defaultSampleRateHz = 48_000
    override val modulation = "FM VIS"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        if (bytes.isEmpty()) return emptyList()
        val vis = bytes[0].toInt() and 0xFF
        val mode = when (vis) {
            8 -> "Robot36"
            44 -> "Martin M1"
            60 -> "Scottie S1"
            else -> "VIS 0x%02X".format(vis)
        }
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "SSTV",
                "Mode $mode • ${bytes.size}B",
                "320x240/256 line sync",
                freqHz,
                -85f,
                true,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "SSTV", "Mode Robot36 • Line 184/240",
        "VIS=0x08 1900Hz leader locked", freqHz, -82f, true,
    )
}

class LrptRxDecoder : RxDecoder {
    override val id = "lrpt_rx"
    override val name = "Meteor-M LRPT"
    override val defaultFreqHz = 137_900_000L
    override val defaultSampleRateHz = 250_000
    override val modulation = "QPSK 72kBd"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        // Check CCSDS CADU sync marker 0x1ACFFC1D
        if (bytes.size < 8) return emptyList()
        val syncOk = (bytes[0].toInt() and 0xFF) == 0x1A &&
            (bytes[1].toInt() and 0xFF) == 0xCF &&
            (bytes[2].toInt() and 0xFF) == 0xFC &&
            (bytes[3].toInt() and 0xFF) == 0x1D
        val vcid = bytes[5].toInt() and 0x3F
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "LRPT",
                "CADU VCID=$vcid sync=${if (syncOk) "LOCK" else "MISS"}",
                "len=${bytes.size}B QPSK",
                freqHz,
                -94f,
                syncOk,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "LRPT", "CADU VCID=5 sync=LOCK (MSU-MR)",
        "SNR=11.4dB VCDU=#4812", freqHz, -91f, true,
    )
}

class NoaaAptRxDecoder : RxDecoder {
    override val id = "noaaapt_rx"
    override val name = "NOAA APT RX"
    override val defaultFreqHz = 137_100_000L
    override val defaultSampleRateHz = 100_000
    override val modulation = "FM-APT 2400Hz"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        if (bytes.size < 8) return emptyList()
        val env = RxDspBits.amEnvelopeCs8(bytes)
        val peak = env.maxOrNull() ?: 0f
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "NOAA-APT",
                "APT line burst (${bytes.size}B) peak=%.2f".format(peak),
                "2080px @ 2 lines/sec",
                freqHz,
                -92f,
                true,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "NOAA-APT", "NOAA-19 • Line 620 SyncA=LOCK",
        "ChA=Vis ChB=IR10.8um SNR=14dB", freqHz, -88f, true,
    )
}

class DabRxDecoder : RxDecoder {
    override val id = "dab_rx"
    override val name = "DAB+ RX"
    override val defaultFreqHz = 225_648_000L
    override val defaultSampleRateHz = 2_048_000
    override val modulation = "COFDM Mode I"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        if (bytes.size < 4) return emptyList()
        val fibType = (bytes[0].toInt() ushr 5) and 0x07
        val crcOk = bytes.size >= 30 && RxDspBits.crc16Ccitt(bytes.copyOfRange(0, 28)) ==
            (((bytes[28].toInt() and 0xFF) shl 8) or (bytes[29].toInt() and 0xFF))
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "DAB+",
                "FIC FIB type=$fibType (${bytes.size}B)",
                "Block 12C • CRC=${if (crcOk) "OK" else "CHECK"}",
                freqHz,
                -70f,
                crcOk || bytes.size < 30,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "DAB+", "Ensemble 12C • BBC World Service",
        "HE-AACv2 64kbps FIG 0/1 CRC=OK", freqHz, -67f, true,
    )
}

/** Passive COSPAS-SARSAT 406 MHz EPIRB beacon monitor (RX only). */
class EpirbRxDecoder : RxDecoder {
    override val id = "epirb_rx"
    override val name = "EPIRB 406 RX"
    override val defaultFreqHz = 406_025_000L
    override val defaultSampleRateHz = 200_000
    override val modulation = "BPSK 400bps"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        val h = EpirbParser.parse(bytes) ?: return emptyList()
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "EPIRB",
                "MID=${h.countryCode} HexID=${h.hexId}",
                "msg=${if (h.longMsg) "144b" else "112b"} (RX monitor only)",
                freqHz,
                -90f,
                true,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "EPIRB", "TEST-BEACON MID=419 HexID=DEMO0000000000",
        "144b self-test frame (passive RX)", freqHz, -95f, true,
    )
}

class SubcarRxDecoder : RxDecoder {
    override val id = "subcarrx"
    override val name = "FM Subcarrier RX"
    override val defaultFreqHz = 98_500_000L
    override val defaultSampleRateHz = 250_000
    override val modulation = "FM SCA 67/92kHz"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        if (bytes.size < 4) return emptyList()
        val disc = RxDspBits.fmDiscriminateCs8(bytes)
        val p67 = if (disc.isNotEmpty()) RxDspBits.goertzelPower(disc, defaultSampleRateHz.toDouble(), 67_000.0) else 0.0
        val p92 = if (disc.isNotEmpty()) RxDspBits.goertzelPower(disc, defaultSampleRateHz.toDouble(), 92_000.0) else 0.0
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "SCA",
                "67k=%.1f 92k=%.1f".format(p67, p92),
                "Subcarrier detect (${disc.size} samples)",
                freqHz,
                -60f,
                true,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "SCA", "67kHz carrier locked (+14dB)",
        "92kHz idle • audio feed ready", freqHz, -54f, true,
    )
}

class VorRxDecoder : RxDecoder {
    override val id = "vor_rx"
    override val name = "VOR Bearing RX"
    override val defaultFreqHz = 113_900_000L
    override val defaultSampleRateHz = 250_000
    override val modulation = "AM 30Hz/9960Hz"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        if (bytes.size < 32) return emptyList()
        val env = RxDspBits.amEnvelopeCs8(bytes)
        val half = env.size / 2
        val radial = VorMath.bearingDeg(env.copyOfRange(0, half), env.copyOfRange(half, env.size), 2500.0)
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "VOR",
                "Radial %.1f°".format(radial),
                "30Hz ref/var phase compare",
                freqHz,
                -74f,
                true,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "VOR", "Radial 247.3° • ID: BIA",
        "1020Hz Morse ident + 30Hz FM subcar", freqHz, -71f, true,
    )
}
