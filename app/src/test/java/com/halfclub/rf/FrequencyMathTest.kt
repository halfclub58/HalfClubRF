package com.halfclub.rf

import com.halfclub.rf.core.model.FrequencyMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrequencyMathTest {
    @Test
    fun ppmCorrectionAndInverseRoundTrip() {
        val display = 433_920_000L
        val ppm = -12.5
        val hw = FrequencyMath.applyCorrection(display, ppm, converterOffsetHz = 0L)
        assertTrue(hw < display)
        val back = FrequencyMath.invertCorrection(hw, ppm, converterOffsetHz = 0L)
        assertEquals(display, back)
    }

    @Test
    fun converterOffsetAndPpmCombined() {
        val hfFreq = 14_074_000L
        val upconverter = 125_000_000L
        val ppm = 2.0
        val hw = FrequencyMath.applyCorrection(hfFreq, ppm, upconverter)
        // (14.074 + 125) MHz * (1 + 2e-6) ≈ 139_074_278 Hz
        assertEquals(139_074_278L, hw)
        assertEquals(hfFreq, FrequencyMath.invertCorrection(hw, ppm, upconverter))
    }

    @Test
    fun measurePpmErrorSignAndMagnitude() {
        val ref = 100_000_000L
        val measured = 100_000_500L
        assertEquals(5.0, FrequencyMath.measurePpmError(ref, measured), 1e-6)
    }

    @Test
    fun hackRfGainQuantizationAndFilterRules() {
        assertEquals(0, FrequencyMath.quantizeLnaGain(-10))
        assertEquals(16, FrequencyMath.quantizeLnaGain(23))
        assertEquals(40, FrequencyMath.quantizeLnaGain(48))

        assertEquals(0, FrequencyMath.quantizeVgaGain(-2))
        assertEquals(20, FrequencyMath.quantizeVgaGain(21))
        assertEquals(62, FrequencyMath.quantizeVgaGain(99))

        assertEquals(47, FrequencyMath.quantizeTxGain(60))
        assertEquals(1_750_000, FrequencyMath.hackRfFilterFor(2_000_000))
        assertEquals(7_000_000, FrequencyMath.hackRfFilterFor(10_000_000))
        assertEquals(15_000_000, FrequencyMath.hackRfFilterFor(20_000_000))
    }

    @Test
    fun snapToStepAndAntennaLengths() {
        assertEquals(144_800_000L, FrequencyMath.snapToStep(144_804_200L, 12_500L))
        // 144.8 MHz quarter-wave monopole (VF 0.95) ≈ 0.4917 m
        assertEquals(0.4917, FrequencyMath.quarterWaveMeters(144_800_000L), 0.005)
        assertEquals(2.0 * FrequencyMath.quarterWaveMeters(144_800_000L), FrequencyMath.halfWaveDipoleMeters(144_800_000L), 1e-6)
    }
}
