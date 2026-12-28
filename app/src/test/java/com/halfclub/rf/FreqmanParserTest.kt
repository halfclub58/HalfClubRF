package com.halfclub.rf

import com.halfclub.rf.core.storage.FreqmanEntry
import com.halfclub.rf.core.storage.FreqmanEntryType
import com.halfclub.rf.core.storage.FreqmanParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FreqmanParserTest {
    @Test
    fun parsesAllPortaPackEntryTypes() {
        val sample = """
            # comment line
            f=433920000,m=AM,bw=DSB 9k,d=ISM 433
            a=446006250,b=446193750,s=12.5kHz,m=NFM,bw=12k5,d=PMR446
            r=145600000,t=145000000,c=88.5,m=NFM,bw=16k,d=Local Repeater
            l=161975000,t=162025000,m=NFM,d=AIS Pair
            Raw Note Line
        """.trimIndent()

        val entries = FreqmanParser.parse(sample)
        assertEquals(5, entries.size)

        assertEquals(FreqmanEntryType.Single, entries[0].type)
        assertEquals(433_920_000L, entries[0].frequencyA)
        assertEquals("AM", entries[0].modulation)
        assertEquals("DSB 9k", entries[0].bandwidth)
        assertEquals("ISM 433", entries[0].description)

        assertEquals(FreqmanEntryType.Range, entries[1].type)
        assertEquals(446_006_250L, entries[1].frequencyA)
        assertEquals(446_193_750L, entries[1].frequencyB)
        assertEquals("12.5kHz", entries[1].step)

        assertEquals(FreqmanEntryType.HamRadio, entries[2].type)
        assertEquals("88.5", entries[2].tone)

        assertEquals(FreqmanEntryType.Repeater, entries[3].type)
        assertEquals(FreqmanEntryType.Raw, entries[4].type)
    }

    @Test
    fun roundTripsDefaultBankCleanly() {
        val serialized = FreqmanParser.formatFile(FreqmanParser.DefaultBank)
        assertTrue(serialized.contains("f=433920000"))
        assertTrue(serialized.contains("a=446006250,b=446193750,s=12.5kHz"))
        val reparsed = FreqmanParser.parse(serialized)
        assertEquals(FreqmanParser.DefaultBank, reparsed)
    }
}
