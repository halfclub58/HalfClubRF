package com.halfclub.rf.core.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.halfclub.rf.core.dsp.Colormap
import com.halfclub.rf.core.model.ColormapType
import com.halfclub.rf.core.model.FrequencyMath
import kotlin.math.roundToInt

/**
 * Zero-allocation ring-buffer waterfall bitmap.
 * Overwrites one row per frame without shifting pixel arrays or reallocating heap memory.
 */
class WaterfallRing(val width: Int = 512, val height: Int = 180) {
    val bitmap: Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        .apply { eraseColor(0xFF000000.toInt()) }

    private val rowPixels = IntArray(width)
    private var head = 0
    var count = 0
        private set
    var version by mutableIntStateOf(0)
        private set

    fun pushRow(db: FloatArray, minDb: Float, maxDb: Float, colormap: ColormapType) {
        val lut = Colormap.lut(colormap)
        val range = (maxDb - minDb).coerceAtLeast(10f)
        val binsPerPx = (db.size.toFloat() / width.toFloat()).coerceAtLeast(1f)
        for (x in 0 until width) {
            val start = (x * binsPerPx).toInt().coerceIn(0, db.lastIndex)
            val end = ((x + 1) * binsPerPx).toInt().coerceIn(start + 1, db.size)
            var m = -200f
            for (i in start until end) {
                if (db[i] > m) m = db[i]
            }
            val t = ((m - minDb) / range).coerceIn(0f, 1f)
            rowPixels[x] = lut[(t * 255f).toInt()]
        }
        head = (head + height - 1) % height
        bitmap.setPixels(rowPixels, 0, width, 0, head, width, 1)
        if (count < height) count++
        version++
    }

    fun clear(bgColor: Int = 0xFF000000.toInt()) {
        bitmap.eraseColor(bgColor)
        head = 0
        count = 0
        version++
    }

    fun headRow(): Int = head
}

/**
 * Interactive Spectrum + Waterfall view featuring:
 * - dB gridlines & labels
 * - Frequency ruler along center
 * - Peak hold trace
 * - Scientific colormaps (Turbo, Viridis, Magma, Classic, Night Red)
 * - Smooth continuous pinch-to-zoom, horizontal pan-to-retune, and double-tap reset
 */
@Composable
fun SpectrumWaterfallPanel(
    spectrum: FloatArray?,
    peakHold: FloatArray?,
    waterfall: WaterfallRing,
    centerFreqHz: Long,
    spanHz: Long,
    zoom: Float,
    minDb: Float,
    maxDb: Float,
    noiseFloorDb: Float,
    peakDb: Float,
    peakFreqHz: Long,
    onZoomChange: (Float) -> Unit,
    onPanHz: (Long) -> Unit,
    onResetView: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val visibleSpanHz = (spanHz / zoom.coerceIn(1f, 16f)).toLong().coerceAtLeast(10_000L)
    val startHz = centerFreqHz - visibleSpanHz / 2L
    val endHz = centerFreqHz + visibleSpanHz / 2L
    val wfVersion = waterfall.version

    val gestureModifier = Modifier
        .pointerInput(zoom, visibleSpanHz) {
            detectTapGestures(onDoubleTap = { onResetView() })
        }
        .pointerInput(zoom, visibleSpanHz) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                do {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.count { it.pressed }
                    if (pressed >= 2) {
                        val z = event.calculateZoom()
                        if (z != 1f) {
                            onZoomChange((zoom * z).coerceIn(1f, 16f))
                            event.changes.forEach { it.consume() }
                        }
                    } else if (pressed == 1) {
                        val pan = event.calculatePan()
                        if (pan.x != 0f && size.width > 0) {
                            val deltaHz = (-pan.x / size.width.toFloat() * visibleSpanHz).roundToInt().toLong()
                            if (deltaHz != 0L) onPanHz(deltaHz)
                        }
                    }
                } while (event.changes.any { it.pressed })
            }
        }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(cs.surfaceContainerLowest)
            .then(gestureModifier),
    ) {
        // Spectrum plot with dB grid
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
                .padding(horizontal = 4.dp, vertical = 4.dp),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val range = (maxDb - minDb).coerceAtLeast(10f)

                // Horizontal dB gridlines (4 divisions)
                val gridColor = cs.outlineVariant.copy(alpha = 0.45f)
                for (i in 0..4) {
                    val y = h * i / 4f
                    drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                }
                // Vertical frequency ticks
                for (i in 0..4) {
                    val x = w * i / 4f
                    drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
                }

                // Center tuning crosshair
                drawLine(cs.primary.copy(alpha = 0.55f), Offset(w / 2f, 0f), Offset(w / 2f, h), strokeWidth = 1.5f)

                if (spectrum != null && spectrum.size > 1) {
                    val n = spectrum.size
                    val half = n / 2
                    val sliceHalf = (n / (2f * zoom.coerceIn(1f, 16f))).toInt().coerceAtLeast(8)
                    val idxStart = (half - sliceHalf).coerceIn(0, n - 2)
                    val idxEnd = (half + sliceHalf).coerceIn(idxStart + 1, n - 1)
                    val count = idxEnd - idxStart

                    // Peak hold trace
                    if (peakHold != null && peakHold.size == n) {
                        val phPath = Path()
                        for (i in 0..count) {
                            val x = w * i / count.toFloat()
                            val norm = ((peakHold[idxStart + i] - minDb) / range).coerceIn(0f, 1f)
                            val y = h * (1f - norm)
                            if (i == 0) phPath.moveTo(x, y) else phPath.lineTo(x, y)
                        }
                        drawPath(phPath, color = cs.tertiary.copy(alpha = 0.7f), style = Stroke(width = 1.5f))
                    }

                    // Live spectrum fill & stroke
                    val linePath = Path()
                    val fillPath = Path()
                    fillPath.moveTo(0f, h)
                    for (i in 0..count) {
                        val x = w * i / count.toFloat()
                        val norm = ((spectrum[idxStart + i] - minDb) / range).coerceIn(0f, 1f)
                        val y = h * (1f - norm)
                        if (i == 0) linePath.moveTo(x, y) else linePath.lineTo(x, y)
                        fillPath.lineTo(x, y)
                    }
                    fillPath.lineTo(w, h)
                    fillPath.close()

                    drawPath(
                        fillPath,
                        brush = Brush.verticalGradient(
                            listOf(cs.primary.copy(alpha = 0.35f), cs.primary.copy(alpha = 0.02f)),
                        ),
                    )
                    drawPath(linePath, color = cs.primary, style = Stroke(width = 2.2f))
                }
            }

            // dB scale overlay labels
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("${maxDb.toInt()} dB", fontSize = 9.sp, fontFamily = FontFamily.Monospace, color = cs.onSurfaceVariant)
                Text("${((maxDb + minDb) / 2f).toInt()} dB", fontSize = 9.sp, fontFamily = FontFamily.Monospace, color = cs.onSurfaceVariant)
                Text("${minDb.toInt()} dB", fontSize = 9.sp, fontFamily = FontFamily.Monospace, color = cs.onSurfaceVariant)
            }

            // Live SNR/Peak HUD chip
            Text(
                text = "PK ${"%.1f".format(peakDb)} dB @ ${FrequencyMath.formatMhz(peakFreqHz)} | NF ${"%.1f".format(noiseFloorDb)} dB",
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                color = cs.primary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 6.dp, top = 2.dp)
                    .background(cs.surface.copy(alpha = 0.72f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }

        // Frequency ruler strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(cs.surfaceContainerLow)
                .padding(horizontal = 8.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(FrequencyMath.formatMhz(startHz), fontSize = 9.sp, fontFamily = FontFamily.Monospace, color = cs.onSurfaceVariant)
            Text(
                "${FrequencyMath.formatMhz(centerFreqHz)}  (${"%.1f".format(zoom)}×)",
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = cs.primary,
            )
            Text(FrequencyMath.formatMhz(endHz), fontSize = 9.sp, fontFamily = FontFamily.Monospace, color = cs.onSurfaceVariant)
        }

        // Ring-buffer waterfall canvas (reads wfVersion to trigger redraw without copying bitmap)
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp),
        ) {
            @Suppress("UNUSED_EXPRESSION")
            wfVersion
            val img = waterfall.bitmap.asImageBitmap()
            val bw = waterfall.width
            val bh = waterfall.height
            val head = waterfall.headRow()
            val srcHalf = (bw / (2f * zoom.coerceIn(1f, 16f))).toInt().coerceAtLeast(16)
            val srcX = (bw / 2 - srcHalf).coerceIn(0, bw - 2)
            val srcW = (2 * srcHalf).coerceAtMost(bw - srcX)

            val bottomRows = bh - head
            val splitY = (size.height * bottomRows / bh.toFloat()).roundToInt()

            // Newest block: [head .. bh)
            if (bottomRows > 0) {
                drawImage(
                    image = img,
                    srcOffset = IntOffset(srcX, head),
                    srcSize = IntSize(srcW, bottomRows),
                    dstOffset = IntOffset(0, 0),
                    dstSize = IntSize(size.width.roundToInt(), splitY.coerceAtLeast(1)),
                    filterQuality = FilterQuality.Low,
                )
            }
            // Wrapped older block: [0 .. head)
            if (head > 0) {
                drawImage(
                    image = img,
                    srcOffset = IntOffset(srcX, 0),
                    srcSize = IntSize(srcW, head),
                    dstOffset = IntOffset(0, splitY),
                    dstSize = IntSize(size.width.roundToInt(), (size.height.roundToInt() - splitY).coerceAtLeast(1)),
                    filterQuality = FilterQuality.Low,
                )
            }

            // Center marker line on waterfall
            drawLine(
                color = cs.primary.copy(alpha = 0.4f),
                start = Offset(size.width / 2f, 0f),
                end = Offset(size.width / 2f, size.height),
                strokeWidth = 1f,
            )
        }
    }
}
