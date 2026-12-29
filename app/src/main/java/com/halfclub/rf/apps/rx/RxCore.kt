package com.halfclub.rf.apps.rx

import com.halfclub.rf.core.registry.SdrToolController
import com.halfclub.rf.core.registry.ToolCategory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot

data class RxPacket(
    val timestampMs: Long,
    val protocol: String,
    val summary: String,
    val details: String = "",
    val freqHz: Long = 0L,
    val rssiDb: Float = -60f,
    val crcOk: Boolean = true,
)

interface RxDecoder {
    val id: String
    val name: String
    val defaultFreqHz: Long
    val defaultSampleRateHz: Int
    val modulation: String
    fun decodeFrame(bytes: ByteArray, freqHz: Long = defaultFreqHz): List<RxPacket>
    fun demoPacket(freqHz: Long = defaultFreqHz): RxPacket
}

/**
 * Shared typed `SdrToolController` for every Batch B RX decoder.
 * Manages running state, bounded decoded packet ring, counters, and synthetic demo testing.
 */
class RxDecoderController(
    val decoder: RxDecoder,
) : SdrToolController {
    override val toolId: String = decoder.id
    override val displayName: String = decoder.name
    override val category: ToolCategory = ToolCategory.Rx

    private val _running = MutableStateFlow(false)
    override val isRunning: StateFlow<Boolean> = _running.asStateFlow()

    private val _packets = MutableStateFlow<List<RxPacket>>(emptyList())
    val packets: StateFlow<List<RxPacket>> = _packets.asStateFlow()

    private val _goodCount = MutableStateFlow(0L)
    val goodCount: StateFlow<Long> = _goodCount.asStateFlow()

    private val _badCount = MutableStateFlow(0L)
    val badCount: StateFlow<Long> = _badCount.asStateFlow()

    fun start() {
        _running.value = true
    }

    override fun stop() {
        _running.value = false
    }

    fun feedBytes(bytes: ByteArray, freqHz: Long = decoder.defaultFreqHz): List<RxPacket> {
        val out = decoder.decodeFrame(bytes, freqHz)
        if (out.isEmpty()) {
            _badCount.value += 1L
        } else {
            out.forEach { pkt ->
                if (pkt.crcOk) _goodCount.value += 1L else _badCount.value += 1L
            }
            _packets.value = (out + _packets.value).take(MAX_PACKETS)
        }
        return out
    }

    fun emitDemo(freqHz: Long = decoder.defaultFreqHz): RxPacket {
        val pkt = decoder.demoPacket(freqHz)
        if (pkt.crcOk) _goodCount.value += 1L else _badCount.value += 1L
        _packets.value = (listOf(pkt) + _packets.value).take(MAX_PACKETS)
        return pkt
    }

    fun clear() {
        _packets.value = emptyList()
        _goodCount.value = 0L
        _badCount.value = 0L
    }

    companion object {
        private const val MAX_PACKETS = 200
    }
}

/** Shared DSP, checksum, FEC, and bit-level helpers for pure-Kotlin RX decoders. */
object RxDspBits {
    /** Mode S / ADS-B 24-bit CRC (generator 0xFFF409). Returns 0 when valid over full message. */
    fun adsbCrc24(bytes: ByteArray): Int {
        var crc = 0
        for (b in bytes) {
            crc = crc xor ((b.toInt() and 0xFF) shl 16)
            for (i in 0 until 8) {
                crc = crc shl 1
                if ((crc and 0x1000000) != 0) crc = crc xor 0x1FFF409
            }
        }
        return crc and 0xFFFFFF
    }

    /** Computes BLE 24-bit CRC over payload with standard init (0x555555). */
    fun bleCrc24(data: ByteArray, init: Int = 0x555555): Int {
        var crc = init
        for (b in data) {
            var v = b.toInt() and 0xFF
            for (i in 0 until 8) {
                val bit = (v and 1) xor (crc and 1)
                crc = crc ushr 1
                if (bit != 0) crc = crc xor 0xDA6000
                v = v ushr 1
            }
        }
        return crc and 0xFFFFFF
    }

    /** Standard CRC-16/CCITT-FALSE (poly 0x1021, init 0xFFFF). */
    fun crc16Ccitt(data: ByteArray, init: Int = 0xFFFF): Int {
        var crc = init
        for (b in data) {
            crc = crc xor ((b.toInt() and 0xFF) shl 8)
            for (i in 0 until 8) {
                crc = if ((crc and 0x8000) != 0) (crc shl 1) xor 0x1021 else crc shl 1
            }
        }
        return crc and 0xFFFF
    }

    /** Reflected CRC-16/X.25 (AIS / AX.25 HDLC, poly 0x8408). */
    fun crc16X25(data: ByteArray): Int {
        var crc = 0xFFFF
        for (b in data) {
            crc = crc xor (b.toInt() and 0xFF)
            for (i in 0 until 8) {
                crc = if ((crc and 1) != 0) (crc ushr 1) xor 0x8408 else crc ushr 1
            }
        }
        return (crc xor 0xFFFF) and 0xFFFF
    }

    /** CRC-8 (poly 0x07) used by TPMS / weather sensors. */
    fun crc8(data: ByteArray, poly: Int = 0x07, init: Int = 0x00): Int {
        var crc = init
        for (b in data) {
            crc = crc xor (b.toInt() and 0xFF)
            for (i in 0 until 8) {
                crc = if ((crc and 0x80) != 0) ((crc shl 1) xor poly) and 0xFF else (crc shl 1) and 0xFF
            }
        }
        return crc and 0xFF
    }

    /** Checks POCSAG BCH(31,21) + even parity bit over a 32-bit codeword. */
    fun pocsagBchValid(word: Int): Boolean {
        var reg = word ushr 1
        for (i in 30 downTo 10) {
            if (((reg ushr i) and 1) != 0) {
                reg = reg xor (0x769 shl (i - 10))
            }
        }
        val syndrome = reg and 0x3FF
        val parityOk = (Integer.bitCount(word) and 1) == 0
        return syndrome == 0 && parityOk
    }

    /** Computes exact POCSAG BCH(31,21) + even parity codeword from 21-bit data field. */
    fun pocsagEncode(data21: Int): Int {
        var reg = (data21 and 0x1FFFFF) shl 10
        for (i in 30 downTo 10) {
            if (((reg ushr i) and 1) != 0) {
                reg = reg xor (0x769 shl (i - 10))
            }
        }
        val base = ((data21 and 0x1FFFFF) shl 11) or ((reg and 0x3FF) shl 1)
        return if ((Integer.bitCount(base) and 1) != 0) base or 1 else base
    }

    /** NRZI decode: 0 = transition, 1 = no transition. */
    fun decodeNrzi(bits: BooleanArray): BooleanArray {
        if (bits.isEmpty()) return BooleanArray(0)
        val out = BooleanArray(bits.size)
        var prev = bits[0]
        out[0] = true
        for (i in 1 until bits.size) {
            out[i] = bits[i] == prev
            prev = bits[i]
        }
        return out
    }

    /** BLE advertising channel dewhitening LFSR (x^7 + x^4 + 1). */
    fun bleDewhiten(data: ByteArray, channel: Int): ByteArray {
        var lfsr = (channel and 0x3F) or 0x40
        val out = ByteArray(data.size)
        for (i in data.indices) {
            var b = data[i].toInt() and 0xFF
            var dec = 0
            for (bit in 0 until 8) {
                val outBit = lfsr and 1
                lfsr = lfsr ushr 1
                if (outBit != 0) lfsr = lfsr xor 0x44
                val v = ((b ushr bit) and 1) xor outBit
                dec = dec or (v shl bit)
            }
            out[i] = dec.toByte()
        }
        return out
    }

    /** Goertzel single-bin power magnitude detector (two-tone paging, CW, VOR). */
    fun goertzelPower(samples: FloatArray, sampleRateHz: Double, targetHz: Double): Double {
        val omega = 2.0 * PI * targetHz / sampleRateHz
        val coeff = 2.0 * cos(omega)
        var q1 = 0.0
        var q2 = 0.0
        for (s in samples) {
            val q0 = coeff * q1 - q2 + s.toDouble()
            q2 = q1
            q1 = q0
        }
        return q1 * q1 + q2 * q2 - coeff * q1 * q2
    }

    /** Quadrature FM discriminator on interleaved signed 8-bit IQ bytes. */
    fun fmDiscriminateCs8(iq: ByteArray, len: Int = iq.size): FloatArray {
        val pairs = len / 2
        if (pairs < 2) return FloatArray(0)
        val out = FloatArray(pairs - 1)
        var pi = iq[0].toFloat()
        var pq = iq[1].toFloat()
        for (n in 1 until pairs) {
            val ci = iq[2 * n].toFloat()
            val cq = iq[2 * n + 1].toFloat()
            val re = ci * pi + cq * pq
            val im = cq * pi - ci * pq
            out[n - 1] = atan2(im, re)
            pi = ci
            pq = cq
        }
        return out
    }

    /** AM envelope magnitude on interleaved signed 8-bit IQ bytes. */
    fun amEnvelopeCs8(iq: ByteArray, len: Int = iq.size): FloatArray {
        val pairs = len / 2
        val out = FloatArray(pairs)
        for (n in 0 until pairs) {
            out[n] = hypot(iq[2 * n].toFloat(), iq[2 * n + 1].toFloat()) / 128f
        }
        return out
    }

    fun toHex(data: ByteArray, maxBytes: Int = 16): String =
        data.take(maxBytes).joinToString("") { "%02X".format(it) } + if (data.size > maxBytes) "..." else ""
}
