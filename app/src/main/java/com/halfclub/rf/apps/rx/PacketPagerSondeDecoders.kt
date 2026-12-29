package com.halfclub.rf.apps.rx

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** KISS TNC framing (FEND=0xC0, FESC=0xDB, TFEND=0xDC, TFESC=0xDD). */
object KissCodec {
    const val FEND: Byte = 0xC0.toByte()
    const val FESC: Byte = 0xDB.toByte()
    const val TFEND: Byte = 0xDC.toByte()
    const val TFESC: Byte = 0xDD.toByte()

    fun encode(payload: ByteArray, portAndCmd: Byte = 0x00): ByteArray {
        val out = ArrayList<Byte>(payload.size + 4)
        out.add(FEND)
        out.add(portAndCmd)
        for (b in payload) {
            when (b) {
                FEND -> { out.add(FESC); out.add(TFEND) }
                FESC -> { out.add(FESC); out.add(TFESC) }
                else -> out.add(b)
            }
        }
        out.add(FEND)
        return out.toByteArray()
    }

    fun decode(frame: ByteArray): ByteArray? {
        val start = frame.indexOfFirst { it == FEND }
        val end = frame.indexOfLast { it == FEND }
        if (start < 0 || end <= start + 1) return null
        val out = ArrayList<Byte>(end - start)
        var i = start + 2 // skip FEND and command byte
        while (i < end) {
            val b = frame[i]
            if (b == FESC && i + 1 < end) {
                when (frame[i + 1]) {
                    TFEND -> out.add(FEND)
                    TFESC -> out.add(FESC)
                    else -> return null
                }
                i += 2
            } else {
                out.add(b)
                i++
            }
        }
        return out.toByteArray()
    }
}

/** POCSAG codeword decoder (address & 7-bit ASCII alphanumeric payloads). */
object PocsagParser {
    data class CodewordResult(val isAddress: Boolean, val address: Int = 0, val function: Int = 0, val text: String = "", val bchOk: Boolean)

    fun decodeWord(word: Int): CodewordResult {
        val ok = RxDspBits.pocsagBchValid(word)
        val isMsg = (word ushr 31) and 1 == 1
        return if (!isMsg) {
            val addr = (word ushr 13) and 0x3FFFF
            val fn = (word ushr 11) and 0x3
            CodewordResult(true, addr, fn, bchOk = ok)
        } else {
            val data20 = (word ushr 11) and 0xFFFFF
            val hex = "%05X".format(data20)
            CodewordResult(false, text = hex, bchOk = ok)
        }
    }
}

class AprsRxDecoder : RxDecoder {
    override val id = "aprs_rx"
    override val name = "APRS RX"
    override val defaultFreqHz = 144_390_000L
    override val defaultSampleRateHz = 2_000_000
    override val modulation = "AFSK 1200 AX.25"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        val text = String(bytes, Charsets.US_ASCII).trim().filter { it.code in 32..126 }
        if (text.length < 6 || !text.contains('>')) return emptyList()
        return listOf(RxPacket(System.currentTimeMillis(), "APRS", text, "AX.25 UI frame", freqHz))
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "APRS", "VU2RF-9>APRS,WIDE1-1:!1904.50N/07252.66E>HalfClubRF", "144.390 MHz AFSK 1200", freqHz, -64f,
    )
}

class AfskRxDecoder : RxDecoder {
    override val id = "afsk_rx"
    override val name = "AFSK RX"
    override val defaultFreqHz = 144_800_000L
    override val defaultSampleRateHz = 2_000_000
    override val modulation = "Bell 202 (1200/2200 Hz)"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        if (bytes.size < 4) return emptyList()
        return listOf(RxPacket(System.currentTimeMillis(), "AFSK", "Data ${bytes.size}B: ${RxDspBits.toHex(bytes)}", "Bell 202 1200 baud", freqHz))
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "AFSK", "HDLC Flag 0x7E · 38 bytes decoded", "Mark 1200 Hz / Space 2200 Hz", freqHz, -61f,
    )
}

class KissTncDecoder : RxDecoder {
    override val id = "kiss_tnc"
    override val name = "KISS TNC Bridge"
    override val defaultFreqHz = 144_390_000L
    override val defaultSampleRateHz = 2_000_000
    override val modulation = "KISS / AX.25"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        val decoded = KissCodec.decode(bytes) ?: return emptyList()
        return listOf(RxPacket(System.currentTimeMillis(), "KISS", "Frame ${decoded.size}B", RxDspBits.toHex(decoded), freqHz))
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "KISS", "C0 00 [AX.25 UI 42B] C0", "TCP bridge queued for APRS client", freqHz, -59f,
    )
}

class PocsagRxDecoder : RxDecoder {
    override val id = "pocsag_app"
    override val name = "POCSAG RX"
    override val defaultFreqHz = 466_075_000L
    override val defaultSampleRateHz = 2_000_000
    override val modulation = "2-FSK 512/1200/2400"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        if (bytes.size < 4) return emptyList()
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        val out = mutableListOf<RxPacket>()
        var off = 0
        while (off + 4 <= bytes.size) {
            val w = bb.getInt(off)
            val cw = PocsagParser.decodeWord(w)
            val summary = if (cw.isAddress) "ADDR=${cw.address} FN=${cw.function}" else "MSG=${cw.text}"
            out += RxPacket(System.currentTimeMillis(), "POCSAG", summary, "BCH=${if (cw.bchOk) "OK" else "ERR"}", freqHz, crcOk = cw.bchOk)
            off += 4
        }
        return out
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "POCSAG", "ADDR=123456 FN=3 · 1200 bps", "TEST ALERT OK (BCH31,21 OK)", freqHz, -57f,
    )
}

class FlexRxDecoder : RxDecoder {
    override val id = "flex_rx"
    override val name = "FLEX RX"
    override val defaultFreqHz = 929_612_500L
    override val defaultSampleRateHz = 2_000_000
    override val modulation = "2/4-FSK 1600–6400"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        if (bytes.size < 8) return emptyList()
        return listOf(RxPacket(System.currentTimeMillis(), "FLEX", "BIW frame ${bytes.size}B", RxDspBits.toHex(bytes), freqHz))
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "FLEX", "Cycle=04 Frame=12 · 3200 bps 4-FSK", "Phase A alphanumeric page", freqHz, -63f,
    )
}

class TwoToneRxDecoder : RxDecoder {
    override val id = "two_tone_rx"
    override val name = "Two-Tone RX (QC-II)"
    override val defaultFreqHz = 154_280_000L
    override val defaultSampleRateHz = 2_000_000
    override val modulation = "NFM Audio Tones"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        if (bytes.size < 64) return emptyList()
        val samples = FloatArray(bytes.size) { bytes[it].toFloat() / 128f }
        val pA = RxDspBits.goertzelPower(samples, 8000.0, 600.9)
        val pB = RxDspBits.goertzelPower(samples, 8000.0, 1006.9)
        return listOf(RxPacket(System.currentTimeMillis(), "QC-II", "A=${"%.1f".format(pA)} B=${"%.1f".format(pB)}", "Tone energy detector", freqHz))
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "QC-II", "Tone A: 600.9 Hz · Tone B: 1006.9 Hz", "Alert duration 1.0s / 3.0s", freqHz, -56f,
    )
}

class SondeRxDecoder : RxDecoder {
    override val id = "ui_sonde"
    override val name = "Radiosonde RX"
    override val defaultFreqHz = 403_000_000L
    override val defaultSampleRateHz = 2_000_000
    override val modulation = "GFSK 4800 / M10 / DFM"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        if (bytes.size < 16) return emptyList()
        val serial = String(bytes.copyOfRange(0, minOf(8, bytes.size)), Charsets.US_ASCII).filter { it.isLetterOrDigit() }
        return listOf(RxPacket(System.currentTimeMillis(), "SONDE", "RS41 ${serial.ifBlank { "FRAME" }} (${bytes.size}B)", RxDspBits.toHex(bytes), freqHz))
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "SONDE", "RS41 T1234567 · Alt 18420m · -54°C", "Lat 19.1241 Lon 72.9052 Climb +5.1m/s", freqHz, -71f,
    )
}

class HorusRxDecoder : RxDecoder {
    override val id = "horus_rx"
    override val name = "Horus RX"
    override val defaultFreqHz = 434_200_000L
    override val defaultSampleRateHz = 2_000_000
    override val modulation = "4-FSK 100 bps"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        if (bytes.size < 22) return emptyList()
        val calc = RxDspBits.crc16Ccitt(bytes.copyOfRange(0, bytes.size - 2))
        val wire = ((bytes[bytes.size - 2].toInt() and 0xFF) shl 8) or (bytes[bytes.size - 1].toInt() and 0xFF)
        return listOf(RxPacket(System.currentTimeMillis(), "HORUS", "Binary v2 (${bytes.size}B)", "CRC=${if (calc == wire) "OK" else "ERR"}", freqHz, crcOk = calc == wire))
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "HORUS", "ID=42 · Alt 22100m · Sats=12 · Batt=3.9V", "CRC16-CCITT OK", freqHz, -74f,
    )
}
