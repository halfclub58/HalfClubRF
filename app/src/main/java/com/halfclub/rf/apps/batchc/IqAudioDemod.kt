package com.halfclub.rf.apps.batchc

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.halfclub.rf.core.model.CaptureFormat
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

enum class AudioDemodMode(val label: String) {
    AM("AM"),
    NFM("NFM"),
    WFM("WFM"),
}

/** Persistent filter/phase state carried across consecutive IQ chunks during continuous replay. */
data class DemodState(
    var prevI: Float = 0f,
    var prevQ: Float = 0f,
    var dcAvg: Float = 0f,
    var deemphPrev: Float = 0f,
    var decimAccum: Float = 0f,
    var decimCount: Int = 0,
    var hasPrev: Boolean = false,
)

/**
 * Pure-Kotlin continuous IQ-to-audio demodulator for offline `.cs8` and PortaPack `.C16` replay.
 * Safe against zero-length, odd-length, and truncated trailing bytes.
 */
object IqAudioDemodulator {
    /** Converts interleaved signed 8-bit IQ (`.cs8`) bytes to normalized float I/Q arrays. */
    fun cs8ToFloatIq(bytes: ByteArray, len: Int = bytes.size): Pair<FloatArray, FloatArray> {
        val safeLen = len.coerceIn(0, bytes.size)
        val pairs = safeLen / 2
        if (pairs <= 0) return FloatArray(0) to FloatArray(0)
        val iArr = FloatArray(pairs)
        val qArr = FloatArray(pairs)
        for (n in 0 until pairs) {
            iArr[n] = bytes[2 * n].toFloat() / 128f
            qArr[n] = bytes[2 * n + 1].toFloat() / 128f
        }
        return iArr to qArr
    }

    /** Converts interleaved little-endian signed 16-bit IQ (`.C16`) bytes to normalized float I/Q arrays. */
    fun c16ToFloatIq(bytes: ByteArray, len: Int = bytes.size): Pair<FloatArray, FloatArray> {
        val safeLen = len.coerceIn(0, bytes.size)
        val pairs = safeLen / 4
        if (pairs <= 0) return FloatArray(0) to FloatArray(0)
        val iArr = FloatArray(pairs)
        val qArr = FloatArray(pairs)
        for (n in 0 until pairs) {
            val base = n * 4
            val iv = ((bytes[base].toInt() and 0xFF) or (bytes[base + 1].toInt() shl 8)).toShort()
            val qv = ((bytes[base + 2].toInt() and 0xFF) or (bytes[base + 3].toInt() shl 8)).toShort()
            iArr[n] = iv.toFloat() / 32768f
            qArr[n] = qv.toFloat() / 32768f
        }
        return iArr to qArr
    }

    /**
     * Demodulates an interleaved `.cs8` or `.C16` block into 16-bit mono PCM audio samples.
     * Supports AM envelope (with DC blocker), NFM, and WFM (with single-pole de-emphasis).
     */
    fun demodBlockToPcm16(
        bytes: ByteArray,
        format: CaptureFormat,
        mode: AudioDemodMode,
        inputRateHz: Int,
        audioRateHz: Int = 24_000,
        deemphasisUs: Int = 75,
        state: DemodState = DemodState(),
        len: Int = bytes.size,
    ): ShortArray {
        val (iArr, qArr) = when (format) {
            CaptureFormat.CS8 -> cs8ToFloatIq(bytes, len)
            CaptureFormat.C16 -> c16ToFloatIq(bytes, len)
        }
        if (iArr.isEmpty()) return ShortArray(0)

        val safeAudioRate = audioRateHz.coerceIn(8_000, 96_000)
        val safeInRate = inputRateHz.coerceAtLeast(safeAudioRate)
        val decim = (safeInRate / safeAudioRate).coerceAtLeast(1)
        val alphaDeemph = if (mode == AudioDemodMode.WFM && deemphasisUs > 0) {
            exp(-1.0 / (safeAudioRate * deemphasisUs * 1e-6)).toFloat()
        } else {
            0f
        }
        val gain = when (mode) {
            AudioDemodMode.AM -> 28_000f
            AudioDemodMode.NFM -> 18_000f
            AudioDemodMode.WFM -> 12_000f
        }

        val outCap = (iArr.size / decim) + 1
        val out = ArrayList<Short>(outCap)

        for (n in iArr.indices) {
            val ci = iArr[n]
            val cq = qArr[n]
            val sample = when (mode) {
                AudioDemodMode.AM -> {
                    val env = hypot(ci, cq)
                    state.dcAvg += 0.002f * (env - state.dcAvg)
                    env - state.dcAvg
                }
                AudioDemodMode.NFM, AudioDemodMode.WFM -> {
                    val d = if (!state.hasPrev) {
                        state.hasPrev = true
                        0f
                    } else {
                        val re = ci * state.prevI + cq * state.prevQ
                        val im = cq * state.prevI - ci * state.prevQ
                        atan2(im, re) / PI.toFloat()
                    }
                    state.prevI = ci
                    state.prevQ = cq
                    d
                }
            }
            state.decimAccum += sample
            state.decimCount += 1
            if (state.decimCount >= decim) {
                var y = state.decimAccum / state.decimCount.toFloat()
                state.decimAccum = 0f
                state.decimCount = 0
                if (alphaDeemph > 0f) {
                    y = (1f - alphaDeemph) * y + alphaDeemph * state.deemphPrev
                    state.deemphPrev = y
                }
                val pcm = (y * gain).toInt().coerceIn(-32_767, 32_767).toShort()
                out.add(pcm)
            }
        }
        return out.toShortArray()
    }

    /** Generates a synthetic FM-modulated `.cs8` test buffer carrying a 1 kHz audio tone. */
    fun generateFmToneCs8(
        toneHz: Double = 1000.0,
        deviationHz: Double = 5000.0,
        sampleRateHz: Int = 240_000,
        sampleCount: Int = 24_000,
    ): ByteArray {
        val out = ByteArray(sampleCount * 2)
        var carrierPhase = 0.0
        for (n in 0 until sampleCount) {
            val mod = sin(2.0 * PI * toneHz * n / sampleRateHz)
            carrierPhase += 2.0 * PI * deviationHz * mod / sampleRateHz
            out[2 * n] = (cos(carrierPhase) * 90.0).toInt().toByte()
            out[2 * n + 1] = (sin(carrierPhase) * 90.0).toInt().toByte()
        }
        return out
    }
}

/**
 * Threaded offline `.cs8` / `.C16` continuous replay streamer feeding both AudioTrack
 * (AM / NFM / WFM) and an optional RX decoder callback with deterministic generation-token teardown.
 */
class OfflineIqAudioPlayer {
    private val generation = AtomicInteger(0)
    @Volatile private var playing = false
    @Volatile private var worker: Thread? = null

    val isPlaying: Boolean get() = playing

    fun start(
        file: File,
        format: CaptureFormat,
        mode: AudioDemodMode,
        inputRateHz: Int,
        audioRateHz: Int = 24_000,
        loop: Boolean = false,
        onChunk: (ByteArray) -> Unit = {},
        onProgress: (Long) -> Unit = {},
        onStopped: () -> Unit = {},
    ) {
        stop()
        if (!file.exists() || !file.isFile || file.length() <= 0L) {
            onStopped()
            return
        }
        val myGen = generation.incrementAndGet()
        playing = true
        worker = Thread({
            val track = makeAudioTrack(audioRateHz)
            val state = DemodState()
            val buf = ByteArray(16_384)
            var total = 0L
            track?.play()
            try {
                do {
                    file.inputStream().use { input ->
                        while (playing && generation.get() == myGen) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            // Align chunk length to sample boundary so trailing partial sample isn't misinterpreted
                            val aligned = n - (n % format.bytesPerSample)
                            if (aligned <= 0) continue
                            val slice = buf.copyOfRange(0, aligned)
                            onChunk(slice)
                            val pcm = IqAudioDemodulator.demodBlockToPcm16(
                                bytes = slice,
                                format = format,
                                mode = mode,
                                inputRateHz = inputRateHz,
                                audioRateHz = audioRateHz,
                                state = state,
                            )
                            if (pcm.isNotEmpty()) {
                                track?.write(pcm, 0, pcm.size)
                            }
                            total += aligned.toLong()
                            onProgress(total)
                        }
                    }
                } while (loop && playing && generation.get() == myGen)
            } catch (_: Exception) {
            } finally {
                if (generation.get() == myGen) playing = false
                runCatching { track?.stop(); track?.release() }
                onStopped()
            }
        }, "halfclubrf-iq-replay").apply { start() }
    }

    fun stop() {
        generation.incrementAndGet()
        playing = false
        val old = worker
        worker = null
        if (old != null && old !== Thread.currentThread()) {
            old.interrupt()
            runCatching { old.join(300L) }
        }
    }

    private fun makeAudioTrack(sampleRate: Int): AudioTrack? = runCatching {
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(sampleRate)
        AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(minBuf)
            .build()
    }.getOrNull()
}
