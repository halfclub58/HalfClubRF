package com.halfclub.rf.apps.utilities

import com.halfclub.rf.core.model.CaptureFormat
import com.halfclub.rf.core.storage.CaptureMetadata
import com.halfclub.rf.core.storage.MetadataWriters
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Trims raw interleaved `.cs8` or PortaPack `.C16` IQ files strictly on sample boundaries. */
object IqTrimmer {
    data class TrimResult(val outputFile: File, val samplesWritten: Long, val bytesWritten: Long)

    fun sampleCount(fileBytes: Long, format: CaptureFormat): Long =
        fileBytes / format.bytesPerSample.toLong()

    fun trimFile(
        input: File,
        output: File,
        format: CaptureFormat,
        startSample: Long,
        endSample: Long,
        metadata: CaptureMetadata? = null,
    ): TrimResult {
        if (!input.exists() || !input.isFile) {
            return TrimResult(output, 0L, 0L)
        }
        val bps = format.bytesPerSample.toLong().coerceAtLeast(1L)
        val total = sampleCount(input.length(), format)
        val lo = startSample.coerceIn(0L, total)
        val hi = endSample.coerceIn(lo, total)
        val count = hi - lo
        val bytesToCopy = count * bps

        output.parentFile?.mkdirs()
        RandomAccessFile(input, "r").use { raf ->
            raf.seek(lo * bps)
            output.outputStream().buffered(65536).use { out ->
                val buf = ByteArray(65536)
                var remaining = bytesToCopy
                while (remaining > 0L) {
                    val toRead = min(remaining, buf.size.toLong()).toInt()
                    val n = raf.read(buf, 0, toRead)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    remaining -= n.toLong()
                }
            }
        }
        if (metadata != null) {
            MetadataWriters.writeSidecars(output, metadata.copy(format = format))
        }
        return TrimResult(output, count, output.length())
    }
}

/** PCM 8-bit/16-bit WAV parser and downsampled waveform peak extractor. */
object WavParser {
    data class WavInfo(
        val sampleRateHz: Int,
        val channels: Int,
        val bitsPerSample: Int,
        val dataBytes: Int,
        val durationSec: Double,
        val peaks: FloatArray,
    )

    fun parseBytes(bytes: ByteArray, bucketCount: Int = 128): WavInfo? {
        if (bytes.size < 44) return null
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF") return null
        if (String(bytes, 8, 4, Charsets.US_ASCII) != "WAVE") return null

        var offset = 12
        var channels = 1
        var sampleRate = 0
        var bitsPerSample = 16
        var dataOffset = -1
        var dataSize = 0

        while (offset + 8 <= bytes.size) {
            val id = String(bytes, offset, 4, Charsets.US_ASCII)
            val size = bb.getInt(offset + 4)
            val payload = offset + 8
            if (size < 0 || size > bytes.size - payload) break
            when (id) {
                "fmt " -> if (size >= 16 && payload + 16 <= bytes.size) {
                    channels = bb.getShort(payload + 2).toInt() and 0xFFFF
                    sampleRate = bb.getInt(payload + 4)
                    bitsPerSample = bb.getShort(payload + 14).toInt() and 0xFFFF
                }
                "data" -> {
                    dataOffset = payload
                    dataSize = min(size, bytes.size - payload)
                    break
                }
            }
            val next = payload + size + (size and 1)
            if (next <= offset) break
            offset = next
        }
        if (dataOffset < 0 || sampleRate <= 0 || channels <= 0) return null
        val bytesPerSample = (bitsPerSample / 8).coerceAtLeast(1)
        val frameBytes = bytesPerSample * channels
        val totalFrames = dataSize / frameBytes
        val buckets = bucketCount.coerceAtLeast(1)
        val peaks = FloatArray(buckets)
        if (totalFrames > 0) {
            for (b in 0 until buckets) {
                val fStart = (b.toLong() * totalFrames / buckets).toInt()
                val fEnd = (((b + 1).toLong() * totalFrames / buckets).toInt()).coerceAtLeast(fStart + 1).coerceAtMost(totalFrames)
                var maxAmp = 0f
                val step = max(1, (fEnd - fStart) / 64)
                var f = fStart
                while (f < fEnd) {
                    val pos = dataOffset + f * frameBytes
                    val v = when (bitsPerSample) {
                        8 -> abs((bytes[pos].toInt() and 0xFF) - 128) / 128f
                        else -> if (pos + 1 < bytes.size) abs(bb.getShort(pos).toInt()) / 32768f else 0f
                    }
                    if (v > maxAmp) maxAmp = v
                    f += step
                }
                peaks[b] = maxAmp.coerceIn(0f, 1f)
            }
        }
        val duration = totalFrames.toDouble() / sampleRate.toDouble()
        return WavInfo(sampleRate, channels, bitsPerSample, dataSize, duration, peaks)
    }

    /** Generates a clean 16-bit mono PCM sine WAV byte array for preview/testing. */
    fun generateToneWav(freqHz: Double, durationSec: Double, sampleRateHz: Int = 16000): ByteArray {
        val frames = (durationSec * sampleRateHz).roundToInt().coerceAtLeast(1)
        val dataSize = frames * 2
        val bb = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray(Charsets.US_ASCII))
        bb.putInt(36 + dataSize)
        bb.put("WAVE".toByteArray(Charsets.US_ASCII))
        bb.put("fmt ".toByteArray(Charsets.US_ASCII))
        bb.putInt(16)
        bb.putShort(1) // PCM
        bb.putShort(1) // Mono
        bb.putInt(sampleRateHz)
        bb.putInt(sampleRateHz * 2)
        bb.putShort(2)
        bb.putShort(16)
        bb.put("data".toByteArray(Charsets.US_ASCII))
        bb.putInt(dataSize)
        for (i in 0 until frames) {
            val s = (sin(2.0 * PI * freqHz * i / sampleRateHz) * 24000.0).toInt().toShort()
            bb.putShort(s)
        }
        return bb.array()
    }
}

/** PortaPack replay playlist parser/serializer (`path,freq_hz,repeats`). */
data class PlaylistItem(val path: String, val freqHz: Long, val repeats: Int = 1)

object PlaylistParser {
    fun parse(text: String): List<PlaylistItem> =
        text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { line ->
                val parts = line.split(',').map { it.trim() }
                if (parts.isEmpty() || parts[0].isEmpty()) return@mapNotNull null
                val freq = parts.getOrNull(1)?.toLongOrNull() ?: 433_920_000L
                val rep = (parts.getOrNull(2)?.toIntOrNull() ?: 1).coerceAtLeast(1)
                PlaylistItem(parts[0], freq, rep)
            }
            .toList()

    fun format(items: List<PlaylistItem>): String =
        items.joinToString("\n", postfix = if (items.isEmpty()) "" else "\n") {
            "${it.path},${it.freqHz},${it.repeats}"
        }
}

/** Flipper Zero / PortaPack `.sub` offline OOK/RAW file parser & serializer. */
data class OokSubFile(
    val filetype: String = "Flipper SubGhz RAW File",
    val version: Int = 1,
    val frequencyHz: Long = 433_920_000L,
    val preset: String = "FuriHalSubGhzPresetOok650Async",
    val protocol: String = "RAW",
    val rawTimingsUs: List<Int> = emptyList(),
)

object OokSubParser {
    fun parse(text: String): OokSubFile {
        var filetype = "Flipper SubGhz RAW File"
        var version = 1
        var freq = 433_920_000L
        var preset = "FuriHalSubGhzPresetOok650Async"
        var protocol = "RAW"
        val timings = mutableListOf<Int>()

        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val key = line.substring(0, colon).trim()
            val value = line.substring(colon + 1).trim()
            when (key) {
                "Filetype" -> filetype = value
                "Version" -> version = value.toIntOrNull() ?: 1
                "Frequency" -> freq = value.toLongOrNull() ?: freq
                "Preset" -> preset = value
                "Protocol" -> protocol = value
                "RAW_Data" -> {
                    if (timings.size < 100_000) {
                        value.split(Regex("\\s+")).forEach { tok ->
                            if (timings.size < 100_000) tok.toIntOrNull()?.let { timings.add(it) }
                        }
                    }
                }
            }
        }
        return OokSubFile(filetype, version, freq, preset, protocol, timings)
    }

    fun format(sub: OokSubFile): String = buildString {
        appendLine("Filetype: ${sub.filetype}")
        appendLine("Version: ${sub.version}")
        appendLine("Frequency: ${sub.frequencyHz}")
        appendLine("Preset: ${sub.preset}")
        appendLine("Protocol: ${sub.protocol}")
        sub.rawTimingsUs.chunked(32).forEach { chunk ->
            appendLine("RAW_Data: ${chunk.joinToString(" ")}")
        }
    }
}

/** ITU Morse code encoder/decoder and Paris timing calculator. */
object MorseCodec {
    private val charToCode = mapOf(
        'A' to ".-", 'B' to "-...", 'C' to "-.-.", 'D' to "-..", 'E' to ".",
        'F' to "..-.", 'G' to "--.", 'H' to "....", 'I' to "..", 'J' to ".---",
        'K' to "-.-", 'L' to ".-..", 'M' to "--", 'N' to "-.", 'O' to "---",
        'P' to ".--.", 'Q' to "--.-", 'R' to ".-.", 'S' to "...", 'T' to "-",
        'U' to "..-", 'V' to "...-", 'W' to ".--", 'X' to "-..-", 'Y' to "-.--",
        'Z' to "--..",
        '0' to "-----", '1' to ".----", '2' to "..---", '3' to "...--", '4' to "....-",
        '5' to ".....", '6' to "-....", '7' to "--...", '8' to "---..", '9' to "----.",
        '/' to "-..-.", '?' to "..--..", '.' to ".-.-.-", ',' to "--..--",
    )
    private val codeToChar = charToCode.entries.associate { (k, v) -> v to k }

    fun encode(text: String): String =
        text.uppercase()
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .joinToString(" / ") { word ->
                word.mapNotNull { charToCode[it] }.joinToString(" ")
            }

    fun decode(morse: String): String =
        morse.trim()
            .split("/")
            .joinToString(" ") { word ->
                word.trim().split(Regex("\\s+"))
                    .filter { it.isNotEmpty() }
                    .mapNotNull { codeToChar[it] }
                    .joinToString("")
            }.trim()

    /** Standard PARIS dit duration in ms (`1200 / WPM`). */
    fun ditMs(wpm: Int): Long = (1200.0 / wpm.coerceIn(5, 60).toDouble()).roundToInt().toLong()
}

/** RF engineering, dB, FSPL, SWR, and password entropy calculator utilities. */
object RfCalculator {
    fun dbmToMw(dbm: Double): Double = 10.0.pow(dbm / 10.0)
    fun mwToDbm(mw: Double): Double = 10.0 * log10(mw.coerceAtLeast(1e-12))
    fun dbmToVrms50Ohm(dbm: Double): Double = sqrt(dbmToMw(dbm) / 1000.0 * 50.0)

    /** Free-space path loss in dB for distance in km and frequency in MHz. */
    fun fsplDb(distanceKm: Double, freqMhz: Double): Double =
        20.0 * log10(distanceKm.coerceAtLeast(1e-6)) + 20.0 * log10(freqMhz.coerceAtLeast(1e-6)) + 32.44

    fun swrToGamma(swr: Double): Double {
        val s = swr.coerceAtLeast(1.0)
        return (s - 1.0) / (s + 1.0)
    }

    fun swrToReturnLossDb(swr: Double): Double {
        val g = swrToGamma(swr)
        return if (g <= 1e-9) 99.9 else -20.0 * log10(g)
    }

    fun swrToMismatchLossDb(swr: Double): Double {
        val g = swrToGamma(swr)
        return -10.0 * log10((1.0 - g * g).coerceAtLeast(1e-12))
    }
}

/** 5-band parametric audio EQ curve evaluator & presets (for GFX EQ). */
object EqEngine {
    val BandsHz = listOf(120.0, 400.0, 1000.0, 2600.0, 6000.0)
    val Presets: Map<String, List<Float>> = mapOf(
        "Flat" to listOf(0f, 0f, 0f, 0f, 0f),
        "Voice" to listOf(-6f, 2f, 4f, 5f, -4f),
        "CW Peak" to listOf(-12f, -6f, 8f, -10f, -12f),
        "Broadcast" to listOf(4f, 1f, 0f, 2f, 4f),
        "HF Clean" to listOf(-8f, 0f, 3f, 2f, -10f),
    )

    /** Approximated combined bell response in dB at frequency [freqHz]. */
    fun responseDbAt(freqHz: Double, gainsDb: List<Float>, q: Double = 1.4): Float {
        var total = 0.0
        for (i in BandsHz.indices) {
            val f0 = BandsHz[i]
            val g = gainsDb.getOrElse(i) { 0f }.toDouble()
            val octaves = log10(freqHz.coerceAtLeast(10.0) / f0) / log10(2.0)
            val weight = 1.0 / (1.0 + (octaves * q * 2.0).pow(2.0))
            total += g * weight
        }
        return total.toFloat().coerceIn(-18f, 18f)
    }

    fun generateCurve(gainsDb: List<Float>, points: Int = 64): FloatArray {
        val lo = log10(50.0)
        val hi = log10(12000.0)
        return FloatArray(points) { i ->
            val f = 10.0.pow(lo + (hi - lo) * i / (points - 1).coerceAtLeast(1))
            responseDbAt(f, gainsDb)
        }
    }
}

/** CSPRNG password generator using `SecureRandom`. */
object PasswordGen {
    private const val LOWER = "abcdefghijklmnopqrstuvwxyz"
    private const val UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private const val DIGITS = "0123456789"
    private const val SYMBOLS = "!@#\$%^&*()-_=+[]{}?"
    private val rng = SecureRandom()

    fun generate(
        length: Int = 20,
        useUpper: Boolean = true,
        useDigits: Boolean = true,
        useSymbols: Boolean = true,
    ): String {
        val pool = buildString {
            append(LOWER)
            if (useUpper) append(UPPER)
            if (useDigits) append(DIGITS)
            if (useSymbols) append(SYMBOLS)
        }
        val n = length.coerceIn(8, 64)
        return buildString(n) {
            repeat(n) { append(pool[rng.nextInt(pool.length)]) }
        }
    }

    fun entropyBits(length: Int, useUpper: Boolean, useDigits: Boolean, useSymbols: Boolean): Double {
        var size = LOWER.length
        if (useUpper) size += UPPER.length
        if (useDigits) size += DIGITS.length
        if (useSymbols) size += SYMBOLS.length
        return length.coerceAtLeast(1) * (log10(size.toDouble()) / log10(2.0))
    }
}

/** Monotonic stopwatch state math (testable without Android clocks). */
data class StopwatchState(
    val running: Boolean = false,
    val accumulatedMs: Long = 0L,
    val startedAtMs: Long = 0L,
    val lapsMs: List<Long> = emptyList(),
) {
    fun elapsedMs(nowMs: Long): Long = if (running) accumulatedMs + max(0L, nowMs - startedAtMs) else accumulatedMs
    fun start(nowMs: Long): StopwatchState = if (running) this else copy(running = true, startedAtMs = nowMs)
    fun pause(nowMs: Long): StopwatchState = if (!running) this else copy(running = false, accumulatedMs = elapsedMs(nowMs))
    fun lap(nowMs: Long): StopwatchState = if (!running) this else copy(lapsMs = listOf(elapsedMs(nowMs)) + lapsMs)
    fun reset(): StopwatchState = StopwatchState()
}
