package com.halfclub.rf

import com.halfclub.rf.apps.batchd.CellularChannelMath
import com.halfclub.rf.apps.batchd.FpvBandTable
import com.halfclub.rf.apps.batchd.SubGhzChatCodec
import com.halfclub.rf.apps.batchd.TxBandGuard
import com.halfclub.rf.apps.batchd.TxBaseband
import com.halfclub.rf.apps.batchd.allBatchDRxControllers
import com.halfclub.rf.apps.batchd.allBatchDTxControllers
import com.halfclub.rf.core.registry.ToolMilestone
import com.halfclub.rf.core.registry.ToolRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchDToolsTest {

    @Test
    fun all24BatchDControllersAlignedWithCatalog() {
        val tx = allBatchDTxControllers()
        val rx = allBatchDRxControllers()
        assertEquals(13, tx.size)
        assertEquals(11, rx.size)
        val allIds = (tx.map { it.toolId } + rx.map { it.toolId }).toSet()
        assertEquals(24, allIds.size)

        val catalogById = ToolRegistry.MayhemCatalog.associateBy { it.id }
        for (c in tx + rx) {
            val entry = catalogById[c.toolId]
            assertNotNull("Missing MayhemCatalog entry for ${c.toolId}", entry)
            assertEquals("Expected ActiveV01 for ${c.toolId}", ToolMilestone.ActiveV01, entry!!.milestone)
        }
    }

    @Test
    fun txBandGuardEnforcesBandsAndCallsign() {
        assertTrue(TxBandGuard.isValidCallsign("VU2ABC"))
        assertTrue(TxBandGuard.isValidCallsign("W1AW-9"))
        assertFalse(TxBandGuard.isValidCallsign("NOPE"))
        assertFalse(TxBandGuard.checkAuthorized(1090_000_000L, "VU2ABC", true).first) // Aviation out-of-band
        assertFalse(TxBandGuard.checkAuthorized(144_800_000L, "", true).first) // Missing callsign
        assertTrue(TxBandGuard.checkAuthorized(144_800_000L, "VU2ABC", true).first)
        assertTrue(TxBandGuard.checkAuthorized(433_920_000L, "", false).first) // Lab ISM allowed
    }

    @Test
    fun txBasebandEncodersAndLifecycle() {
        assertEquals("-.-. --.- / -.. .", TxBaseband.encodeMorse("CQ DE"))
        assertEquals(5, TxBaseband.encodeBaudot("CQ DE").size)
        val aprs = TxBaseband.formatAprsPacket("VU2ABC", 12.9716, 77.5946, "Test")
        assertTrue(aprs.startsWith("VU2ABC>APRS,WIDE1-1:!"))
        assertEquals(0x88.toByte(), TxBaseband.sstvVisHeader("robot36"))
        assertEquals(5, TxBaseband.encodeMdcFrame(0x1234).size)
        assertTrue(TxBaseband.formatFlipperSub(433_920_000L, intArrayOf(500, -500)).contains("RAW_Data: 500 -500"))

        val mictx = allBatchDTxControllers().first { it.toolId == "ui_mictx" }
        assertFalse(mictx.tryArm(100_000_000L, "VU2ABC").first)
        assertTrue(mictx.tryArm(145_500_000L, "VU2ABC").first)
        assertTrue(mictx.generatePreview("test", 145_500_000L, "VU2ABC").isNotEmpty())
        mictx.stop()
        assertFalse(mictx.armed.value)
    }

    @Test
    fun specializedRxTablesChatCodecAndLifecycle() {
        assertEquals(945.0, CellularChannelMath.gsmArfcnToDownlinkMhz(50), 0.1)
        assertEquals(2132.4, CellularChannelMath.umtsUarfcnToDownlinkMhz(10662), 0.1)
        assertEquals(1815.0, CellularChannelMath.lteEarfcnToDownlinkMhz(1300), 0.1)
        assertEquals(3500.01, CellularChannelMath.nrArfcnToMhz(633334), 0.1)
        assertEquals(5806, FpvBandTable.nearestChannel(5_805_000_000L).freqMhz)

        val frame = SubGhzChatCodec.encode("VU2RF", "Hello world")
        val decoded = SubGhzChatCodec.decode(frame)
        assertNotNull(decoded)
        assertEquals("VU2RF", decoded!!.first)
        assertEquals("Hello world", decoded.second)
        val corrupted = frame.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 0xFF).toByte() }
        assertNull(SubGhzChatCodec.decode(corrupted))

        val tetra = allBatchDRxControllers().first { it.toolId == "tetra_rx" }
        tetra.start()
        assertTrue(tetra.isRunning.value)
        assertTrue(tetra.emitSampleEvent().contains("no voice"))
        tetra.clear()
        assertTrue(tetra.events.value.isEmpty())
        tetra.stop()
        assertFalse(tetra.isRunning.value)
    }
}
