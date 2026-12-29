package com.halfclub.rf.apps.rx

/** Mode S / ADS-B 112-bit frame parser (DF17/DF18 + Comm-B BDS identification). */
object AdsbParser {
    private const val ICAO_CHARS = "#ABCDEFGHIJKLMNOPQRSTUVWXYZ##### ###############0123456789######"

    data class AdsbFrame(
        val df: Int,
        val icaoHex: String,
        val typeCode: Int,
        val crcOk: Boolean,
        val callsign: String? = null,
        val altitudeFt: Int? = null,
    )

    fun parse(msg: ByteArray): AdsbFrame? {
        if (msg.size != 14) return null
        val df = (msg[0].toInt() and 0xFF) ushr 3
        val icao = "%02X%02X%02X".format(msg[1], msg[2], msg[3])
        val crcOk = RxDspBits.adsbCrc24(msg) == 0
        val tc = (msg[4].toInt() and 0xFF) ushr 3

        val callsign = if (tc in 1..4) decodeCallsign(msg) else null
        val alt = if (tc in 9..18) decodeAltitudeFt(msg) else null
        return AdsbFrame(df, icao, tc, crcOk, callsign, alt)
    }

    private fun decodeCallsign(msg: ByteArray): String {
        val me = ((msg[5].toLong() and 0xFF) shl 40) or
            ((msg[6].toLong() and 0xFF) shl 32) or
            ((msg[7].toLong() and 0xFF) shl 24) or
            ((msg[8].toLong() and 0xFF) shl 16) or
            ((msg[9].toLong() and 0xFF) shl 8) or
            (msg[10].toLong() and 0xFF)
        return buildString {
            for (shift in 42 downTo 0 step 6) {
                val idx = ((me ushr shift) and 0x3F).toInt()
                val c = ICAO_CHARS[idx]
                if (c != '#' && c != ' ') append(c)
            }
        }
    }

    private fun decodeAltitudeFt(msg: ByteArray): Int? {
        val raw = ((msg[5].toInt() and 0xFF) shl 4) or ((msg[6].toInt() and 0xF0) ushr 4)
        val qBit = (raw ushr 4) and 1
        if (qBit == 0) return null
        val n = ((raw ushr 5) shl 4) or (raw and 0xF)
        return n * 25 - 1000
    }
}

/** AIS 168-bit message header parser (types 1/2/3/5/18). */
object AisParser {
    data class AisMsg(val type: Int, val mmsi: Long, val lat: Double? = null, val lon: Double? = null)

    fun parsePayloadBytes(bytes: ByteArray): AisMsg? {
        if (bytes.size < 16) return null
        fun bits(start: Int, len: Int): Long {
            var v = 0L
            for (i in 0 until len) {
                val pos = start + i
                val bi = pos / 8
                val shift = 7 - (pos % 8)
                v = (v shl 1) or (((bytes[bi].toInt() and 0xFF) ushr shift) and 1).toLong()
            }
            return v
        }
        val type = bits(0, 6).toInt()
        val mmsi = bits(8, 30)
        if (type in listOf(1, 2, 3)) {
            var rawLon = bits(61, 28)
            if (rawLon >= (1L shl 27)) rawLon -= (1L shl 28)
            var rawLat = bits(89, 27)
            if (rawLat >= (1L shl 26)) rawLat -= (1L shl 27)
            return AisMsg(type, mmsi, rawLat / 600_000.0, rawLon / 600_000.0)
        }
        return AisMsg(type, mmsi)
    }
}

/** ACARS ASCII frame parser (odd-parity stripped). */
object AcarsParser {
    data class AcarsMsg(val mode: String, val reg: String, val label: String, val text: String)

    fun parse(bytes: ByteArray): AcarsMsg? {
        if (bytes.size < 16) return null
        val clean = bytes.map { (it.toInt() and 0x7F).toChar() }.joinToString("")
        val mode = clean.substring(0, 1)
        val reg = clean.substring(1, 8).trim()
        val label = clean.substring(9, 11).trim()
        val body = clean.substring(12).trim().filter { it.code in 32..126 }
        return AcarsMsg(mode, reg, label, body)
    }
}

class AdsbRxDecoder : RxDecoder {
    override val id = "adsbrx"
    override val name = "ADS-B RX"
    override val defaultFreqHz = 1_090_000_000L
    override val defaultSampleRateHz = 2_000_000
    override val modulation = "PPM 1 Mbps"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        val f = AdsbParser.parse(bytes) ?: return emptyList()
        val info = buildString {
            append("DF${f.df} ICAO=${f.icaoHex} TC=${f.typeCode}")
            f.callsign?.let { append(" CS=$it") }
            f.altitudeFt?.let { append(" ALT=${it}ft") }
        }
        return listOf(RxPacket(System.currentTimeMillis(), "ADS-B", info, RxDspBits.toHex(bytes), freqHz, crcOk = f.crcOk))
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "ADS-B", "DF17 ICAO=800B21 CS=AIC101 ALT=36000ft", "GS=482kt HDG=284° CRC24 OK", freqHz, -51f,
    )
}

class EhsRxDecoder : RxDecoder {
    override val id = "ehs_rx"
    override val name = "EHS / Mode S Comm-B"
    override val defaultFreqHz = 1_090_000_000L
    override val defaultSampleRateHz = 2_000_000
    override val modulation = "DF20 / DF21"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        if (bytes.size != 14) return emptyList()
        val df = (bytes[0].toInt() and 0xFF) ushr 3
        val icao = "%02X%02X%02X".format(bytes[1], bytes[2], bytes[3])
        val bds = if ((bytes[4].toInt() and 0x80) != 0) "BDS 4,0/5,0" else "BDS 6,0"
        return listOf(RxPacket(System.currentTimeMillis(), "EHS", "DF$df $icao $bds", RxDspBits.toHex(bytes), freqHz))
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "EHS", "DF20 800B21 BDS 5,0 Roll=-1.2° GS=478kt", "IAS=274kt Mach=0.79 HDG=285°", freqHz, -54f,
    )
}

class AisRxDecoder : RxDecoder {
    override val id = "ais_rx"
    override val name = "AIS RX"
    override val defaultFreqHz = 162_000_000L
    override val defaultSampleRateHz = 2_000_000
    override val modulation = "GMSK 9600 bps"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        val m = AisParser.parsePayloadBytes(bytes) ?: return emptyList()
        val pos = if (m.lat != null && m.lon != null) " %.4f,%.4f".format(m.lat, m.lon) else ""
        return listOf(RxPacket(System.currentTimeMillis(), "AIS", "T${m.type} MMSI=${m.mmsi}$pos", RxDspBits.toHex(bytes), freqHz))
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "AIS", "T1 MMSI=419001234 18.9220,72.8347", "SOG=12.4kt COG=241° Ch=161.975", freqHz, -62f,
    )
}

class AcarsRxDecoder : RxDecoder {
    override val id = "acars_rx"
    override val name = "ACARS RX"
    override val defaultFreqHz = 131_550_000L
    override val defaultSampleRateHz = 2_000_000
    override val modulation = "AM-MSK 2400 bps"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        val m = AcarsParser.parse(bytes) ?: return emptyList()
        return listOf(RxPacket(System.currentTimeMillis(), "ACARS", "${m.reg} [${m.label}] ${m.text}".trim(), "Mode ${m.mode}", freqHz))
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "ACARS", "VT-ANB [H1] POSN1907N07251E,360,M049", "Flight AI101 · 131.550 MHz", freqHz, -65f,
    )
}

class Vdl2RxDecoder : RxDecoder {
    override val id = "vdl2_rx"
    override val name = "VDL Mode 2"
    override val defaultFreqHz = 136_975_000L
    override val defaultSampleRateHz = 2_000_000
    override val modulation = "D8PSK 31.5 kbps"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        if (bytes.size < 8) return emptyList()
        val src = "%02X%02X%02X".format(bytes[1], bytes[2], bytes[3])
        val dst = "%02X%02X%02X".format(bytes[4], bytes[5], bytes[6])
        return listOf(RxPacket(System.currentTimeMillis(), "VDL2", "AVLC $src -> $dst (${bytes.size}B)", RxDspBits.toHex(bytes), freqHz))
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "VDL2", "AVLC 800B21 -> 10948A (XID/ACARS)", "Ground station VABB · 136.975 MHz", freqHz, -60f,
    )
}
