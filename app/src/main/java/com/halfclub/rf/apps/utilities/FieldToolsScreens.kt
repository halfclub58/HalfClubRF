package com.halfclub.rf.apps.utilities

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.io.File
import java.time.LocalDate
import kotlin.math.atan2
import kotlin.math.sqrt

@Composable
fun PasswordGenScreen() {
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    var length by remember { mutableIntStateOf(20) }
    var upper by remember { mutableStateOf(true) }
    var digits by remember { mutableStateOf(true) }
    var symbols by remember { mutableStateOf(true) }
    var pwd by remember { mutableStateOf(PasswordGen.generate(20, true, true, true)) }
    val bits = PasswordGen.entropyBits(length, upper, digits, symbols)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLowest)) {
            Text(pwd, modifier = Modifier.fillMaxWidth().padding(14.dp), fontFamily = FontFamily.Monospace, color = cs.primary)
        }
        Text("Length: $length · Entropy: ${"%.0f".format(bits)} bits", style = MaterialTheme.typography.labelMedium)
        Slider(value = length.toFloat(), onValueChange = { length = it.toInt() }, valueRange = 8f..64f)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = upper, onClick = { upper = !upper }, label = { Text("A-Z") })
            FilterChip(selected = digits, onClick = { digits = !digits }, label = { Text("0-9") })
            FilterChip(selected = symbols, onClick = { symbols = !symbols }, label = { Text("!@#") })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { pwd = PasswordGen.generate(length, upper, digits, symbols) }) { Text("Generate") }
            OutlinedButton(onClick = { clipboard.setText(AnnotatedString(pwd)) }) { Text("Copy") }
        }
    }
}

@Composable
fun RfCalculatorScreen() {
    val cs = MaterialTheme.colorScheme
    var dbmText by remember { mutableStateOf("0") }
    var distKmText by remember { mutableStateOf("1.0") }
    var freqMhzText by remember { mutableStateOf("433.92") }
    var swrText by remember { mutableStateOf("1.5") }

    val dbm = dbmText.toDoubleOrNull() ?: 0.0
    val dist = distKmText.toDoubleOrNull() ?: 1.0
    val freq = freqMhzText.toDoubleOrNull() ?: 433.92
    val swr = swrText.toDoubleOrNull() ?: 1.5

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = dbmText, onValueChange = { dbmText = it }, label = { Text("Power (dBm)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
        Text("= ${"%.3f".format(RfCalculator.dbmToMw(dbm))} mW · ${"%.4f".format(RfCalculator.dbmToVrms50Ohm(dbm))} Vrms (50 Ω)", style = MaterialTheme.typography.labelMedium, color = cs.primary)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = distKmText, onValueChange = { distKmText = it }, label = { Text("Distance (km)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(value = freqMhzText, onValueChange = { freqMhzText = it }, label = { Text("Freq (MHz)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
        }
        Text("FSPL: ${"%.2f".format(RfCalculator.fsplDb(dist, freq))} dB", style = MaterialTheme.typography.labelMedium, color = cs.primary)

        OutlinedTextField(value = swrText, onValueChange = { swrText = it }, label = { Text("VSWR") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
        Text(
            "Γ = ${"%.3f".format(RfCalculator.swrToGamma(swr))} · Return Loss = ${"%.2f".format(RfCalculator.swrToReturnLossDb(swr))} dB · Mismatch Loss = ${"%.3f".format(RfCalculator.swrToMismatchLossDb(swr))} dB",
            style = MaterialTheme.typography.labelMedium,
            color = cs.primary,
        )
    }
}

@Composable
fun CalendarLogScreen(notesDir: File) {
    val cs = MaterialTheme.colorScheme
    var selectedDate by remember { mutableStateOf(LocalDate.now()) }
    val dir = remember(notesDir) { notesDir.apply { mkdirs() } }
    val logFile = remember(selectedDate) { File(dir, "log_$selectedDate.txt") }
    var text by remember(logFile) { mutableStateOf(if (logFile.exists()) logFile.readText() else "") }
    var status by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { selectedDate = selectedDate.minusDays(1) }) { Text("Prev") }
            Text(selectedDate.toString(), style = MaterialTheme.typography.titleMedium, color = cs.primary, modifier = Modifier.padding(top = 8.dp))
            OutlinedButton(onClick = { selectedDate = selectedDate.plusDays(1) }) { Text("Next") }
        }
        OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("Field session log ($selectedDate)") }, minLines = 5, modifier = Modifier.fillMaxWidth())
        Button(onClick = { logFile.writeText(text, Charsets.UTF_8); status = "Saved ${logFile.name}" }) { Text("Save Day Log") }
        status?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = cs.primary) }
    }
}

@Composable
fun StopwatchScreen() {
    val cs = MaterialTheme.colorScheme
    var state by remember { mutableStateOf(StopwatchState()) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(state.running) {
        while (state.running) {
            nowMs = System.currentTimeMillis()
            delay(50L)
        }
    }

    val elapsed = state.elapsedMs(nowMs)
    val mins = elapsed / 60_000L
    val secs = (elapsed % 60_000L) / 1000L
    val tenths = (elapsed % 1000L) / 100L

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("%02d:%02d.%d".format(mins, secs, tenths), style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace, color = cs.primary)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                val t = System.currentTimeMillis()
                nowMs = t
                state = if (state.running) state.pause(t) else state.start(t)
            }) { Text(if (state.running) "Pause" else "Start") }
            OutlinedButton(onClick = { val t = System.currentTimeMillis(); nowMs = t; state = state.lap(t) }) { Text("Lap") }
            OutlinedButton(onClick = { state = state.reset() }) { Text("Reset") }
        }
        state.lapsMs.forEachIndexed { idx, ms ->
            Text("Lap ${state.lapsMs.size - idx}: %02d:%02d.%d".format(ms / 60_000L, (ms % 60_000L) / 1000L, (ms % 1000L) / 100L), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
fun BubbleLevelScreen() {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var pitch by remember { mutableFloatStateOf(0f) }
    var roll by remember { mutableFloatStateOf(0f) }
    var available by remember { mutableStateOf(true) }

    DisposableEffect(context) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sm == null || accel == null) {
            available = false
            onDispose {}
        } else {
            val listener = object : SensorEventListener {
                override fun onSensorChanged(e: SensorEvent) {
                    val x = e.values[0]
                    val y = e.values[1]
                    val z = e.values[2]
                    pitch = Math.toDegrees(atan2(y.toDouble(), sqrt((x * x + z * z).toDouble()))).toFloat()
                    roll = Math.toDegrees(atan2(-x.toDouble(), z.toDouble())).toFloat()
                }
                override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
            }
            sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_UI)
            onDispose { sm.unregisterListener(listener) }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            if (available) "Pitch: ${"%.1f".format(pitch)}° · Roll: ${"%.1f".format(roll)}°"
            else "Accelerometer unavailable on this device (0.0° / 0.0°)",
            style = MaterialTheme.typography.labelMedium,
            color = cs.primary,
        )
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp)
                .background(cs.surfaceContainerLowest, RoundedCornerShape(14.dp)),
        ) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val r = size.minDimension * 0.4f
            drawCircle(cs.outlineVariant, radius = r, center = Offset(cx, cy), style = androidx.compose.ui.graphics.drawscope.Stroke(2f))
            drawCircle(cs.outlineVariant, radius = r * 0.25f, center = Offset(cx, cy), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5f))
            val bx = (cx + (roll / 45f).coerceIn(-1f, 1f) * r * 0.75f)
            val by = (cy + (pitch / 45f).coerceIn(-1f, 1f) * r * 0.75f)
            drawCircle(cs.primary, radius = 16.dp.toPx(), center = Offset(bx, by))
        }
    }
}
