package com.halfclub.rf.core.dsp

import com.halfclub.rf.core.model.ColormapType

/**
 * Precomputed 256-entry ARGB8888 scientific colormaps for zero-allocation waterfall rendering.
 */
object Colormap {
    private val turboLut = buildLut(
        listOf(
            0x30123B, 0x4145AB, 0x4675ED, 0x39A2FC,
            0x1BD0D5, 0x24ECA6, 0x61FC6C, 0xA4FC3C,
            0xD1E834, 0xF3C63A, 0xFE9B2D, 0xF36315,
            0xD93806, 0xB11901, 0x7A0402,
        ),
    )

    private val viridisLut = buildLut(
        listOf(
            0x440154, 0x482475, 0x414487, 0x355F8D,
            0x2A788E, 0x21918C, 0x22A884, 0x44BF70,
            0x7AD151, 0xBDDF26, 0xFDE725,
        ),
    )

    private val magmaLut = buildLut(
        listOf(
            0x000004, 0x180F3D, 0x440F76, 0x721F81,
            0x9E2F7F, 0xCD4071, 0xF1605D, 0xFD9668,
            0xFEC287, 0xFCFDBF,
        ),
    )

    private val classicLut = buildLut(
        listOf(0x0B1026, 0x1E3CAA, 0x00BEDC, 0xFADC28, 0xE6281E),
    )

    private val nightRedLut = buildLut(
        listOf(0x000000, 0x260000, 0x550000, 0x990808, 0xD92020, 0xFF7050),
    )

    fun lut(type: ColormapType): IntArray = when (type) {
        ColormapType.Turbo -> turboLut
        ColormapType.Viridis -> viridisLut
        ColormapType.Magma -> magmaLut
        ColormapType.Classic -> classicLut
        ColormapType.NightRed -> nightRedLut
    }

    fun sample(type: ColormapType, t: Float): Int {
        val table = lut(type)
        val idx = (t.coerceIn(0f, 1f) * 255f).toInt()
        return table[idx]
    }

    private fun buildLut(stopsRgb: List<Int>): IntArray {
        val n = stopsRgb.size
        return IntArray(256) { i ->
            val pos = i / 255f * (n - 1)
            val lo = pos.toInt().coerceIn(0, n - 2)
            val frac = pos - lo
            val c0 = stopsRgb[lo]
            val c1 = stopsRgb[lo + 1]
            val r0 = (c0 ushr 16) and 0xFF
            val g0 = (c0 ushr 8) and 0xFF
            val b0 = c0 and 0xFF
            val r1 = (c1 ushr 16) and 0xFF
            val g1 = (c1 ushr 8) and 0xFF
            val b1 = c1 and 0xFF
            val r = (r0 + (r1 - r0) * frac).toInt().coerceIn(0, 255)
            val g = (g0 + (g1 - g0) * frac).toInt().coerceIn(0, 255)
            val b = (b0 + (b1 - b0) * frac).toInt().coerceIn(0, 255)
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }
}
