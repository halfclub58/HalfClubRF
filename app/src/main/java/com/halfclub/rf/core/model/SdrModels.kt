package com.halfclub.rf.core.model

import kotlin.math.abs
import kotlin.math.roundToLong

enum class ThemeMode(val label: String) {
    Dynamic("Dynamic"),
    Dark("Dark"),
    Amoled("AMOLED"),
    NightRed("Night Red"),
    Light("Light"),
}

enum class ColormapType(val label: String) {
    Turbo("Turbo"),
    Viridis("Viridis"),
    Magma("Magma"),
    Classic("Classic"),
    NightRed("Night Red"),
}

enum class ItuRegion(val label: String, val fmDeemphasisUs: Int) {
    R1("ITU R1 (EU/AF/ME)", 50),
    R2("ITU R2 (Americas)", 75),
    R3("ITU R3 (Asia/Oceania)", 50),
}

enum class CaptureFormat(val extension: String, val sigmfDatatype: String, val bytesPerSample: Int, val label: String) {
    CS8("cs8", "ci8", 2, "CS8 (HackRF Native)"),
    C16("C16", "ci16_le", 4, "C16 (PortaPack Mayhem)"),
}

data class SdrSettings(
    val centerFreqHz: Long = 433_920_000L,
    val sampleRateHz: Int = 2_000_000,
    val lnaGainDb: Int = 24,
    val vgaGainDb: Int = 20,
    val txVgaGainDb: Int = 20,
    val ampEnabled: Boolean = false,
    val biasTeeEnabled: Boolean = false,
    val ppmCorrection: Double = 0.0,
    val converterOffsetHz: Long = 0L,
    val ituRegion: ItuRegion = ItuRegion.R3,
    val themeMode: ThemeMode = ThemeMode.Amoled,
    val colormap: ColormapType = ColormapType.Turbo,
    val captureFormat: CaptureFormat = CaptureFormat.C16,
    val autoScale: Boolean = true,
    val scaleMinDb: Float = -100f,
    val scaleMaxDb: Float = -20f,
    val demoMode: Boolean = true,
)

/**
 * Pure frequency, PPM crystal correction, converter offset, and HackRF baseband filter math.
 */
object FrequencyMath {
    const val HACKRF_MIN_HZ = 1_000_000L
    const val HACKRF_MAX_HZ = 6_000_000_000L
    const val SPEED_OF_LIGHT_M_S = 299_792_458.0

    val STEP_SIZES_HZ = listOf(
        100L,
        1_000L,
        6_250L,
        8_333L,
        12_500L,
        25_000L,
        100_000L,
        1_000_000L,
    )

    val SAMPLE_RATES_HZ = listOf(
        2_000_000,
        4_000_000,
        8_000_000,
        10_000_000,
        20_000_000,
    )

    private val HACKRF_BASEBAND_FILTERS = intArrayOf(
        1_750_000, 2_500_000, 3_500_000, 5_000_000, 5_500_000, 6_000_000,
        7_000_000, 8_000_000, 9_000_000, 10_000_000, 12_000_000, 14_000_000,
        15_000_000, 20_000_000, 24_000_000, 28_000_000,
    )

    /**
     * Converts a desired real-world RF frequency to the LO frequency to send to hardware,
     * applying up/down-converter offset and crystal PPM calibration.
     */
    fun applyCorrection(displayHz: Long, ppm: Double, converterOffsetHz: Long = 0L): Long {
        val shifted = displayHz + converterOffsetHz
        val corrected = shifted.toDouble() * (1.0 + ppm * 1e-6)
        return corrected.roundToLong().coerceAtLeast(0L)
    }

    /** Inverse of [applyCorrection]: computes displayed RF frequency from hardware LO Hz. */
    fun invertCorrection(hardwareHz: Long, ppm: Double, converterOffsetHz: Long = 0L): Long {
        val unscaled = hardwareHz.toDouble() / (1.0 + ppm * 1e-6)
        return unscaled.roundToLong() - converterOffsetHz
    }

    /** Computes signed PPM error from a known reference frequency and measured peak frequency. */
    fun measurePpmError(referenceHz: Long, measuredHz: Long): Double {
        if (referenceHz <= 0L) return 0.0
        return (measuredHz - referenceHz).toDouble() / referenceHz.toDouble() * 1e6
    }

    /** Quantizes LNA gain to HackRF 8 dB steps in [0, 40]. */
    fun quantizeLnaGain(db: Int): Int = db.coerceIn(0, 40) and 0x07.inv()

    /** Quantizes VGA gain to HackRF 2 dB steps in [0, 62]. */
    fun quantizeVgaGain(db: Int): Int = db.coerceIn(0, 62) and 0x01.inv()

    /** Quantizes TX VGA gain to [0, 47] dB. */
    fun quantizeTxGain(db: Int): Int = db.coerceIn(0, 47)

    /** libhackrf rule: widest MAX2837 baseband filter <= 75% of sample rate. */
    fun hackRfFilterFor(sampleRateHz: Int): Int =
        HACKRF_BASEBAND_FILTERS.lastOrNull { it <= sampleRateHz * 3L / 4L } ?: HACKRF_BASEBAND_FILTERS.first()

    fun snapToStep(freqHz: Long, stepHz: Long): Long {
        if (stepHz <= 1L) return freqHz
        return (freqHz.toDouble() / stepHz.toDouble()).roundToLong() * stepHz
    }

    fun formatMhz(freqHz: Long, decimals: Int = 3): String =
        "%.${decimals}f MHz".format(java.util.Locale.US, freqHz / 1e6)

    fun formatCompact(freqHz: Long): String {
        val a = abs(freqHz)
        return when {
            a >= 1_000_000_000L -> "%.4f GHz".format(java.util.Locale.US, freqHz / 1e9)
            a >= 1_000_000L -> "%.3f MHz".format(java.util.Locale.US, freqHz / 1e6)
            a >= 1_000L -> "%.2f kHz".format(java.util.Locale.US, freqHz / 1e3)
            else -> "$freqHz Hz"
        }
    }

    /** Full wavelength in meters for a frequency in Hz. */
    fun wavelengthMeters(freqHz: Long): Double {
        if (freqHz <= 0L) return 0.0
        return SPEED_OF_LIGHT_M_S / freqHz.toDouble()
    }

    /** Quarter-wave monopole length in meters (default velocity factor 0.95). */
    fun quarterWaveMeters(freqHz: Long, velocityFactor: Double = 0.95): Double =
        wavelengthMeters(freqHz) * 0.25 * velocityFactor

    /** Half-wave dipole total length in meters (default velocity factor 0.95). */
    fun halfWaveDipoleMeters(freqHz: Long, velocityFactor: Double = 0.95): Double =
        wavelengthMeters(freqHz) * 0.5 * velocityFactor
}
