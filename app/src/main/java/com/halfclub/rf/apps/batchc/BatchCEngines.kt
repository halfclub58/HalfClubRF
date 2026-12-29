package com.halfclub.rf.apps.batchc

import com.halfclub.rf.core.registry.SdrToolController
import com.halfclub.rf.core.registry.ToolCategory
import com.halfclub.rf.core.storage.FreqmanEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/** Base typed controller for Batch C Capture, Spectrum, and Utility modules. */
abstract class BaseBatchCController(
    override val toolId: String,
    override val displayName: String,
    override val category: ToolCategory,
) : SdrToolController {
    protected val _running = MutableStateFlow(false)
    override val isRunning: StateFlow<Boolean> = _running.asStateFlow()

    open fun start() {
        _running.value = true
    }

    override fun stop() {
        _running.value = false
    }
}

// ---------------------------------------------------------------------------
// 1. ui_playlist — IQ Replay / Offline Decoder Feed
// ---------------------------------------------------------------------------

data class PlaylistReplayItem(
    val path: String,
    val centerFreqHz: Long = 433_920_000L,
    val sampleRateHz: Int = 2_000_000,
    val repeat: Int = 1,
)

object IqReplayEngine {
    /** Parses PortaPack .ppl playlist lines: `path,freqHz,sampleRateHz,repeat`. */
    fun parsePlaylist(text: String): List<PlaylistReplayItem> =
        text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { line ->
                val parts = line.split(',').map { it.trim() }
                val path = parts.getOrNull(0).orEmpty()
                if (path.isEmpty()) return@mapNotNull null
                PlaylistReplayItem(
                    path = path,
                    centerFreqHz = parts.getOrNull(1)?.toLongOrNull() ?: 433_920_000L,
                    sampleRateHz = parts.getOrNull(2)?.toIntOrNull() ?: 2_000_000,
                    repeat = (parts.getOrNull(3)?.toIntOrNull() ?: 1).coerceIn(1, 100),
                )
            }
            .toList()

    fun formatPlaylist(items: List<PlaylistReplayItem>): String =
        items.joinToString("\n") { "${it.path},${it.centerFreqHz},${it.sampleRateHz},${it.repeat}" }

    /** Streams a capture file in bounded chunks into [onChunk], returning total bytes read. */
    fun replayFileChunks(file: File, chunkSize: Int = 16_384, maxBytes: Long = 2_097_152L, onChunk: (ByteArray) -> Unit): Long {
        if (!file.exists() || !file.isFile || file.length() <= 0L || chunkSize <= 0 || maxBytes <= 0L) return 0L
        var total = 0L
        val buf = ByteArray(chunkSize.coerceAtLeast(64))
        return runCatching {
            file.inputStream().use { input ->
                while (total < maxBytes) {
                    val toRead = minOf(buf.size.toLong(), maxBytes - total).toInt()
                    val n = input.read(buf, 0, toRead)
                    if (n <= 0) break
                    val slice = if (n == buf.size) buf.copyOf() else buf.copyOfRange(0, n)
                    onChunk(slice)
                    total += n
                }
            }
            total
        }.getOrDefault(total)
    }
}

class IqReplayController : BaseBatchCController("ui_playlist", "IQ Replay / Playlist", ToolCategory.Capture) {
    private val _items = MutableStateFlow<List<PlaylistReplayItem>>(emptyList())
    val items: StateFlow<List<PlaylistReplayItem>> = _items.asStateFlow()

    private val _status = MutableStateFlow("Idle")
    val status: StateFlow<String> = _status.asStateFlow()

    private val _bytesFed = MutableStateFlow(0L)
    val bytesFed: StateFlow<Long> = _bytesFed.asStateFlow()

    private val _demodMode = MutableStateFlow(AudioDemodMode.NFM)
    val demodMode: StateFlow<AudioDemodMode> = _demodMode.asStateFlow()

    private val player = OfflineIqAudioPlayer()

    fun setItems(list: List<PlaylistReplayItem>) {
        _items.value = list
    }

    fun setDemodMode(mode: AudioDemodMode) {
        _demodMode.value = mode
    }

    fun recordReplayBytes(bytes: Long, targetLabel: String) {
        _bytesFed.value += bytes
        _status.value = "Fed $bytes B -> $targetLabel"
    }

    fun startAudioReplay(
        file: File,
        sampleRateHz: Int,
        targetLabel: String,
        onChunk: (ByteArray) -> Unit,
    ) {
        val fmt = if (file.extension.equals("C16", true)) {
            com.halfclub.rf.core.model.CaptureFormat.C16
        } else {
            com.halfclub.rf.core.model.CaptureFormat.CS8
        }
        _running.value = true
        _status.value = "Playing ${file.name} (${_demodMode.value.label}) -> $targetLabel"
        player.start(
            file = file,
            format = fmt,
            mode = _demodMode.value,
            inputRateHz = sampleRateHz,
            onChunk = onChunk,
            onProgress = { total -> _bytesFed.value = total },
            onStopped = {
                _running.value = false
                _status.value = "Stopped (${file.name})"
            },
        )
    }

    override fun stop() {
        player.stop()
        super.stop()
        _status.value = "Stopped"
    }

    fun reset() {
        stop()
        _bytesFed.value = 0L
        _status.value = "Idle"
    }
}

// ---------------------------------------------------------------------------
// 2. ui_looking_glass_app — HackRF 20 MS/s Wideband Sweep
// ---------------------------------------------------------------------------

data class SweepSegment(val centerFreqHz: Long, val spanHz: Long)

data class SweepSnapshot(
    val startHz: Long,
    val stopHz: Long,
    val binsDb: FloatArray,
    val peakFreqHz: Long,
    val peakDb: Float,
    val segments: Int,
)

object LookingGlassEngine {
    fun planSegments(startHz: Long, stopHz: Long, bandwidthHz: Long = 20_000_000L): List<SweepSegment> {
        if (stopHz <= startHz || bandwidthHz <= 0L) return emptyList()
        val out = ArrayList<SweepSegment>()
        var cursor = startHz
        while (cursor < stopHz) {
            val end = minOf(cursor + bandwidthHz, stopHz)
            out.add(SweepSegment(centerFreqHz = (cursor + end) / 2L, spanHz = end - cursor))
            cursor += bandwidthHz
        }
        return out
    }

    fun stitch(startHz: Long, stopHz: Long, segmentSpectra: List<FloatArray>): SweepSnapshot {
        val total = segmentSpectra.sumOf { it.size }
        if (total == 0) return SweepSnapshot(startHz, stopHz, FloatArray(0), startHz, -120f, 0)
        val merged = FloatArray(total)
        var pos = 0
        var peakIdx = 0
        var peakVal = -200f
        for (seg in segmentSpectra) {
            for (v in seg) {
                merged[pos] = v
                if (v > peakVal) {
                    peakVal = v
                    peakIdx = pos
                }
                pos++
            }
        }
        val peakFreq = startHz + ((peakIdx.toDouble() / total) * (stopHz - startHz)).toLong()
        return SweepSnapshot(startHz, stopHz, merged, peakFreq, peakVal, segmentSpectra.size)
    }
}

class LookingGlassController : BaseBatchCController("ui_looking_glass_app", "Looking Glass", ToolCategory.Spectrum) {
    private val _startMhz = MutableStateFlow(80)
    val startMhz: StateFlow<Int> = _startMhz.asStateFlow()

    private val _stopMhz = MutableStateFlow(500)
    val stopMhz: StateFlow<Int> = _stopMhz.asStateFlow()

    private val _snapshot = MutableStateFlow<SweepSnapshot?>(null)
    val snapshot: StateFlow<SweepSnapshot?> = _snapshot.asStateFlow()

    fun setRange(startMhz: Int, stopMhz: Int) {
        val s = startMhz.coerceIn(1, 5990)
        val e = stopMhz.coerceIn(s + 1, 6000)
        _startMhz.value = s
        _stopMhz.value = e
    }

    fun runSyntheticSweep() {
        val startHz = _startMhz.value * 1_000_000L
        val stopHz = _stopMhz.value * 1_000_000L
        val segs = LookingGlassEngine.planSegments(startHz, stopHz)
        val spectra = segs.mapIndexed { idx, _ ->
            FloatArray(8) { b ->
                val base = -92f + ((idx * 7 + b * 3) % 9)
                if ((idx * 8 + b) == (segs.size * 4)) base + 38f else base
            }
        }
        _snapshot.value = LookingGlassEngine.stitch(startHz, stopHz, spectra)
    }
}

// ---------------------------------------------------------------------------
// 3. ui_recon — Band Recon + Auto-Record
// ---------------------------------------------------------------------------

data class ReconHit(
    val timestampMs: Long,
    val freqHz: Long,
    val rssiDb: Float,
    val description: String,
    val autoRecorded: Boolean = false,
)

object BandReconEngine {
    /** Evaluates whether a sample meets squelch and returns a hit record. */
    fun evaluate(freqHz: Long, rssiDb: Float, squelchDb: Float, label: String, autoRecord: Boolean, nowMs: Long = System.currentTimeMillis()): ReconHit? {
        if (rssiDb < squelchDb) return null
        return ReconHit(nowMs, freqHz, rssiDb, label.ifBlank { "Active signal" }, autoRecord)
    }

    fun expandFreqman(entries: List<FreqmanEntry>, defaultStepHz: Long = 25_000L, maxPerRange: Int = 64): List<Long> {
        val out = ArrayList<Long>()
        for (e in entries) {
            if (e.frequencyB > e.frequencyA && e.frequencyA > 0L) {
                val step = e.step?.toLongOrNull()?.coerceAtLeast(1_000L) ?: defaultStepHz
                var f = e.frequencyA
                var count = 0
                while (f <= e.frequencyB && count < maxPerRange) {
                    out.add(f)
                    f += step
                    count++
                }
            } else if (e.frequencyA > 0L) {
                out.add(e.frequencyA)
            }
        }
        return out
    }
}

class ReconController : BaseBatchCController("ui_recon", "Recon / Search", ToolCategory.Spectrum) {
    private val _squelchDb = MutableStateFlow(-70f)
    val squelchDb: StateFlow<Float> = _squelchDb.asStateFlow()

    private val _autoRecord = MutableStateFlow(true)
    val autoRecord: StateFlow<Boolean> = _autoRecord.asStateFlow()

    private val _hits = MutableStateFlow<List<ReconHit>>(emptyList())
    val hits: StateFlow<List<ReconHit>> = _hits.asStateFlow()

    fun setSquelch(db: Float) { _squelchDb.value = db.coerceIn(-120f, -10f) }
    fun setAutoRecord(v: Boolean) { _autoRecord.value = v }

    fun feedSample(freqHz: Long, rssiDb: Float, label: String = ""): ReconHit? {
        val hit = BandReconEngine.evaluate(freqHz, rssiDb, _squelchDb.value, label, _autoRecord.value)
        if (hit != null) {
            _hits.value = (listOf(hit) + _hits.value).take(200)
        }
        return hit
    }

    fun clearHits() { _hits.value = emptyList() }
}

// ---------------------------------------------------------------------------
// 4. ui_search — Peak-Triggered Band Search
// ---------------------------------------------------------------------------

data class SearchPeak(val freqHz: Long, val powerDb: Float, val snrDb: Float, val timestampMs: Long)

object BandSearchEngine {
    /** Detects bins exceeding noise floor + [minSnrDb], deduplicating adjacent peaks within [guardBins]. */
    fun findPeaks(
        spectrumDb: FloatArray,
        centerFreqHz: Long,
        sampleRateHz: Long,
        minSnrDb: Float = 15f,
        guardBins: Int = 4,
        nowMs: Long = System.currentTimeMillis(),
    ): List<SearchPeak> {
        if (spectrumDb.isEmpty()) return emptyList()
        val sorted = spectrumDb.sorted()
        val floor = sorted[sorted.size / 2]
        val candidates = ArrayList<Pair<Int, Float>>()
        for (i in spectrumDb.indices) {
            if (spectrumDb[i] - floor >= minSnrDb) {
                candidates.add(i to spectrumDb[i])
            }
        }
        val picked = ArrayList<SearchPeak>()
        for ((idx, pwr) in candidates.sortedByDescending { it.second }) {
            val freq = centerFreqHz + (((idx - spectrumDb.size / 2).toDouble() / spectrumDb.size) * sampleRateHz).toLong()
            val tooClose = picked.any { existing ->
                abs(existing.freqHz - freq) <= (guardBins.toDouble() / spectrumDb.size) * sampleRateHz
            }
            if (!tooClose) {
                picked.add(SearchPeak(freq, pwr, pwr - floor, nowMs))
            }
        }
        return picked
    }
}

class SearchController : BaseBatchCController("ui_search", "Band Search", ToolCategory.Spectrum) {
    private val _minSnrDb = MutableStateFlow(15f)
    val minSnrDb: StateFlow<Float> = _minSnrDb.asStateFlow()

    private val _peaks = MutableStateFlow<List<SearchPeak>>(emptyList())
    val peaks: StateFlow<List<SearchPeak>> = _peaks.asStateFlow()

    fun setMinSnr(db: Float) { _minSnrDb.value = db.coerceIn(3f, 60f) }

    fun scanSpectrum(spectrumDb: FloatArray, centerFreqHz: Long, sampleRateHz: Long): List<SearchPeak> {
        val found = BandSearchEngine.findPeaks(spectrumDb, centerFreqHz, sampleRateHz, _minSnrDb.value)
        if (found.isNotEmpty()) {
            _peaks.value = (found + _peaks.value).take(100)
        }
        return found
    }

    fun clear() { _peaks.value = emptyList() }
}

// ---------------------------------------------------------------------------
// 5. scanner — Bookmark Priority Scanner
// ---------------------------------------------------------------------------

data class ScanChannel(
    val freqHz: Long,
    val label: String,
    val priority: Boolean = false,
    val lockedOut: Boolean = false,
)

object ChannelScannerEngine {
    fun nextChannelIndex(channels: List<ScanChannel>, currentIndex: Int): Int? {
        if (channels.isEmpty()) return null
        val n = channels.size
        for (offset in 1..n) {
            val idx = ((currentIndex + offset) % n + n) % n
            if (!channels[idx].lockedOut) return idx
        }
        return null
    }

    fun selectActiveOrPriority(channels: List<ScanChannel>, rssiByFreq: Map<Long, Float>, squelchDb: Float): ScanChannel? {
        val unlocked = channels.filter { !it.lockedOut }
        val activePriority = unlocked.firstOrNull { it.priority && (rssiByFreq[it.freqHz] ?: -150f) >= squelchDb }
        if (activePriority != null) return activePriority
        return unlocked.firstOrNull { (rssiByFreq[it.freqHz] ?: -150f) >= squelchDb }
    }
}

class ScannerController : BaseBatchCController("scanner", "Channel Scanner", ToolCategory.Spectrum) {
    private val _channels = MutableStateFlow<List<ScanChannel>>(emptyList())
    val channels: StateFlow<List<ScanChannel>> = _channels.asStateFlow()

    private val _currentIndex = MutableStateFlow(0)
    val currentIndex: StateFlow<Int> = _currentIndex.asStateFlow()

    private val _squelchDb = MutableStateFlow(-68f)
    val squelchDb: StateFlow<Float> = _squelchDb.asStateFlow()

    fun setChannels(list: List<ScanChannel>) { _channels.value = list }
    fun setSquelch(db: Float) { _squelchDb.value = db.coerceIn(-120f, -10f) }

    fun toggleLockout(freqHz: Long) {
        _channels.value = _channels.value.map {
            if (it.freqHz == freqHz) it.copy(lockedOut = !it.lockedOut) else it
        }
    }

    fun togglePriority(freqHz: Long) {
        _channels.value = _channels.value.map {
            if (it.freqHz == freqHz) it.copy(priority = !it.priority) else it
        }
    }

    fun step(): ScanChannel? {
        val next = ChannelScannerEngine.nextChannelIndex(_channels.value, _currentIndex.value) ?: return null
        _currentIndex.value = next
        return _channels.value[next]
    }
}

// ---------------------------------------------------------------------------
// 6 & 7. signal_hunter & foxhunt — RSSI/Bearing Hunter & Foxhunt Tracker
// ---------------------------------------------------------------------------

data class BearingSample(val headingDeg: Double, val rssiDb: Float, val timestampMs: Long = System.currentTimeMillis())

object SignalHunterEngine {
    fun rollingAverage(values: List<Float>): Float = if (values.isEmpty()) -120f else values.average().toFloat()

    /** Estimates peak bearing direction using RSSI-weighted circular mean. */
    fun estimateBearingDeg(samples: List<BearingSample>): Double? {
        if (samples.isEmpty()) return null
        val minRssi = samples.minOf { it.rssiDb }
        var sumSin = 0.0
        var sumCos = 0.0
        for (s in samples) {
            val w = (s.rssiDb - minRssi + 1.0).coerceAtLeast(0.1)
            val rad = Math.toRadians(s.headingDeg)
            sumSin += sin(rad) * w
            sumCos += cos(rad) * w
        }
        if (abs(sumSin) < 1e-9 && abs(sumCos) < 1e-9) return null
        var deg = Math.toDegrees(atan2(sumSin, sumCos))
        while (deg < 0.0) deg += 360.0
        return deg
    }

    /** Maps RSSI (-110..-20 dBm) to Geiger click interval in milliseconds (1000..80 ms). */
    fun geigerIntervalMs(rssiDb: Float): Long {
        val norm = ((rssiDb + 110f) / 90f).coerceIn(0f, 1f)
        return (1000f - norm * 920f).toLong()
    }
}

class SignalHunterController : BaseBatchCController("signal_hunter", "Signal Hunter", ToolCategory.Spectrum) {
    private val _samples = MutableStateFlow<List<BearingSample>>(emptyList())
    val samples: StateFlow<List<BearingSample>> = _samples.asStateFlow()

    private val _peakRssi = MutableStateFlow(-120f)
    val peakRssi: StateFlow<Float> = _peakRssi.asStateFlow()

    fun addSample(headingDeg: Double, rssiDb: Float) {
        val s = BearingSample(((headingDeg % 360.0) + 360.0) % 360.0, rssiDb)
        _samples.value = (_samples.value + s).takeLast(120)
        if (rssiDb > _peakRssi.value) _peakRssi.value = rssiDb
    }

    fun estimatedBearing(): Double? = SignalHunterEngine.estimateBearingDeg(_samples.value)
    fun clear() { _samples.value = emptyList(); _peakRssi.value = -120f }
}

class FoxhuntController : BaseBatchCController("foxhunt", "Foxhunt Tracker", ToolCategory.Spectrum) {
    private val _currentRssi = MutableStateFlow(-90f)
    val currentRssi: StateFlow<Float> = _currentRssi.asStateFlow()

    private val _bearings = MutableStateFlow<List<BearingSample>>(emptyList())
    val bearings: StateFlow<List<BearingSample>> = _bearings.asStateFlow()

    fun updateRssi(db: Float) { _currentRssi.value = db.coerceIn(-130f, 0f) }

    fun logBearing(headingDeg: Double) {
        _bearings.value = (listOf(BearingSample(headingDeg, _currentRssi.value)) + _bearings.value).take(60)
    }

    fun clear() { _bearings.value = emptyList() }
}

// ---------------------------------------------------------------------------
// 8. detector_rx — RF Energy / Bug Detector
// ---------------------------------------------------------------------------

enum class DetectorLevel(val label: String) {
    Quiet("QUIET"),
    Elevated("ELEVATED"),
    Strong("STRONG"),
    Alert("ALERT"),
}

data class DetectorEvent(val timestampMs: Long, val deltaDb: Float, val peakDb: Float, val level: DetectorLevel)

object RfDetectorEngine {
    fun classify(peakDb: Float, baselineDb: Float): DetectorLevel {
        val delta = peakDb - baselineDb
        return when {
            delta >= 28f -> DetectorLevel.Alert
            delta >= 18f -> DetectorLevel.Strong
            delta >= 10f -> DetectorLevel.Elevated
            else -> DetectorLevel.Quiet
        }
    }
}

class DetectorController : BaseBatchCController("detector_rx", "RF Detector", ToolCategory.Spectrum) {
    private val _baselineDb = MutableStateFlow(-90f)
    val baselineDb: StateFlow<Float> = _baselineDb.asStateFlow()

    private val _events = MutableStateFlow<List<DetectorEvent>>(emptyList())
    val events: StateFlow<List<DetectorEvent>> = _events.asStateFlow()

    private val _currentLevel = MutableStateFlow(DetectorLevel.Quiet)
    val currentLevel: StateFlow<DetectorLevel> = _currentLevel.asStateFlow()

    fun calibrate(floorDb: Float) { _baselineDb.value = floorDb }

    fun evaluatePeak(peakDb: Float) {
        val lvl = RfDetectorEngine.classify(peakDb, _baselineDb.value)
        _currentLevel.value = lvl
        if (lvl != DetectorLevel.Quiet) {
            _events.value = (listOf(DetectorEvent(System.currentTimeMillis(), peakDb - _baselineDb.value, peakDb, lvl)) + _events.value).take(100)
        }
    }

    fun clear() { _events.value = emptyList(); _currentLevel.value = DetectorLevel.Quiet }
}

// ---------------------------------------------------------------------------
// 9. time_sink — Real-time I/Q Oscilloscope & Stats
// ---------------------------------------------------------------------------

data class IqStats(
    val sampleCount: Int,
    val meanI: Float,
    val meanQ: Float,
    val rms: Float,
    val peak: Float,
    val crestFactorDb: Float,
    val iTrace: FloatArray,
    val qTrace: FloatArray,
)

object TimeSinkEngine {
    fun analyzeCs8(bytes: ByteArray, maxPoints: Int = 128): IqStats {
        val pairs = bytes.size / 2
        if (pairs == 0) return IqStats(0, 0f, 0f, 0f, 0f, 0f, FloatArray(0), FloatArray(0))
        var sumI = 0.0
        var sumQ = 0.0
        var sumSq = 0.0
        var peak = 0f
        for (n in 0 until pairs) {
            val iv = bytes[2 * n].toFloat() / 128f
            val qv = bytes[2 * n + 1].toFloat() / 128f
            sumI += iv
            sumQ += qv
            val mag2 = iv * iv + qv * qv
            sumSq += mag2
            val mag = sqrt(mag2.toDouble()).toFloat()
            if (mag > peak) peak = mag
        }
        val rms = sqrt(sumSq / pairs).toFloat()
        val crestDb = if (rms > 1e-6f && peak > 1e-6f) (20.0 * log10((peak / rms).toDouble())).toFloat() else 0f
        val stride = maxOf(1, pairs / maxPoints)
        val outLen = minOf(maxPoints, (pairs + stride - 1) / stride)
        val iTrace = FloatArray(outLen)
        val qTrace = FloatArray(outLen)
        for (k in 0 until outLen) {
            val src = minOf(pairs - 1, k * stride)
            iTrace[k] = bytes[2 * src].toFloat() / 128f
            qTrace[k] = bytes[2 * src + 1].toFloat() / 128f
        }
        return IqStats(pairs, (sumI / pairs).toFloat(), (sumQ / pairs).toFloat(), rms, peak, crestDb, iTrace, qTrace)
    }

    fun generateDemoCs8(pairs: Int = 256): ByteArray {
        val out = ByteArray(pairs * 2)
        for (n in 0 until pairs) {
            val phase = 2.0 * PI * 7.0 * n / pairs
            out[2 * n] = (cos(phase) * 90.0).toInt().toByte()
            out[2 * n + 1] = (sin(phase) * 90.0).toInt().toByte()
        }
        return out
    }
}

class TimeSinkController : BaseBatchCController("time_sink", "IQ Time Sink", ToolCategory.Utilities) {
    private val _stats = MutableStateFlow(TimeSinkEngine.analyzeCs8(TimeSinkEngine.generateDemoCs8()))
    val stats: StateFlow<IqStats> = _stats.asStateFlow()

    fun ingestCs8(bytes: ByteArray) { _stats.value = TimeSinkEngine.analyzeCs8(bytes) }
    fun loadDemo() { _stats.value = TimeSinkEngine.analyzeCs8(TimeSinkEngine.generateDemoCs8()) }
}

// ---------------------------------------------------------------------------
// 10. hopper — Frequency Hopper Monitor
// ---------------------------------------------------------------------------

data class HopEvent(val freqHz: Long, val timestampMs: Long, val rssiDb: Float)

data class HopperSummary(
    val hopCount: Int,
    val uniqueChannels: Int,
    val hopsPerSec: Double,
    val occupancy: Map<Long, Int>,
)

object FreqHopperEngine {
    fun summarize(events: List<HopEvent>): HopperSummary {
        if (events.isEmpty()) return HopperSummary(0, 0, 0.0, emptyMap())
        val occ = LinkedHashMap<Long, Int>()
        for (e in events) occ[e.freqHz] = (occ[e.freqHz] ?: 0) + 1
        val spanMs = (events.maxOf { it.timestampMs } - events.minOf { it.timestampMs }).coerceAtLeast(1L)
        val rate = if (events.size < 2) 0.0 else (events.size - 1) * 1000.0 / spanMs
        return HopperSummary(events.size, occ.size, rate, occ)
    }
}

class HopperController : BaseBatchCController("hopper", "Freq Hopper Monitor", ToolCategory.Spectrum) {
    private val _events = MutableStateFlow<List<HopEvent>>(emptyList())
    val events: StateFlow<List<HopEvent>> = _events.asStateFlow()

    fun recordHop(freqHz: Long, rssiDb: Float, nowMs: Long = System.currentTimeMillis()) {
        _events.value = (_events.value + HopEvent(freqHz, nowMs, rssiDb)).takeLast(300)
    }

    fun summary(): HopperSummary = FreqHopperEngine.summarize(_events.value)
    fun clear() { _events.value = emptyList() }
}

// ---------------------------------------------------------------------------
// 11. wardrivemap — Offline Wardrive Log + WiGLE CSV v1.4
// ---------------------------------------------------------------------------

data class WardrivePoint(
    val bssidOrId: String,
    val ssid: String,
    val authMode: String,
    val channel: Int,
    val rssiDbm: Int,
    val lat: Double,
    val lon: Double,
    val type: String = "WIFI",
    val firstSeen: String = "",
)

object WardriveEngine {
    private const val WIGLE_HEADER = "WigleWifi-1.4,appRelease=HalfClubRF,model=Android,release=14,device=SDR,display=UI,board=ARM,brand=HalfClub"
    private const val WIGLE_COLS = "MAC,SSID,AuthMode,FirstSeen,Channel,RSSI,CurrentLatitude,CurrentLongitude,AltitudeMeters,AccuracyMeters,Type"

    fun exportWigleCsv(points: List<WardrivePoint>): String = buildString {
        appendLine(WIGLE_HEADER)
        appendLine(WIGLE_COLS)
        for (p in points) {
            val safeSsid = p.ssid.replace(",", " ")
            appendLine("${p.bssidOrId},$safeSsid,${p.authMode},${p.firstSeen},${p.channel},${p.rssiDbm},${p.lat},${p.lon},0,5,${p.type}")
        }
    }

    fun parseWigleCsv(csv: String): List<WardrivePoint> =
        csv.lineSequence()
            .dropWhile { it.startsWith("WigleWifi-") || it.startsWith("MAC,") || it.isBlank() }
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                val c = line.split(',')
                if (c.size < 11) return@mapNotNull null
                WardrivePoint(
                    bssidOrId = c[0].trim(),
                    ssid = c[1].trim(),
                    authMode = c[2].trim(),
                    firstSeen = c[3].trim(),
                    channel = c[4].trim().toIntOrNull() ?: 0,
                    rssiDbm = c[5].trim().toIntOrNull() ?: -90,
                    lat = c[6].trim().toDoubleOrNull() ?: 0.0,
                    lon = c[7].trim().toDoubleOrNull() ?: 0.0,
                    type = c[10].trim().ifEmpty { "WIFI" },
                )
            }
            .toList()
}

class WardriveController : BaseBatchCController("wardrivemap", "Wardrive Map", ToolCategory.Utilities) {
    private val _points = MutableStateFlow<List<WardrivePoint>>(emptyList())
    val points: StateFlow<List<WardrivePoint>> = _points.asStateFlow()

    fun addPoint(p: WardrivePoint) {
        _points.value = (listOf(p) + _points.value).take(500)
    }

    fun importCsv(csv: String): Int {
        val parsed = WardriveEngine.parseWigleCsv(csv)
        if (parsed.isNotEmpty()) _points.value = parsed
        return parsed.size
    }

    fun exportCsv(): String = WardriveEngine.exportWigleCsv(_points.value)
    fun clear() { _points.value = emptyList() }
}

// ---------------------------------------------------------------------------
// 12. remote — LAN/USB Control Bridge Command Router
// ---------------------------------------------------------------------------

sealed class RemoteCommand {
    data class SetFreq(val freqHz: Long) : RemoteCommand()
    data class SetSampleRate(val sampleRateHz: Int) : RemoteCommand()
    data object Status : RemoteCommand()
    data object StopAll : RemoteCommand()
    data object GetPeak : RemoteCommand()
    data class Invalid(val raw: String) : RemoteCommand()
}

object RemoteBridgeEngine {
    fun parseCommand(line: String): RemoteCommand {
        val parts = line.trim().split(Regex("\\s+"))
        val verb = parts.getOrNull(0)?.uppercase().orEmpty()
        return when (verb) {
            "FREQ" -> parts.getOrNull(1)?.toLongOrNull()?.let { RemoteCommand.SetFreq(it) } ?: RemoteCommand.Invalid(line)
            "SR" -> parts.getOrNull(1)?.toIntOrNull()?.let { RemoteCommand.SetSampleRate(it) } ?: RemoteCommand.Invalid(line)
            "STATUS" -> RemoteCommand.Status
            "STOP" -> RemoteCommand.StopAll
            "GET_PEAK" -> RemoteCommand.GetPeak
            else -> RemoteCommand.Invalid(line)
        }
    }
}

class RemoteController : BaseBatchCController("remote", "Remote Control Bridge", ToolCategory.Utilities) {
    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log.asStateFlow()

    fun appendLog(entry: String) {
        _log.value = (listOf(entry) + _log.value).take(100)
    }

    fun clearLog() { _log.value = emptyList() }
}

/** Instantiates all 12 Batch C controllers in deterministic order. */
fun allBatchCControllers(): List<BaseBatchCController> = listOf(
    IqReplayController(),
    LookingGlassController(),
    ReconController(),
    SearchController(),
    ScannerController(),
    SignalHunterController(),
    FoxhuntController(),
    DetectorController(),
    TimeSinkController(),
    HopperController(),
    WardriveController(),
    RemoteController(),
)
