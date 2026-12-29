package com.halfclub.rf

import com.halfclub.rf.apps.rx.AdsbParser
import com.halfclub.rf.apps.rx.AisParser
import com.halfclub.rf.apps.rx.AcarsParser
import com.halfclub.rf.apps.rx.BaudotCodec
import com.halfclub.rf.apps.rx.BleAdvParser
import com.halfclub.rf.apps.rx.EpirbParser
import com.halfclub.rf.apps.rx.ErtParser
import com.halfclub.rf.apps.rx.KissCodec
import com.halfclub.rf.apps.rx.MorseCodec
import com.halfclub.rf.apps.rx.OdidParser
import com.halfclub.rf.apps.rx.PocsagParser
import com.halfclub.rf.apps.rx.RdsParser
import com.halfclub.rf.apps.rx.RxDecoderController
import com.halfclub.rf.apps.rx.RxDspBits
import com.halfclub.rf.apps.rx.SubGhzOokParser
import com.halfclub.rf.apps.rx.TpmsParser
import com.halfclub.rf.apps.rx.VorMath
import com.halfclub.rf.apps.rx.WmbusParser
import com.halfclub.rf.apps.rx.allBatchBDecoders
import com.halfclub.rf.core.registry.ToolMilestone
import com.halfclub.rf.core.registry.ToolRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class BatchBRxDecodersTest {

    @Test
    fun catalogHasAll43ActiveBatchBDecodersAligned() {
        val decoders = allBatchBDecoders()
        assertEquals(43, decoders.size)
        val ids = decoders.map { it.id }.toSet()
        assertEquals("Duplicate decoder IDs found", 43, ids.size)

        val catalogById = ToolRegistry.MayhemCatalog.associateBy { it.id }
        for (dec in decoders) {
            val entry = catalogById[dec.id]
            assertNotNull("Missing MayhemCatalog entry for ${dec.id}", entry)
            assertEquals("Expected ActiveV01 for ${dec.id}", ToolMilestone.ActiveV01, entry!!.milestone)
            assertTrue("Demo packet summary blank for ${dec.id}", dec.demoPacket().summary.isNotBlank())
        }
    }

    @Test
    fun adsbCrc24AndFrameDecode() {
        // Synthetic DF17 airborne ID frame (14 bytes) with valid computed CRC-24
        val payload = ByteArray(14)
        payload[0] = 0x8D.toByte() // DF=17, CA=5
        payload[1] = 0x48.toByte() // ICAO 4840D6
        payload[2] = 0x40.toByte()
        payload[3] = 0xD6.toByte()
        payload[4] = 0x20.toByte() // TC=4 (Aircraft ID)
        val crc = RxDspBits.adsbCrc24(payload.copyOfRange(0, 11))
        payload[11] = ((crc ushr 16) and 0xFF).toByte()
        payload[12] = ((crc ushr 8) and 0xFF).toByte()
        payload[13] = (crc and 0xFF).toByte()

        assertEquals(0, RxDspBits.adsbCrc24(payload))
        val parsed = AdsbParser.parse(payload)
        assertNotNull(parsed)
        assertTrue(parsed!!.crcOk)
        assertEquals("4840D6", parsed.icaoHex)
    }

    @Test
    fun aisAndAcarsParsers() {
        // CRC-16/X.25 sanity check
        val sample = "123456789".toByteArray(Charsets.US_ASCII)
        assertEquals(0x906E, RxDspBits.crc16X25(sample))

        // Build synthetic AIS type-1 frame (168 bits = 21 bytes)
        val ais = ByteArray(21)
        ais[0] = 0x04 // msgType = 1 (bits 0..5)
        assertNotNull(AisParser.parsePayloadBytes(ais))

        // Minimal ACARS ASCII frame (>= 16 bytes)
        val acars = "2N123AB\u0002 H1 TEST MESSAGE".toByteArray(Charsets.US_ASCII)
        assertNotNull(AcarsParser.parse(acars))
    }

    @Test
    fun rdsParserReturnsGroupInfo() {
        val group = byteArrayOf(0x12, 0x34, 0x04, 0x00, 0x00, 0x00, 'H'.code.toByte(), 'I'.code.toByte())
        val parsed = RdsParser.parse(group)
        assertNotNull(parsed)
        assertEquals("1234", parsed!!.piHex)
    }

    @Test
    fun kissCodecRoundTripEscaping() {
        val payload = byteArrayOf(0xC0.toByte(), 0x01, 0xDB.toByte(), 0x42, 0xC0.toByte())
        val encoded = KissCodec.encode(payload)
        val decoded = KissCodec.decode(encoded)
        assertNotNull(decoded)
        assertArrayEquals(payload, decoded)
    }

    @Test
    fun pocsagBchEncodeValidateAndParse() {
        val data21 = 0x12345 // arbitrary 21-bit payload
        val cw = RxDspBits.pocsagEncode(data21)
        assertTrue(RxDspBits.pocsagBchValid(cw))
        assertFalse(RxDspBits.pocsagBchValid(cw xor 0x01))

        val word = PocsagParser.decodeWord(cw)
        assertTrue(word.bchOk)
        assertTrue(word.isAddress)
    }

    @Test
    fun bleDewhitenAndAdvFrameRoundTrip() {
        val mac = byteArrayOf(0xA4.toByte(), 0xC1.toByte(), 0x38, 0x10, 0x42, 0x9F.toByte())
        val nameBytes = "HCRF".toByteArray(Charsets.UTF_8)
        val adPayload = byteArrayOf((nameBytes.size + 1).toByte(), 0x09) + nameBytes
        val frame = BleAdvParser.buildFrame(pduType = 0, macBytes = mac, adPayload = adPayload)

        val parsed = BleAdvParser.parse(frame)
        assertNotNull(parsed)
        assertTrue(parsed!!.crcOk)
        assertEquals("A4:C1:38:10:42:9F", parsed.mac)
        assertEquals("HCRF", parsed.localName)

        // Dewhiten is its own inverse
        val whitened = RxDspBits.bleDewhiten(frame, channel = 37)
        assertArrayEquals(frame, RxDspBits.bleDewhiten(whitened, channel = 37))
    }

    @Test
    fun odidSubGhzTpmsErtWmbusParsers() {
        // OpenDroneID BasicID
        val basicId = ByteArray(25)
        basicId[0] = 0x02
        basicId[1] = 0x12
        val uas = "1581F5TEST".toByteArray(Charsets.US_ASCII)
        System.arraycopy(uas, 0, basicId, 2, uas.size)
        assertEquals("1581F5TEST", OdidParser.parseBasicId(basicId)?.uasId)

        // Sub-GHz OOK pulses
        val pulses = intArrayOf(300, -700, 700, -300, 300, -700, 700, -300)
        val burst = SubGhzOokParser.decodePulses(pulses)
        assertNotNull(burst)
        assertEquals("0101", burst!!.bits)

        // TPMS with valid CRC-8
        val tpmsBody = byteArrayOf(0x4F, 0x82.toByte(), 0xC1.toByte(), 0x9A.toByte(), 0x08, 0xE3.toByte(), 79)
        val tpms = tpmsBody + byteArrayOf(RxDspBits.crc8(tpmsBody).toByte())
        val parsedTpms = TpmsParser.parse(tpms)
        assertNotNull(parsedTpms)
        assertTrue(parsedTpms!!.crcOk)
        assertEquals(29, parsedTpms.tempC)

        // ERT with valid CRC-16/CCITT
        val ertBody = byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x07, 0x00, 0x00, 0x12, 0x34, 0x00)
        val ertCrc = RxDspBits.crc16Ccitt(ertBody)
        val ertFrame = ertBody + byteArrayOf(((ertCrc ushr 8) and 0xFF).toByte(), (ertCrc and 0xFF).toByte())
        val parsedErt = ErtParser.parse(ertFrame)
        assertNotNull(parsedErt)
        assertTrue(parsedErt!!.crcOk)
        assertEquals(0x1234L, parsedErt.consumption)

        // Wireless M-Bus with valid CRC-16
        val wmbusBody = byteArrayOf(11, 0x44, 0x2C, 0x2D, 0x24, 0x19, 0x30, 0x77, 0x01, 0x02)
        val wCrc = RxDspBits.crc16Ccitt(wmbusBody)
        val wFrame = wmbusBody + byteArrayOf(((wCrc ushr 8) and 0xFF).toByte(), (wCrc and 0xFF).toByte())
        val parsedW = WmbusParser.parse(wFrame)
        assertNotNull(parsedW)
        assertTrue(parsedW!!.crcOk)
    }

    @Test
    fun baudotMorseEpirbAndVorMath() {
        // ITA2: C(14), Q(23), space(4), D(9), E(1)
        assertEquals("CQ DE", BaudotCodec.decode(byteArrayOf(14, 23, 4, 9, 1)))
        assertEquals("CQ DE K", MorseCodec.decode("-.-. --.- / -.. . / -.-"))

        val epirbFrame = ByteArray(14)
        epirbFrame[0] = 0x80.toByte()
        epirbFrame[2] = 0x1A.toByte()
        epirbFrame[3] = 0x30.toByte()
        val beacon = EpirbParser.parse(epirbFrame)
        assertNotNull(beacon)
        assertTrue(beacon!!.longMsg)
        assertEquals(0x1A3, beacon.countryCode)

        // VOR 90-degree phase shift
        val sr = 3000.0
        val ref = FloatArray(300) { i -> sin(2.0 * PI * 30.0 * i / sr).toFloat() }
        val variable = FloatArray(300) { i -> sin(2.0 * PI * 30.0 * i / sr - PI / 2.0).toFloat() }
        val deg = VorMath.bearingDeg(ref, variable, sr)
        assertEquals(90.0, deg, 1.0)
    }

    @Test
    fun rxDspBitsHelpersAndControllerLifecycle() {
        // Goertzel tone detection peaks at target frequency
        val sr = 8000.0
        val tone = FloatArray(400) { i -> sin(2.0 * PI * 1000.0 * i / sr).toFloat() }
        assertTrue(RxDspBits.goertzelPower(tone, sr, 1000.0) > RxDspBits.goertzelPower(tone, sr, 2000.0) * 10.0)

        // NRZI: same bit -> 1, transition -> 0
        val nrzi = RxDspBits.decodeNrzi(booleanArrayOf(true, true, false, false))
        assertArrayEquals(booleanArrayOf(true, true, false, true), nrzi)

        // Controller lifecycle
        val decoder = allBatchBDecoders().first()
        val controller = RxDecoderController(decoder)
        assertFalse(controller.isRunning.value)
        controller.start()
        assertTrue(controller.isRunning.value)
        controller.emitDemo()
        assertEquals(1L, controller.goodCount.value)
        assertEquals(1, controller.packets.value.size)
        controller.clear()
        assertEquals(0L, controller.goodCount.value)
        assertTrue(controller.packets.value.isEmpty())
        controller.stop()
        assertFalse(controller.isRunning.value)
    }
}
