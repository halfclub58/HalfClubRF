package com.halfclub.rf.core.dsp

import com.halfclub.rf.core.model.CaptureFormat
import java.io.Closeable

/**
 * Low-level JNI bridge to `libhalfclubrf_dsp.so` (C++20 lock-free ring buffer, FFT, IQ writer).
 */
object NativeDspBridge {
    val isLoaded: Boolean = try {
        System.loadLibrary("halfclubrf_dsp")
        true
    } catch (_: Throwable) {
        false
    }

    external fun nativeCreate(fftSize: Int, ringCapacityBytes: Int): Long
    external fun nativeDestroy(handle: Long)
    external fun nativePushIq(handle: Long, data: ByteArray, len: Int): Int
    external fun nativeComputeSpectrum(handle: Long, outDb: FloatArray, outStats: FloatArray, maxBlocks: Int): Boolean
    external fun nativeGenerateTestFrame(handle: Long, phase: Double, outDb: FloatArray, outStats: FloatArray)
    external fun nativeDroppedBytes(handle: Long): Long
    external fun nativeClearRing(handle: Long)
    external fun nativeOpenRecorder(handle: Long, path: String, format: Int): Boolean
    external fun nativeCloseRecorder(handle: Long)
    external fun nativeRecorderBytes(handle: Long): Long
    external fun nativeRecorderSamples(handle: Long): Long
}

data class SpectrumFrame(
    val db: FloatArray,
    val noiseFloorDb: Float,
    val peakDb: Float,
    val peakBin: Int,
    val version: Int,
)

/**
 * Safe Kotlin facade around the C++20 native DSP & IQ recording engine.
 */
class NativeDspEngine(
    val fftSize: Int = 1024,
    ringCapacityBytes: Int = 8 * 1024 * 1024,
) : Closeable {
    private var handle: Long = if (NativeDspBridge.isLoaded) {
        NativeDspBridge.nativeCreate(fftSize, ringCapacityBytes)
    } else 0L

    private val dbBuffer = FloatArray(fftSize)
    private val statsBuffer = FloatArray(3)
    private var frameCounter = 0

    val ready: Boolean get() = handle != 0L

    fun pushIq(data: ByteArray, len: Int): Int {
        val h = handle
        if (h == 0L || len <= 0) return 0
        return NativeDspBridge.nativePushIq(h, data, len)
    }

    fun computeFrame(maxBlocks: Int = 4): SpectrumFrame? {
        val h = handle
        if (h == 0L) return null
        if (!NativeDspBridge.nativeComputeSpectrum(h, dbBuffer, statsBuffer, maxBlocks)) {
            return null
        }
        return SpectrumFrame(
            db = dbBuffer.copyOf(),
            noiseFloorDb = statsBuffer[0],
            peakDb = statsBuffer[1],
            peakBin = statsBuffer[2].toInt().coerceIn(0, fftSize - 1),
            version = ++frameCounter,
        )
    }

    fun generateTestFrame(phase: Double): SpectrumFrame {
        val h = handle
        if (h != 0L) {
            NativeDspBridge.nativeGenerateTestFrame(h, phase, dbBuffer, statsBuffer)
            return SpectrumFrame(
                db = dbBuffer.copyOf(),
                noiseFloorDb = statsBuffer[0],
                peakDb = statsBuffer[1],
                peakBin = statsBuffer[2].toInt().coerceIn(0, fftSize - 1),
                version = ++frameCounter,
            )
        }
        return SpectrumFrame(FloatArray(fftSize) { -95f }, -95f, -95f, fftSize / 2, ++frameCounter)
    }

    fun droppedBytes(): Long = handle.takeIf { it != 0L }?.let { NativeDspBridge.nativeDroppedBytes(it) } ?: 0L

    fun clearRing() {
        if (handle != 0L) NativeDspBridge.nativeClearRing(handle)
    }

    fun startRecording(path: String, format: CaptureFormat): Boolean {
        val h = handle
        if (h == 0L) return false
        val code = if (format == CaptureFormat.C16) 1 else 0
        return NativeDspBridge.nativeOpenRecorder(h, path, code)
    }

    fun stopRecording() {
        if (handle != 0L) NativeDspBridge.nativeCloseRecorder(handle)
    }

    fun recordedBytes(): Long = handle.takeIf { it != 0L }?.let { NativeDspBridge.nativeRecorderBytes(it) } ?: 0L

    fun recordedSamples(): Long = handle.takeIf { it != 0L }?.let { NativeDspBridge.nativeRecorderSamples(it) } ?: 0L

    override fun close() {
        val h = handle
        handle = 0L
        if (h != 0L) NativeDspBridge.nativeDestroy(h)
    }
}
