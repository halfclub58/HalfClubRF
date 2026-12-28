package com.halfclub.rf

import com.halfclub.rf.core.model.CaptureFormat
import com.halfclub.rf.core.storage.CaptureMetadata
import com.halfclub.rf.core.storage.MetadataWriters
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SigMfWriterTest {
    @Test
    fun writesValidPortaPackTxtWithAndWithoutGps() {
        val noGps = CaptureMetadata(
            centerFreqHz = 433_920_000L,
            sampleRateHz = 2_000_000,
            format = CaptureFormat.C16,
        )
        val txtNoGps = MetadataWriters.toPortaPackTxt(noGps)
        assertEquals("center_frequency=433920000\nsample_rate=2000000\n", txtNoGps)
        assertFalse(txtNoGps.contains("latitude="))

        val withGps = noGps.copy(latitude = 28.6139391, longitude = 77.2090212, satellitesInUse = 11)
        val txtGps = MetadataWriters.toPortaPackTxt(withGps)
        assertTrue(txtGps.contains("latitude=28.6139391\n"))
        assertTrue(txtGps.contains("longitude=77.2090212\n"))
        assertTrue(txtGps.contains("satinuse=11\n"))
    }

    @Test
    fun writesValidSigMfJsonSchema() {
        val meta = CaptureMetadata(
            centerFreqHz = 1_090_000_000L,
            sampleRateHz = 2_000_000,
            format = CaptureFormat.CS8,
            datetimeUtcIso = "2026-12-27T13:20:00Z",
            latitude = 28.6139391,
            longitude = 77.2090212,
            lnaGainDb = 32,
            vgaGainDb = 20,
            ampEnabled = false,
            ppmCorrection = -3.5,
        )
        val json = JSONObject(MetadataWriters.toSigMfJson(meta))
        val global = json.getJSONObject("global")
        assertEquals("ci8", global.getString("core:datatype"))
        assertEquals(2_000_000, global.getInt("core:sample_rate"))
        assertEquals("1.2.0", global.getString("core:version"))
        assertEquals(-3.5, global.getDouble("halfclubrf:ppm_correction"), 1e-6)

        val coords = global.getJSONObject("core:geolocation").getJSONArray("coordinates")
        assertEquals(77.2090212, coords.getDouble(0), 1e-6)
        assertEquals(28.6139391, coords.getDouble(1), 1e-6)

        val cap = json.getJSONArray("captures").getJSONObject(0)
        assertEquals(1_090_000_000L, cap.getLong("core:frequency"))
        assertEquals(0, cap.getInt("core:sample_start"))
    }
}
