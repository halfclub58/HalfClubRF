package com.halfclub.rf

import com.halfclub.rf.apps.utilities.EqEngine
import com.halfclub.rf.apps.utilities.IqTrimmer
import com.halfclub.rf.apps.utilities.MorseCodec
import com.halfclub.rf.apps.utilities.OokSubFile
import com.halfclub.rf.apps.utilities.OokSubParser
import com.halfclub.rf.apps.utilities.PasswordGen
import com.halfclub.rf.apps.utilities.PlaylistItem
import com.halfclub.rf.apps.utilities.PlaylistParser
import com.halfclub.rf.apps.utilities.RfCalculator
import com.halfclub.rf.apps.utilities.StopwatchState
import com.halfclub.rf.apps.utilities.WavParser
import com.halfclub.rf.core.model.CaptureFormat
import com.halfclub.rf.core.storage.CaptureMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class BatchAUtilitiesTest {
    @Test
    fun iqTrimmerCropsOnExactSampleBoundariesAndWritesSidecars() {
        val dir = createTempDirectory("iqtrim_test").toFile()
        try {
            val src = File(dir, "raw.C16")
            // 100 C16 sample pairs = 400 bytes
            src.writeBytes(ByteArray(400) { it.toByte() })
            val out = File(dir, "trimmed.C16")
            val res = IqTrimmer.trimFile(
                input = src,
                output = out,
                format = CaptureFormat.C16,
                startSample = 25L,
                endSample = 75L,
                metadata = CaptureMetadata(433_920_000L, 2_000_000, CaptureFormat.C16),
            )
            assertEquals(50L, res.samplesWritten)
            assertEquals(200L, res.bytesWritten)
            assertTrue(File(dir, "trimmed.TXT").exists())
            assertTrue(File(dir, "trimmed.sigmf-meta").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun wavParserHandlesGeneratedToneWav() {
        val bytes = WavParser.generateToneWav(freqHz = 1000.0, durationSec = 0.1, sampleRateHz = 16000)
        val info = WavParser.parseBytes(bytes, bucketCount = 32)
        assertNotNull(info)
        info!!
        assertEquals(16000, info.sampleRateHz)
        assertEquals(1, info.channels)
        assertEquals(16, info.bitsPerSample)
        assertEquals(0.1, info.durationSec, 0.01)
        assertEquals(32, info.peaks.size)
        assertTrue(info.peaks.any { it > 0.5f })
    }

    @Test
    fun playlistParserRoundTrips() {
        val items = listOf(
            PlaylistItem("a.C16", 433_920_000L, 3),
            PlaylistItem("b.cs8", 868_300_000L, 1),
        )
        val text = PlaylistParser.format(items)
        assertEquals(items, PlaylistParser.parse(text))
    }

    @Test
    fun ookSubParserRoundTripsRawTimings() {
        val sub = OokSubFile(
            frequencyHz = 433_920_000L,
            rawTimingsUs = listOf(500, -500, 1000, -1000),
        )
        val formatted = OokSubParser.format(sub)
        val parsed = OokSubParser.parse(formatted)
        assertEquals(433_920_000L, parsed.frequencyHz)
        assertEquals(listOf(500, -500, 1000, -1000), parsed.rawTimingsUs)
    }

    @Test
    fun morseCodecEncodesDecodesAndComputesParisDit() {
        val encoded = MorseCodec.encode("CQ SOS")
        assertEquals("-.-. --.- / ... --- ...", encoded)
        assertEquals("CQ SOS", MorseCodec.decode(encoded))
        assertEquals(60L, MorseCodec.ditMs(20))
    }

    @Test
    fun rfCalculatorMathIsAccurate() {
        assertEquals(1.0, RfCalculator.dbmToMw(0.0), 1e-6)
        assertEquals(30.0, RfCalculator.mwToDbm(1000.0), 1e-6)
        assertEquals(0.2236, RfCalculator.dbmToVrms50Ohm(0.0), 0.002)
        // FSPL 1 km @ 1000 MHz ≈ 92.44 dB
        assertEquals(92.44, RfCalculator.fsplDb(1.0, 1000.0), 0.05)
        // SWR 1.5 -> Gamma 0.2, RL ≈ 13.98 dB
        assertEquals(0.2, RfCalculator.swrToGamma(1.5), 1e-6)
        assertEquals(13.98, RfCalculator.swrToReturnLossDb(1.5), 0.05)
    }

    @Test
    fun eqPasswordAndStopwatchWorkDeterministically() {
        val flatCurve = EqEngine.generateCurve(EqEngine.Presets.getValue("Flat"), 16)
        assertTrue(flatCurve.all { it == 0f })

        val pwd = PasswordGen.generate(length = 24, useUpper = true, useDigits = true, useSymbols = false)
        assertEquals(24, pwd.length)
        assertTrue(PasswordGen.entropyBits(24, true, true, false) > 140.0)

        val sw = StopwatchState().start(1000L).lap(2500L).pause(4000L)
        assertEquals(3000L, sw.elapsedMs(9999L))
        assertEquals(listOf(1500L), sw.lapsMs)
        assertEquals(0L, sw.reset().elapsedMs(9999L))
    }
}
