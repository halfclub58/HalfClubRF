package com.halfclub.rf.apps.utilities

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halfclub.rf.core.registry.SdrToolController
import com.halfclub.rf.core.registry.ToolCategory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.PI
import kotlin.math.sin

private fun makeMonoPcmTrack(sampleRate: Int = 24000): AudioTrack? = runCatching {
    AudioTrack.Builder()
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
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
        .setBufferSizeInBytes(sampleRate * 2)
        .build()
}.getOrNull()

/** Typed controller for clean shutdown of audio tone/metronome/morse generators via ToolRegistry. */
class ToneGeneratorController(
    override val toolId: String,
    override val displayName: String,
) : SdrToolController {
    override val category = ToolCategory.Utilities
    private val _running = MutableStateFlow(false)
    override val isRunning: StateFlow<Boolean> = _running.asStateFlow()
    private val generation = java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile private var worker: Thread? = null

    fun startTone(freqHz: Float, waveform: String, amplitude: Float) {
        stop()
        val myGen = generation.incrementAndGet()
        _running.value = true
        worker = Thread({
            val sr = 24000
            val track = makeMonoPcmTrack(sr) ?: run {
                if (generation.get() == myGen) _running.value = false
                return@Thread
            }
            val buf = ShortArray(1024)
            var phase = 0.0
            val step = 2.0 * PI * freqHz / sr
            track.play()
            try {
                while (_running.value && generation.get() == myGen) {
                    for (i in buf.indices) {
                        val s = when (waveform) {
                            "Square" -> if (sin(phase) >= 0.0) 1.0 else -1.0
                            "Triangle" -> (2.0 / PI) * kotlin.math.asin(sin(phase))
                            else -> sin(phase)
                        }
                        buf[i] = (s * amplitude * 24000.0).toInt().toShort()
                        phase += step
                        if (phase > 2.0 * PI) phase -= 2.0 * PI
                    }
                    track.write(buf, 0, buf.size)
                }
            } finally {
                runCatching { track.stop(); track.release() }
            }
        }, "halfclubrf-$toolId").apply { start() }
    }

    fun startMetronome(bpm: Int, beatsPerBar: Int, onBeat: (Int) -> Unit) {
        stop()
        val myGen = generation.incrementAndGet()
        _running.value = true
        worker = Thread({
            val sr = 24000
            val track = makeMonoPcmTrack(sr)
            val intervalMs = (60_000L / bpm.coerceIn(40, 240)).coerceAtLeast(150L)
            val clickLen = sr / 25
            val hi = ShortArray(clickLen) { i -> (sin(2.0 * PI * 1200.0 * i / sr) * (1.0 - i.toDouble() / clickLen) * 20000).toInt().toShort() }
            val lo = ShortArray(clickLen) { i -> (sin(2.0 * PI * 800.0 * i / sr) * (1.0 - i.toDouble() / clickLen) * 16000).toInt().toShort() }
            track?.play()
            var beat = 0
            try {
                while (_running.value && generation.get() == myGen) {
                    onBeat(beat % beatsPerBar)
                    val tone = if (beat % beatsPerBar == 0) hi else lo
                    track?.write(tone, 0, tone.size)
                    beat++
                    Thread.sleep(intervalMs)
                }
            } catch (_: InterruptedException) {
            } finally {
                runCatching { track?.stop(); track?.release() }
            }
        }, "halfclubrf-$toolId").apply { start() }
    }

    fun playMorse(morse: String, wpm: Int, toneHz: Double = 700.0) {
        stop()
        val myGen = generation.incrementAndGet()
        _running.value = true
        worker = Thread({
            val sr = 24000
            val dit = MorseCodec.ditMs(wpm)
            val track = makeMonoPcmTrack(sr)
            track?.play()
            fun writeTone(ms: Long, on: Boolean) {
                val n = (sr * ms / 1000L).toInt().coerceAtLeast(1)
                val buf = ShortArray(n) { i ->
                    if (!on) 0 else (sin(2.0 * PI * toneHz * i / sr) * 18000.0).toInt().toShort()
                }
                track?.write(buf, 0, buf.size)
            }
            try {
                for (ch in morse) {
                    if (!_running.value || generation.get() != myGen) break
                    when (ch) {
                        '.' -> { writeTone(dit, true); writeTone(dit, false) }
                        '-' -> { writeTone(dit * 3, true); writeTone(dit, false) }
                        ' ' -> writeTone(dit * 2, false)
                        '/' -> writeTone(dit * 4, false)
                    }
                }
            } finally {
                if (generation.get() == myGen) _running.value = false
                runCatching { track?.stop(); track?.release() }
            }
        }, "halfclubrf-$toolId").apply { start() }
    }

    override fun stop() {
        generation.incrementAndGet()
        _running.value = false
        val old = worker
        worker = null
        if (old != null && old !== Thread.currentThread()) {
            old.interrupt()
            runCatching { old.join(250L) }
        }
    }
}

@Composable
fun AudioTestScreen(controller: ToneGeneratorController) {
    val running by controller.isRunning.collectAsStateWithLifecycle()
    var freq by remember { mutableFloatStateOf(1000f) }
    var amp by remember { mutableFloatStateOf(0.5f) }
    var wave by remember { mutableStateOf("Sine") }
    DisposableEffect(Unit) { onDispose { controller.stop() } }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Frequency: ${freq.toInt()} Hz · Waveform: $wave", style = MaterialTheme.typography.labelMedium)
        Slider(value = freq, onValueChange = { freq = it }, valueRange = 100f..8000f)
        Text("Amplitude: ${(amp * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
        Slider(value = amp, onValueChange = { amp = it }, valueRange = 0.05f..1f)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Sine", "Square", "Triangle").forEach { w ->
                FilterChip(selected = wave == w, onClick = { wave = w }, label = { Text(w) })
            }
        }
        Button(onClick = { if (running) controller.stop() else controller.startTone(freq, wave, amp) }) {
            Text(if (running) "Stop Tone" else "Start Tone")
        }
    }
}

@Composable
fun MetronomeScreen(controller: ToneGeneratorController) {
    val running by controller.isRunning.collectAsStateWithLifecycle()
    var bpm by remember { mutableIntStateOf(120) }
    var currentBeat by remember { mutableIntStateOf(-1) }
    val cs = MaterialTheme.colorScheme
    DisposableEffect(Unit) { onDispose { controller.stop() } }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("$bpm BPM", style = MaterialTheme.typography.headlineSmall, color = cs.primary)
        Slider(value = bpm.toFloat(), onValueChange = { bpm = it.toInt() }, valueRange = 40f..240f)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            (0..3).forEach { b ->
                val active = running && currentBeat == b
                Card(
                    colors = CardDefaults.cardColors(containerColor = if (active) cs.primary else cs.surfaceContainer),
                    modifier = Modifier.weight(1f).height(44.dp),
                ) {}
            }
        }
        Button(onClick = { if (running) controller.stop() else controller.startMetronome(bpm, 4) { currentBeat = it } }) {
            Text(if (running) "Stop Metronome" else "Start Metronome")
        }
    }
}

@Composable
fun MorsePracticeScreen(controller: ToneGeneratorController) {
    val running by controller.isRunning.collectAsStateWithLifecycle()
    var input by remember { mutableStateOf("CQ DE HALFCLUB K") }
    var wpm by remember { mutableIntStateOf(15) }
    val encoded = remember(input) { MorseCodec.encode(input) }
    val cs = MaterialTheme.colorScheme
    DisposableEffect(Unit) { onDispose { controller.stop() } }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = input, onValueChange = { input = it }, label = { Text("Text to practice") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Text(encoded, fontFamily = FontFamily.Monospace, color = cs.primary)
        Text("Speed: $wpm WPM (dit = ${MorseCodec.ditMs(wpm)} ms)", style = MaterialTheme.typography.labelMedium)
        Slider(value = wpm.toFloat(), onValueChange = { wpm = it.toInt() }, valueRange = 5f..40f)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { if (running) controller.stop() else controller.playMorse(encoded, wpm) }) {
                Text(if (running) "Stop CW" else "Play CW")
            }
            OutlinedButton(onClick = { input = listOf("W1AW", "K7TEST", "VU2RF", "QSO 73", "SOS").random() }) {
                Text("Random Drill")
            }
        }
    }
}

@Composable
fun EqScreen() {
    val cs = MaterialTheme.colorScheme
    val gains = remember { mutableStateListOf(0f, 0f, 0f, 0f, 0f) }
    val curve = EqEngine.generateCurve(gains.toList(), 64)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            EqEngine.Presets.forEach { (name, vals) ->
                FilterChip(
                    selected = gains.toList() == vals,
                    onClick = { vals.forEachIndexed { i, v -> gains[i] = v } },
                    label = { Text(name) },
                )
            }
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
                .background(cs.surfaceContainerLowest, RoundedCornerShape(10.dp))
                .padding(8.dp),
        ) {
            val mid = size.height / 2f
            drawLine(cs.outlineVariant, Offset(0f, mid), Offset(size.width, mid), 1f)
            val path = Path()
            curve.forEachIndexed { i, db ->
                val x = size.width * i / (curve.size - 1).coerceAtLeast(1)
                val y = mid - (db / 18f) * (size.height * 0.45f)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color = cs.primary, style = Stroke(width = 3f))
        }
        EqEngine.BandsHz.forEachIndexed { idx, hz ->
            Text("${hz.toInt()} Hz: ${"%.1f".format(gains[idx])} dB", style = MaterialTheme.typography.labelSmall)
            Slider(value = gains[idx], onValueChange = { gains[idx] = it }, valueRange = -12f..12f)
        }
    }
}
