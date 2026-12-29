package com.halfclub.rf

import com.halfclub.rf.apps.batchc.AudioDemodMode
import com.halfclub.rf.apps.batchc.DemodState
import com.halfclub.rf.apps.batchc.IqAudioDemodulator
import com.halfclub.rf.apps.batchc.IqReplayController
import com.halfclub.rf.apps.batchc.IqReplayEngine
import com.halfclub.rf.apps.batchc.allBatchCControllers
import com.halfclub.rf.apps.batchd.allBatchDRxControllers
import com.halfclub.rf.apps.batchd.allBatchDTxControllers
import com.halfclub.rf.apps.rx.RxDecoderController
import com.halfclub.rf.apps.rx.allBatchBDecoders
import com.halfclub.rf.apps.utilities.IqTrimmer
import com.halfclub.rf.apps.utilities.OokSubParser
import com.halfclub.rf.apps.utilities.PlaylistParser
import com.halfclub.rf.apps.utilities.WavParser
import com.halfclub.rf.core.model.CaptureFormat
import com.halfclub.rf.core.registry.ToolRegistry
import com.halfclub.rf.core.storage.FreqmanParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

class HardeningEdgeCasesTest {

    @Test
    fun iqAudioDemodHandlesTruncatedAndEmptyInputs() {
        assertEquals(0, IqAudioDemodulator.cs8ToFloatIq(ByteArray(0)).first.size)
        assertEquals(1, IqAudioDemodulator.cs8ToFloatIq(byteArrayOf(10, -20, 99)).first.size)
        assertEquals(0, IqAudioDemodulator.c16ToFloatIq(byteArrayOf(1, 2, 3)).first.size)
        assertEquals(1, IqAudioDemodulator.c16ToFloatIq(byteArrayOf(0, 16, 0, -16, 9, 8)).first.size)

        for (mode in AudioDemodMode.entries) {
            assertEquals(0, IqAudioDemodulator.demodBlockToPcm16(ByteArray(0), CaptureFormat.CS8, mode, 240_000).size)
            assertEquals(0, IqAudioDemodulator.demodBlockToPcm16(byteArrayOf(1, 2, 3), CaptureFormat.C16, mode, 240_000).size)
        }
    }

    @Test
    fun iqAudioDemodProducesEnergyForSyntheticFmAndAm() {
        val fmIq = IqAudioDemodulator.generateFmToneCs8(
            toneHz = 1000.0,
            deviationHz = 10_000.0,
            sampleRateHz = 240_000,
            sampleCount = 48_000,
        )
        val half = fmIq.size / 2
        val state = DemodState()
        val p1 = IqAudioDemodulator.demodBlockToPcm16(fmIq.copyOfRange(0, half), CaptureFormat.CS8, AudioDemodMode.NFM, 240_000, state = state)
        val p2 = IqAudioDemodulator.demodBlockToPcm16(fmIq.copyOfRange(half, fmIq.size), CaptureFormat.CS8, AudioDemodMode.NFM, 240_000, state = state)
        val wfm = IqAudioDemodulator.demodBlockToPcm16(fmIq, CaptureFormat.CS8, AudioDemodMode.WFM, 240_000)
        val am = IqAudioDemodulator.demodBlockToPcm16(fmIq, CaptureFormat.CS8, AudioDemodMode.AM, 240_000)

        assertTrue("NFM part 1 empty", p1.isNotEmpty())
        assertTrue("NFM part 2 empty", p2.isNotEmpty())
        assertTrue("NFM should have audio energy", p2.maxOf { abs(it.toInt()) } > 200)
        assertTrue("WFM should have audio energy", wfm.maxOf { abs(it.toInt()) } > 100)
        assertTrue("AM buffer should be produced", am.isNotEmpty())
    }

    @Test
    fun malformedParsersDoNotCrashOrLoop() {
        // WAV with overflowing chunk size must terminate and return null
        val badWav = ByteBuffer.allocate(48).order(ByteOrder.LITTLE_ENDIAN)
        badWav.put("RIFF".toByteArray(Charsets.US_ASCII))
        badWav.putInt(40)
        badWav.put("WAVE".toByteArray(Charsets.US_ASCII))
        badWav.put("JUNK".toByteArray(Charsets.US_ASCII))
        badWav.putInt(Int.MAX_VALUE)
        assertNull(WavParser.parseBytes(badWav.array()))
        assertNull(WavParser.parseBytes(ByteArray(0)))
        assertNull(WavParser.parseBytes("NOT_A_WAV".toByteArray()))

        // Corrupt FREQMAN .TXT
        val freqman = FreqmanParser.parse("#comment\n\n=bad\nf=notanumber,d=Oops\na=1,b=abc\ngarbage line")
        assertTrue(freqman.isNotEmpty())

        // Corrupt .ppl playlists
        assertTrue(PlaylistParser.parse("# only comment\n,,,\n").isEmpty())
        assertTrue(IqReplayEngine.parsePlaylist("# comment\n\n,123,456").isEmpty())
        val goodBad = IqReplayEngine.parsePlaylist("a.cs8,badfreq,badrate,999")
        assertEquals(1, goodBad.size)
        assertEquals(100, goodBad[0].repeat)

        // Corrupt .sub OOK file
        val sub = OokSubParser.parse("corrupt\nRAW_Data: abc 500 -500 ???\nFrequency: notnum\nVersion: x")
        assertEquals(listOf(500, -500), sub.rawTimingsUs)
        assertEquals(1, sub.version)

        // Missing/empty file handling
        val missing = File("/tmp/halfclubrf_does_not_exist_${System.nanoTime()}.cs8")
        val out = File.createTempFile("hcrf_trim_", ".cs8")
        out.deleteOnExit()
        assertEquals(0L, IqTrimmer.trimFile(missing, out, CaptureFormat.CS8, 0, 100).bytesWritten)
        assertEquals(0L, IqReplayEngine.replayFileChunks(missing) { })
        assertEquals(0L, IqReplayEngine.replayFileChunks(out, chunkSize = 0) { })
    }

    @Test
    fun allBatchBDecodersSurviveEmptyAndSingleByteFrames() {
        for (dec in allBatchBDecoders()) {
            dec.decodeFrame(ByteArray(0))
            dec.decodeFrame(byteArrayOf(0x00))
        }
    }

    @Test
    fun rapidRegistrySwitchingAndReplayResetStayClean() {
        val registry = ToolRegistry()
        val rx = allBatchBDecoders().map { RxDecoderController(it) }
        val c = allBatchCControllers()
        val dTx = allBatchDTxControllers()
        val dRx = allBatchDRxControllers()
        (rx + c + dTx + dRx).forEach { registry.register(it) }

        repeat(3) {
            rx.take(5).forEach { ctrl ->
                registry.acquireRadio(ctrl.toolId)
                ctrl.start()
                assertTrue(ctrl.isRunning.value)
            }
            c.forEach { ctrl ->
                registry.acquireRadio(ctrl.toolId)
                ctrl.start()
            }
            dRx.forEach { ctrl ->
                registry.acquireRadio(ctrl.toolId)
                ctrl.start()
            }
        }
        registry.stopAll()
        assertTrue((rx + c + dTx + dRx).none { it.isRunning.value })

        val replay = IqReplayController()
        replay.stop()
        replay.reset()
        assertFalse(replay.isRunning.value)
        assertEquals(0L, replay.bytesFed.value)
    }
}
