package com.halfclub.rf.apps.rx

import kotlin.math.abs

/** Decodes basic RDS group payload bytes into PI code, PTY, and ASCII PS/RT snippets. */
object RdsParser {
    data class RdsGroup(val piHex: String, val groupType: String, val pty: Int, val text: String)

    fun parse(bytes: ByteArray): RdsGroup? {
        if (bytes.size < 8) return null
        val blockA = ((bytes[0].toInt() and 0xFF) shl 8) or (bytes[1].toInt() and 0xFF)
        val blockB = ((bytes[2].toInt() and 0xFF) shl 8) or (bytes[3].toInt() and 0xFF)
        val groupNum = (blockB ushr 12) and 0xF
        val version = if (((blockB ushr 11) and 1) == 0) "A" else "B"
        val pty = (blockB ushr 5) and 0x1F
        val chars = StringBuilder()
        for (i in 4 until minOf(bytes.size, 12)) {
            val c = bytes[i].toInt() and 0x7F
            if (c in 32..126) chars.append(c.toChar())
        }
        return RdsGroup(
            piHex = "%04X".format(blockA),
            groupType = "$groupNum$version",
            pty = pty,
            text = chars.toString().trim(),
        )
    }
}

class AnalogAudioDecoder : RxDecoder {
    override val id = "analog_audio"
    override val name = "Analog Audio RX"
    override val defaultFreqHz = 145_500_000L
    override val defaultSampleRateHz = 2_000_000
    override val modulation = "NFM / WFM / AM / SSB"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        val env = RxDspBits.amEnvelopeCs8(bytes)
        val fm = RxDspBits.fmDiscriminateCs8(bytes)
        if (env.isEmpty()) return emptyList()
        val avgEnv = env.average().toFloat()
        val avgDev = if (fm.isEmpty()) 0f else fm.map(::abs).average().toFloat()
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "ANALOG",
                "Env=${"%.2f".format(avgEnv)} Dev=${"%.2f".format(avgDev)} rad",
                "Audio samples ready (${env.size} IQ pairs)",
                freqHz,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "ANALOG", "NFM Carrier Open · S9", "Squelch open, 12.5 kHz BW, audio path active", freqHz, -58f,
    )
}

class FmRadioDecoder : RxDecoder {
    override val id = "fmradio"
    override val name = "FM Radio"
    override val defaultFreqHz = 98_500_000L
    override val defaultSampleRateHz = 2_000_000
    override val modulation = "WFM Stereo"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        val fm = RxDspBits.fmDiscriminateCs8(bytes)
        if (fm.size < 32) return emptyList()
        val pilot = RxDspBits.goertzelPower(fm, 200_000.0, 19_000.0)
        val stereo = pilot > 1.0
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "WFM",
                if (stereo) "Stereo Pilot Locked (19 kHz)" else "Mono FM Signal",
                "Pilot energy=${"%.1f".format(pilot)}",
                freqHz,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "WFM", "98.5 MHz · Stereo Locked", "19 kHz pilot +50 us de-emphasis", freqHz, -42f,
    )
}

class RdsRxDecoder : RxDecoder {
    override val id = "rds_rx"
    override val name = "RDS / RBDS RX"
    override val defaultFreqHz = 98_500_000L
    override val defaultSampleRateHz = 2_000_000
    override val modulation = "WFM 57 kHz BPSK"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        val g = RdsParser.parse(bytes) ?: return emptyList()
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "RDS",
                "PI=${g.piHex} Grp=${g.groupType} PTY=${g.pty} ${g.text}".trim(),
                "Raw: ${RxDspBits.toHex(bytes)}",
                freqHz,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "RDS", "PI=F201 PS='HALFCLUB' Grp=0A", "RT: HalfClubRF Native SDR Receiver", freqHz, -46f,
    )
}

class TunerDecoder : RxDecoder {
    override val id = "tuner"
    override val name = "Tuner"
    override val defaultFreqHz = 144_800_000L
    override val defaultSampleRateHz = 2_000_000
    override val modulation = "Fine Zero-Beat"

    override fun decodeFrame(bytes: ByteArray, freqHz: Long): List<RxPacket> {
        val fm = RxDspBits.fmDiscriminateCs8(bytes)
        if (fm.isEmpty()) return emptyList()
        val meanDelta = fm.average()
        val errHz = meanDelta / (2.0 * Math.PI) * defaultSampleRateHz
        return listOf(
            RxPacket(
                System.currentTimeMillis(),
                "TUNER",
                "Offset ${"%+.0f".format(errHz)} Hz",
                "Use offset to calibrate crystal PPM",
                freqHz,
            ),
        )
    }

    override fun demoPacket(freqHz: Long) = RxPacket(
        System.currentTimeMillis(), "TUNER", "Offset -140 Hz (Δ -0.97 ppm)", "Centered within 200 Hz lock band", freqHz, -55f,
    )
}
