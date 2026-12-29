package com.halfclub.rf.apps.rx

import kotlin.math.abs

/** Shared BLE advertising / OpenDroneID / Sub-GHz / utility meter parsers. */
object BleAdvParser {
    data class AdvPdu(
        val pduType: Int,
        val mac: String,
        val payload: ByteArray,
        val crcOk: Boolean,
        val localName: String?,
        val mfgCompanyId: Int?,
    )

    fun parse(raw: ByteArray, channel: Int? = null): AdvPdu? {
        val data = if (channel != null) RxDspBits.bleDewhiten(raw, channel) else raw
        if (data.size < 11) return null // 2B header + 6B AdvA + 3B CRC
        val header = data[0].toInt() and 0xFF
        val pduType = header and 0x0F
        val length = data[1].toInt() and 0xFF
        if (length < 6 || data.size < 2 + length + 3) return null
        val body = data.copyOfRange(0, 2 + length)
        val rxCrc = (data[2 + length].toInt() and 0xFF) or
            ((data[3 + length].toInt() and 0xFF) shl 8) or
            ((data[4 + length].toInt() and 0xFF) shl 16)
        val crcOk = RxDspBits.bleCrc24(body) == rxCrc
        val mac = (7 downTo 2).joinToString(":") { "%02X".format(data[it]) }
        val payload = data.copyOfRange(8, 2 + length)

        var idx = 0
        var name: String? = null
        var mfgId: Int? = null
        while (idx + 1 < payload.size) {
            val adLen = payload[idx].toInt() and 0xFF
            if (adLen == 0 || idx + 1 + adLen > payload.size) break
            val adType = payload[idx + 1].toInt() and 0xFF
            val adVal = payload.copyOfRange(idx + 2, idx + 1 + adLen)
            when (adType) {
                0x08, 0x09 -> name = adVal.toString(Charsets.UTF_8).filter { it.code in 32..126 }
                0xFF -> if (adVal.size >= 2) {
                    mfgId = (adVal[0].toInt() and 0xFF) or ((adVal[1].toInt() and 0xFF) shl 8)
                }
            }
            idx += 1 + adLen
        }
        return AdvPdu(pduType, mac, payload, crcOk, name, mfgId)
    }

    fun buildFrame(pduType: Int, macBytes: ByteArray, adPayload: ByteArray): ByteArray {
        val length = 6 + adPayload.size
        val body = ByteArray(2 + length)
        body[0] = (pduType and 0x0F).toByte()
        body[1] = (length and 0xFF).toByte()
        for (i in 0 until 6) body[2 + i] = macBytes[5 - i]
        System.arraycopy(adPayload, 0, body, 8, adPayload.size)
        val crc = RxDspBits.bleCrc24(body)
        return body + byteArrayOf(
            (crc and 0xFF).toByte(),
            ((crc ushr 8) and 0xFF).toByte(),
            ((crc ushr 16) and 0xFF).toByte(),
        )
    }
}

object OdidParser {
    data class BasicId(val idType: Int, val uaType: Int, val uasId: String)
    data class LocationVec(val status: Int, val latDeg: Double, val lonDeg: Double, val altMeters: Float)

    fun parseBasicId(msg: ByteArray): BasicId? {
        if (msg.size < 25) return null
        val typeNib = (msg[0].toInt() ushr 4) and 0x0F
        if (typeNib != 0x0) return null
        val idType = (msg[1].toInt() ushr 4) and 0x0F
        val uaType = msg[1].toInt() and 0x0F
        val uasId = msg.copyOfRange(2, 22).takeWhile { it != 0.toByte() }.toByteArray().toString(Charsets.US_ASCII)
        return BasicId(idType, uaType, uasId)
    }

    fun parseLocation(msg: ByteArray): LocationVec? {
        if (msg.size < 25) return null
        val typeNib = (msg[0].toInt() ushr 4) and 0x0F
        if (typeNib != 0x1) return null
        val status = (msg[1].toInt() ushr 4) and 0x0F
        val latRaw = (msg[5].toInt() and 0xFF) or
            ((msg[6].toInt() and 0xFF) shl 8) or
            ((msg[7].toInt() and 0xFF) shl 16) or
            ((msg[8].toInt() and 0xFF) shl 24)
        val lonRaw = (msg[9].toInt() and 0xFF) or
            ((msg[10].toInt() and 0xFF) shl 8) or
            ((msg[11].toInt() and 0xFF) shl 16) or
            ((msg[12].toInt() and 0xFF) shl 24)
        val altRaw = (msg[13].toInt() and 0xFF) or ((msg[14].toInt() and 0xFF) shl 8)
        return LocationVec(status, latRaw * 1e-7, lonRaw * 1e-7, altRaw * 0.5f - 1000f)
    }
}

object SubGhzOokParser {
    data class OokBurst(val pulseCount: Int, val avgShortUs: Int, val bits: String, val hex: String)

    /** Decodes signed microsecond pulse array (+HIGH / -LOW) into PWM/OOK bits. */
    fun decodePulses(pulsesUs: IntArray): OokBurst? {
        if (pulsesUs.size < 6) return null
        val mags = pulsesUs.map { abs(it) }.sorted()
        val threshold = (mags[mags.size / 4] + mags[(mags.size * 3) / 4]) / 2
        val sb = StringBuilder()
        var i = 0
        while (i < pulsesUs.size) {
            if (pulsesUs[i] > 0) {
                sb.append(if (pulsesUs[i] > threshold) '1' else '0')
            }
            i++
        }
        val bits = sb.toString()
        val padded = bits.padEnd(((bits.length + 3) / 4) * 4, '0')
        val hex = buildString {
            for (k in padded.indices step 4) {
                append(padded.substring(k, k + 4).toInt(2).toString(16).uppercase())
            }
        }
        return OokBurst(pulsesUs.size, mags[mags.size / 4], bits, hex)
    }
}

object TpmsParser {
    data class TpmsFrame(val sensorId: String, val pressureKpa: Double, val tempC: Int, val crcOk: Boolean)

    /** Parses generic 8-byte TPMS frame: [4B ID][2B kPa*10][1B temp+50][1B CRC-8]. */
    fun parse(frame: ByteArray): TpmsFrame? {
        if (frame.size < 8) return null
        val id = (0 until 4).joinToString("") { "%02X".format(frame[it]) }
        val pRaw = ((frame[4].toInt() and 0xFF) shl 8) or (frame[5].toInt() and 0xFF)
        val tempC = (frame[6].toInt() and 0xFF) - 50
        val expectedCrc = RxDspBits.crc8(frame.copyOfRange(0, 7))
        val crcOk = expectedCrc == (frame[7].toInt() and 0xFF)
        return TpmsFrame(id, pRaw / 10.0, tempC, crcOk)
    }
}

object ErtParser {
    data class ErtReading(val meterId: Long, val commodityType: Int, val consumption: Long, val crcOk: Boolean)

    /** Parses Itron ERT SCM-style 96-bit (12-byte) framed record with CRC-16/CCITT check. */
    fun parse(frame: ByteArray): ErtReading? {
        if (frame.size < 12) return null
        val id = ((frame[0].toLong() and 0xFF) shl 24) or
            ((frame[1].toLong() and 0xFF) shl 16) or
            ((frame[2].toLong() and 0xFF) shl 8) or
            (frame[3].toLong() and 0xFF)
        val type = frame[4].toInt() and 0x0F
        val consumption = ((frame[5].toLong() and 0xFF) shl 24) or
            ((frame[6].toLong() and 0xFF) shl 16) or
            ((frame[7].toLong() and 0xFF) shl 8) or
            (frame[8].toLong() and 0xFF)
        val rxCrc = ((frame[10].toInt() and 0xFF) shl 8) or (frame[11].toInt() and 0xFF)
        val crcOk = RxDspBits.crc16Ccitt(frame.copyOfRange(0, 10)) == rxCrc
        return ErtReading(id, type, consumption, crcOk)
    }
}

object WmbusParser {
    data class WmbusFrame(val lField: Int, val cField: Int, val manufacturer: String, val deviceId: String, val crcOk: Boolean)

    /** Decodes Wireless M-Bus T1/C1 link-layer header with 3-letter manufacturer code. */
    fun parse(frame: ByteArray): WmbusFrame? {
        if (frame.size < 12) return null
        val lField = frame[0].toInt() and 0xFF
        val cField = frame[1].toInt() and 0xFF
        val mRaw = (frame[2].toInt() and 0xFF) or ((frame[3].toInt() and 0xFF) shl 8)
        val ch1 = (((mRaw ushr 10) and 0x1F) + 64).toChar()
        val ch2 = (((mRaw ushr 5) and 0x1F) + 64).toChar()
        val ch3 = ((mRaw and 0x1F) + 64).toChar()
        val id = (7 downTo 4).joinToString("") { "%02X".format(frame[it]) }
        val payloadEnd = (lField - 1).coerceIn(10, frame.size - 2)
        val rxCrc = ((frame[payloadEnd].toInt() and 0xFF) shl 8) or (frame[payloadEnd + 1].toInt() and 0xFF)
        val crcOk = RxDspBits.crc16Ccitt(frame.copyOfRange(0, payloadEnd)) == rxCrc
        return WmbusFrame(lField, cField, "$ch1$ch2$ch3", id, crcOk)
    }
}

class BtleRxDecoder : RxDecoder {
    override val id = "ui_btle_rx"
    override val name = "BTLE Packet RX"
    override val defaultFreqHz = 2_402_000_000L
    override val defaultSampleRateHz = 4_000_000
    override val modulation = "GFSK 1M"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        val adv = BleAdvParser.parse(bytes) ?: return emptyList()
        val label = adv.localName ?: adv.mfgCompanyId?.let { "Mfg 0x%04X".format(it) } ?: "ADV"
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "BTLE",
                "${adv.mac} • $label",
                "PDU=${adv.pduType} len=${adv.payload.size} CRC=${if (adv.crcOk) "OK" else "BAD"}",
                freqHz,
                -58f,
                adv.crcOk,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "BTLE", "A4:C1:38:10:42:9F • HalfClub-Beacon",
        "PDU=0 len=20 ch=37 CRC=OK", freqHz, -52f, true,
    )
}

class BleScannerRxDecoder : RxDecoder {
    override val id = "ble_rx_app"
    override val name = "BLE Scanner RX"
    override val defaultFreqHz = 2_426_000_000L
    override val defaultSampleRateHz = 4_000_000
    override val modulation = "GFSK 1M/2M"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        val adv = BleAdvParser.parse(bytes) ?: return emptyList()
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "BLE",
                "Device ${adv.mac}${adv.localName?.let { " ($it)" } ?: ""}",
                "Type=0x${adv.pduType.toString(16).uppercase()} raw=${RxDspBits.toHex(adv.payload)}",
                freqHz,
                -61f,
                adv.crcOk,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "BLE", "Device D2:4E:77:01:AA:12 (EnvSensor)",
        "Type=0x0 ch=38 raw=0201060A09456E7653656E736F72", freqHz, -60f, true,
    )
}

class OdidRxDecoder : RxDecoder {
    override val id = "odid_rx"
    override val name = "OpenDroneID RX"
    override val defaultFreqHz = 2_426_000_000L
    override val defaultSampleRateHz = 4_000_000
    override val modulation = "BLE/Wi-Fi"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        OdidParser.parseBasicId(bytes)?.let { id ->
            return listOf(
                RxPacket(
                    System.currentTimeMillis(),
                    "ODID",
                    "UAS ${id.uasId}",
                    "idType=${id.idType} uaType=${id.uaType}",
                    freqHz,
                    -64f,
                    true,
                ),
            )
        }
        OdidParser.parseLocation(bytes)?.let { loc ->
            return listOf(
                RxPacket(
                    System.currentTimeMillis(),
                    "ODID",
                    "LOC %.5f, %.5f alt=%.1fm".format(loc.latDeg, loc.lonDeg, loc.altMeters),
                    "status=${loc.status}",
                    freqHz,
                    -64f,
                    true,
                ),
            )
        }
        return emptyList()
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "ODID", "UAS 1581F5BJD22A00123",
        "LOC 12.97160, 77.59460 alt=118.5m airborne", freqHz, -63f, true,
    )
}

class SubGhzDecoder : RxDecoder {
    override val id = "ui_subghzd"
    override val name = "Sub-GHz Decoder"
    override val defaultFreqHz = 433_920_000L
    override val defaultSampleRateHz = 1_000_000
    override val modulation = "OOK/FSK"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        if (bytes.size < 3) return emptyList()
        val env = RxDspBits.amEnvelopeCs8(bytes)
        val peak = env.maxOrNull() ?: 0f
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "SubGHz",
                "Burst ${bytes.size}B peak=%.2f".format(peak),
                "hex=${RxDspBits.toHex(bytes)}",
                freqHz,
                -55f,
                true,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "SubGHz", "EV1527 24-bit • 0x5A3C19",
        "TE=350us repeats=4 modulation=OOK", freqHz, -48f, true,
    )
}

class ProtoViewDecoder : RxDecoder {
    override val id = "protoview"
    override val name = "ProtoView + .SUB"
    override val defaultFreqHz = 433_920_000L
    override val defaultSampleRateHz = 2_000_000
    override val modulation = "OOK/ASK/FSK"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        val text = bytes.toString(Charsets.UTF_8)
        if (text.contains("RAW_Data:")) {
            val pulses = text.substringAfter("RAW_Data:").trim()
                .split(Regex("\\s+")).mapNotNull { it.toIntOrNull() }.toIntArray()
            val burst = SubGhzOokParser.decodePulses(pulses) ?: return emptyList()
            return listOf(
                RxPacket(
                    System.currentTimeMillis(),
                    "ProtoView",
                    "HEX ${burst.hex} (${burst.pulseCount} pulses)",
                    "short=${burst.avgShortUs}us bits=${burst.bits.take(32)}",
                    freqHz,
                    -50f,
                    true,
                ),
            )
        }
        if (bytes.size < 2) return emptyList()
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "ProtoView",
                "Raw frame ${bytes.size}B",
                RxDspBits.toHex(bytes, 24),
                freqHz,
                -54f,
                true,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "ProtoView", "Oregon v2.1 • THGR122NX 22.4C 54%",
        "RAW pulses=162 TE=488us CRC=OK", freqHz, -51f, true,
    )
}

class WeatherStationDecoder : RxDecoder {
    override val id = "ui_weatherstation"
    override val name = "Weather Stations"
    override val defaultFreqHz = 433_920_000L
    override val defaultSampleRateHz = 1_000_000
    override val modulation = "OOK/FSK"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        // Generic 6-byte ISM weather sensor: [idHi, idLo, temp10Hi, temp10Lo, humidity, crc8]
        if (bytes.size < 6) return emptyList()
        val id = ((bytes[0].toInt() and 0xFF) shl 8) or (bytes[1].toInt() and 0xFF)
        val tempRaw = (((bytes[2].toInt() and 0xFF) shl 8) or (bytes[3].toInt() and 0xFF)).toShort()
        val tempC = tempRaw / 10.0
        val hum = bytes[4].toInt() and 0xFF
        val crcOk = RxDspBits.crc8(bytes.copyOfRange(0, 5)) == (bytes[5].toInt() and 0xFF)
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "Weather",
                "ID 0x%04X • %.1f°C %d%% RH".format(id, tempC, hum),
                "CRC=${if (crcOk) "OK" else "BAD"}",
                freqHz,
                -57f,
                crcOk,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "Weather", "Acurite-5n1 ID 0x1A2B • 26.8°C 49% RH",
        "wind=7.2km/h rain=0.0mm CRC=OK", freqHz, -56f, true,
    )
}

class TpmsRxDecoder : RxDecoder {
    override val id = "tpmsrx"
    override val name = "TPMS RX"
    override val defaultFreqHz = 433_920_000L
    override val defaultSampleRateHz = 1_000_000
    override val modulation = "FSK/Manchester"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        val f = TpmsParser.parse(bytes) ?: return emptyList()
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "TPMS",
                "ID ${f.sensorId} • %.1f kPa • %d°C".format(f.pressureKpa, f.tempC),
                "PSI=%.1f CRC=${if (f.crcOk) "OK" else "BAD"}".format(f.pressureKpa * 0.145038),
                freqHz,
                -62f,
                f.crcOk,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "TPMS", "ID 4F82C19A • 227.5 kPa • 29°C",
        "PSI=33.0 Schrader CRC=OK", freqHz, -60f, true,
    )
}

/** Passive RX-only keyfob timing/protocol analyzer (no TX/replay/attack features). */
class KeyfobRxDecoder : RxDecoder {
    override val id = "keyfob"
    override val name = "Keyfob Analyzer (RX)"
    override val defaultFreqHz = 433_920_000L
    override val defaultSampleRateHz = 1_000_000
    override val modulation = "OOK/PWM"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        if (bytes.size < 4) return emptyList()
        val fixed = RxDspBits.toHex(bytes.copyOfRange(0, minOf(4, bytes.size)))
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "Keyfob-RX",
                "Fixed-code pulse $fixed (${bytes.size}B)",
                "Passive inspection only",
                freqHz,
                -53f,
                true,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "Keyfob-RX", "Observed 66-bit PWM burst (passive)",
        "TE=400us freq=433.92MHz (analysis only)", freqHz, -51f, true,
    )
}

class ErtMeterDecoder : RxDecoder {
    override val id = "ert"
    override val name = "ERT Utility Meters"
    override val defaultFreqHz = 915_000_000L
    override val defaultSampleRateHz = 2_000_000
    override val modulation = "OOK Manchester"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        val r = ErtParser.parse(bytes) ?: return emptyList()
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "ERT",
                "Meter #${r.meterId} • Reading ${r.consumption}",
                "Type=${r.commodityType} CRC=${if (r.crcOk) "OK" else "BAD"}",
                freqHz,
                -68f,
                r.crcOk,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "ERT", "Meter #48219044 • Reading 18423",
        "Type=7 (Electric) CRC=OK", freqHz, -66f, true,
    )
}

class WmbusRxDecoder : RxDecoder {
    override val id = "wmbus_rx"
    override val name = "Wireless M-Bus"
    override val defaultFreqHz = 868_950_000L
    override val defaultSampleRateHz = 1_600_000
    override val modulation = "FSK T1/C1"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        val f = WmbusParser.parse(bytes) ?: return emptyList()
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "wM-Bus",
                "${f.manufacturer} #${f.deviceId}",
                "L=${f.lField} C=0x%02X CRC=${if (f.crcOk) "OK" else "BAD"}".format(f.cField),
                freqHz,
                -67f,
                f.crcOk,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "wM-Bus", "KAM #77301924 (Water)",
        "Mode=C1 L=32 C=0x44 CRC=OK", freqHz, -65f, true,
    )
}

class SigfoxRxDecoder : RxDecoder {
    override val id = "ui_sigfrx"
    override val name = "Sigfox UNB RX"
    override val defaultFreqHz = 868_130_000L
    override val defaultSampleRateHz = 1_000_000
    override val modulation = "DBPSK 100bps"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        if (bytes.size < 14) return emptyList() // 4B ID + 8B payload + 2B CRC16
        val devId = (0 until 4).joinToString("") { "%02X".format(bytes[it]) }
        val payload = bytes.copyOfRange(4, 12)
        val rxCrc = ((bytes[12].toInt() and 0xFF) shl 8) or (bytes[13].toInt() and 0xFF)
        val crcOk = RxDspBits.crc16Ccitt(bytes.copyOfRange(0, 12)) == rxCrc
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "Sigfox",
                "Dev $devId • ${RxDspBits.toHex(payload)}",
                "CRC=${if (crcOk) "OK" else "BAD"}",
                freqHz,
                -82f,
                crcOk,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "Sigfox", "Dev 00C4A19E • 01020304AABBCCDD",
        "UNB 100bps DBPSK CRC=OK", freqHz, -84f, true,
    )
}
