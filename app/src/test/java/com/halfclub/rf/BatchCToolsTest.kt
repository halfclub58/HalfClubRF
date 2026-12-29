package com.halfclub.rf

import com.halfclub.rf.apps.batchc.BandReconEngine
import com.halfclub.rf.apps.batchc.BandSearchEngine
import com.halfclub.rf.apps.batchc.ChannelScannerEngine
import com.halfclub.rf.apps.batchc.DetectorLevel
import com.halfclub.rf.apps.batchc.FreqHopperEngine
import com.halfclub.rf.apps.batchc.HopEvent
import com.halfclub.rf.apps.batchc.IqReplayEngine
import com.halfclub.rf.apps.batchc.LookingGlassEngine
import com.halfclub.rf.apps.batchc.PlaylistReplayItem
import com.halfclub.rf.apps.batchc.RemoteBridgeEngine
import com.halfclub.rf.apps.batchc.RemoteCommand
import com.halfclub.rf.apps.batchc.RfDetectorEngine
import com.halfclub.rf.apps.batchc.ScanChannel
import com.halfclub.rf.apps.batchc.SignalHunterEngine
import com.halfclub.rf.apps.batchc.BearingSample
import com.halfclub.rf.apps.batchc.TimeSinkEngine
import com.halfclub.rf.apps.batchc.WardriveEngine
import com.halfclub.rf.apps.batchc.WardrivePoint
import com.halfclub.rf.apps.batchc.allBatchCControllers
import com.halfclub.rf.core.registry.ToolMilestone
import com.halfclub.rf.core.registry.ToolRegistry
import com.halfclub.rf.core.storage.FreqmanEntry
import com.halfclub.rf.core.storage.FreqmanEntryType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchCToolsTest {

    @Test
    fun all12BatchCControllersAlignedWithCatalog() {
        val controllers = allBatchCControllers()
        assertEquals(12, controllers.size)
        val ids = controllers.map { it.toolId }.toSet()
        assertEquals(12, ids.size)

        val catalogById = ToolRegistry.MayhemCatalog.associateBy { it.id }
        for (c in controllers) {
            val entry = catalogById[c.toolId]
            assertNotNull("Missing MayhemCatalog entry for ${c.toolId}", entry)
            assertEquals("Expected ActiveV01 for ${c.toolId}", ToolMilestone.ActiveV01, entry!!.milestone)
            assertFalse(c.isRunning.value)
            c.start()
            assertTrue(c.isRunning.value)
            c.stop()
            assertFalse(c.isRunning.value)
        }
    }

    @Test
    fun replayPlaylistParseAndFormatRoundTrip() {
        val items = listOf(
            PlaylistReplayItem("/captures/a.C16", 433_920_000L, 2_000_000, 3),
            PlaylistReplayItem("/captures/b.cs8", 144_800_000L, 2_000_000, 1),
        )
        val text = IqReplayEngine.formatPlaylist(items)
        val parsed = IqReplayEngine.parsePlaylist("# comment\n$text\n")
        assertEquals(2, parsed.size)
        assertEquals(433_920_000L, parsed[0].centerFreqHz)
        assertEquals(3, parsed[0].repeat)
    }

    @Test
    fun lookingGlassPlanAndStitch() {
        val segs = LookingGlassEngine.planSegments(100_000_000L, 160_000_000L, 20_000_000L)
        assertEquals(3, segs.size)
        val snap = LookingGlassEngine.stitch(
            100_000_000L,
            160_000_000L,
            listOf(floatArrayOf(-90f, -88f), floatArrayOf(-40f, -85f), floatArrayOf(-91f, -89f)),
        )
        assertEquals(6, snap.binsDb.size)
        assertEquals(-40f, snap.peakDb, 0.01f)
    }

    @Test
    fun reconAndSearchEngines() {
        assertNull(BandReconEngine.evaluate(433_920_000L, -85f, -70f, "weak", true))
        val hit = BandReconEngine.evaluate(433_920_000L, -55f, -70f, "strong", true)
        assertNotNull(hit)
        assertTrue(hit!!.autoRecorded)

        val expanded = BandReconEngine.expandFreqman(
            listOf(FreqmanEntry(FreqmanEntryType.Range, 100_000_000L, 100_050_000L, step = "25000")),
        )
        assertEquals(3, expanded.size)

        val spec = FloatArray(64) { -95f }
        spec[20] = -50f
        spec[21] = -52f // adjacent, should dedupe
        spec[50] = -60f
        val peaks = BandSearchEngine.findPeaks(spec, 433_920_000L, 2_000_000L, minSnrDb = 15f, guardBins = 4)
        assertEquals(2, peaks.size)
    }

    @Test
    fun scannerHunterDetectorEngines() {
        val chans = listOf(
            ScanChannel(144_000_000L, "CH1", priority = false, lockedOut = false),
            ScanChannel(145_000_000L, "CH2", priority = false, lockedOut = true),
            ScanChannel(146_000_000L, "CH3", priority = true, lockedOut = false),
        )
        assertEquals(2, ChannelScannerEngine.nextChannelIndex(chans, 0))
        val active = ChannelScannerEngine.selectActiveOrPriority(
            chans,
            mapOf(144_000_000L to -50f, 146_000_000L to -55f),
            squelchDb = -70f,
        )
        assertEquals("CH3", active?.label)

        val bearing = SignalHunterEngine.estimateBearingDeg(
            listOf(BearingSample(90.0, -40f), BearingSample(100.0, -42f), BearingSample(270.0, -95f)),
        )
        assertNotNull(bearing)
        assertTrue(bearing!! in 80.0..110.0)
        assertTrue(SignalHunterEngine.geigerIntervalMs(-30f) < SignalHunterEngine.geigerIntervalMs(-100f))

        assertEquals(DetectorLevel.Quiet, RfDetectorEngine.classify(-85f, -90f))
        assertEquals(DetectorLevel.Alert, RfDetectorEngine.classify(-55f, -90f))
    }

    @Test
    fun timeSinkHopperWardriveAndRemoteEngines() {
        val demo = TimeSinkEngine.generateDemoCs8(256)
        val stats = TimeSinkEngine.analyzeCs8(demo, 64)
        assertEquals(256, stats.sampleCount)
        assertTrue(stats.rms > 0.5f)
        assertEquals(64, stats.iTrace.size)

        val hopper = FreqHopperEngine.summarize(
            listOf(
                HopEvent(2_402_000_000L, 0L, -60f),
                HopEvent(2_404_000_000L, 500L, -58f),
                HopEvent(2_402_000_000L, 1000L, -59f),
            ),
        )
        assertEquals(3, hopper.hopCount)
        assertEquals(2, hopper.uniqueChannels)
        assertEquals(2.0, hopper.hopsPerSec, 0.01)

        val pts = listOf(WardrivePoint("AA:BB:CC:11:22:33", "TestNet", "[WPA2]", 6, -62, 12.97, 77.59, "WIFI", "2026-12-29"))
        val csv = WardriveEngine.exportWigleCsv(pts)
        val reparsed = WardriveEngine.parseWigleCsv(csv)
        assertEquals(1, reparsed.size)
        assertEquals("TestNet", reparsed[0].ssid)

        assertEquals(RemoteCommand.SetFreq(433_920_000L), RemoteBridgeEngine.parseCommand("FREQ 433920000"))
        assertEquals(RemoteCommand.SetSampleRate(4_000_000), RemoteBridgeEngine.parseCommand("SR 4000000"))
        assertEquals(RemoteCommand.Status, RemoteBridgeEngine.parseCommand("STATUS"))
        assertEquals(RemoteCommand.StopAll, RemoteBridgeEngine.parseCommand("stop"))
        assertTrue(RemoteBridgeEngine.parseCommand("NOPE") is RemoteCommand.Invalid)
    }
}
