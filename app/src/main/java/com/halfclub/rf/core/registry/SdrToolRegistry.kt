package com.halfclub.rf.core.registry

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ToolCategory(val label: String) {
    Spectrum("Spectrum"),
    Capture("Capture"),
    Rx("RX"),
    Tx("TX"),
    Utilities("Utilities"),
    Settings("Settings"),
}

enum class ToolMilestone(val badge: String) {
    ActiveV01("v0.1 Live"),
    PlannedV10("v1.0"),
    PlannedV20("v2.0"),
}

/**
 * Typed lifecycle contract for every SDR tool controller.
 * Replaces Java reflection (e.g., getRunning/getStarting lookups) and guarantees
 * deterministic cleanup on tab switch, USB unplug, or app backgrounding.
 */
interface SdrToolController {
    val toolId: String
    val displayName: String
    val category: ToolCategory
    val isRunning: StateFlow<Boolean>

    fun stop()
    fun release() = stop()
}

data class MayhemAppEntry(
    val id: String,
    val name: String,
    val category: ToolCategory,
    val description: String,
    val milestone: ToolMilestone,
    val requiresHardware: Boolean = true,
)

/**
 * Central, reflection-free registry owning active SDR tool controllers and
 * the Mayhem-inspired roadmap catalog.
 */
class ToolRegistry {
    private val controllers = LinkedHashMap<String, SdrToolController>()
    private val _activeToolId = MutableStateFlow<String?>(null)
    val activeToolId: StateFlow<String?> = _activeToolId.asStateFlow()

    fun register(controller: SdrToolController) {
        synchronized(controllers) {
            controllers[controller.toolId] = controller
        }
    }

    fun registeredIds(): Set<String> = synchronized(controllers) { controllers.keys.toSet() }

    /**
     * Marks [ownerId] as the exclusive radio holder and stops every other registered controller.
     */
    fun acquireRadio(ownerId: String) {
        val toStop = synchronized(controllers) {
            _activeToolId.value = ownerId
            controllers.values.filter { it.toolId != ownerId }
        }
        toStop.forEach { it.stop() }
    }

    /** Stops EVERY registered controller (tab switch, USB detach, foreground stop). */
    fun stopAll() {
        val all = synchronized(controllers) {
            _activeToolId.value = null
            controllers.values.toList()
        }
        all.forEach { it.stop() }
    }

    /** Final teardown when ViewModel/Application exits. */
    fun releaseAll() {
        val all = synchronized(controllers) {
            _activeToolId.value = null
            controllers.values.toList().also { controllers.clear() }
        }
        all.forEach { it.release() }
    }

    companion object {
        /** Curated Mayhem-style catalog mapped to phased HalfClubRF milestones. */
        val MayhemCatalog: List<MayhemAppEntry> = listOf(
            // v0.1 Live + Batch A Utilities
            MayhemAppEntry("spectrum", "Spectrum & Waterfall", ToolCategory.Spectrum, "Native C++20 FFT, Turbo/Viridis/Magma, pinch-zoom", ToolMilestone.ActiveV01, false),
            MayhemAppEntry("capture", "IQ Capture", ToolCategory.Capture, "Record .cs8 / PortaPack .C16 + .TXT + SigMF", ToolMilestone.ActiveV01, false),
            MayhemAppEntry("freqman", "Freq. Manager", ToolCategory.Utilities, "PortaPack /FREQMAN/*.TXT bank import & export", ToolMilestone.ActiveV01, false),
            MayhemAppEntry("antenna_calc", "Antenna Calculator", ToolCategory.Utilities, "λ, quarter-wave monopole & half-wave dipole", ToolMilestone.ActiveV01, false),
            MayhemAppEntry("fileman", "File Manager", ToolCategory.Utilities, "Browse/delete/share captures, banks & notes", ToolMilestone.ActiveV01, false),
            MayhemAppEntry("iq_trim", "IQ Trim", ToolCategory.Utilities, "Crop .C16 / .cs8 captures + update sidecars", ToolMilestone.ActiveV01, false),
            MayhemAppEntry("wav_view", "WAV Viewer", ToolCategory.Utilities, "Inspect PCM WAV headers & waveform peaks", ToolMilestone.ActiveV01, false),
            MayhemAppEntry("notepad", "Notepad", ToolCategory.Utilities, "Edit field notes & metadata files offline", ToolMilestone.ActiveV01, false),
            MayhemAppEntry("fileshare", "File Share", ToolCategory.Utilities, "Share files via Android Share Sheet (FileProvider)", ToolMilestone.ActiveV01, false),
            MayhemAppEntry("playlist_editor", "Playlist Editor", ToolCategory.Utilities, "Edit PortaPack replay .ppl playlists", ToolMilestone.ActiveV01, false),
            MayhemAppEntry("ook_editor", "OOK / .sub Editor", ToolCategory.Utilities, "Inspect & edit Flipper .sub pulse timelines", ToolMilestone.ActiveV01, false),
            MayhemAppEntry("audio_test", "Audio Test Gen", ToolCategory.Utilities, "Sine / square / triangle PCM tone generator", ToolMilestone.ActiveV01, false),
            MayhemAppEntry("metronome", "Metronome", ToolCategory.Utilities, "BPM click track & visual beat indicator", ToolMilestone.ActiveV01, false),
            MayhemAppEntry("morse_practice", "Morse Practice", ToolCategory.Utilities, "ITU CW trainer, encoder & WPM playback", ToolMilestone.ActiveV01, false),
            MayhemAppEntry("gfxeq", "Parametric EQ", ToolCategory.Utilities, "5-band biquad response curve & presets", ToolMilestone.ActiveV01, false),
            MayhemAppEntry("random_password", "Password Gen", ToolCategory.Utilities, "SecureRandom password & entropy bits", ToolMilestone.ActiveV01, false),
            MayhemAppEntry("calculator", "RF Calculator", ToolCategory.Utilities, "dBm/mW/Vrms, FSPL, VSWR & return loss", ToolMilestone.ActiveV01, false),
            MayhemAppEntry("calendar", "Field Log Calendar", ToolCategory.Utilities, "Date-indexed UTC/local field session logs", ToolMilestone.ActiveV01, false),
            MayhemAppEntry("stopwatch", "Stopwatch", ToolCategory.Utilities, "Monotonic field timer with lap logger", ToolMilestone.ActiveV01, false),
            MayhemAppEntry("level", "Bubble Level", ToolCategory.Utilities, "Accelerometer pitch/roll dish & mast level", ToolMilestone.ActiveV01, false),
            MayhemAppEntry("settings", "Radio Settings", ToolCategory.Settings, "HackRF gain, PPM, bias-tee, AMOLED & Night Red", ToolMilestone.ActiveV01, false),

            // v1.0 Planned Core Flagship
            MayhemAppEntry("looking_glass", "Looking Glass", ToolCategory.Spectrum, "HackRF hardware 20 MS/s sweep up to 6 GHz", ToolMilestone.PlannedV10),
            MayhemAppEntry("recon", "Recon / Search", ToolCategory.Spectrum, "Scan FreqMan ranges & auto-record hits", ToolMilestone.PlannedV10),
            MayhemAppEntry("scanner", "Channel Scanner", ToolCategory.Spectrum, "Bookmark scan list with squelch hold & priority", ToolMilestone.PlannedV10),
            MayhemAppEntry("replay", "IQ Replay / Playlist", ToolCategory.Capture, "Offline decoder replay + authorized-band TX", ToolMilestone.PlannedV10),
            MayhemAppEntry("analog_audio", "Analog Audio RX", ToolCategory.Rx, "WFM stereo/RDS, NFM, AM, USB/LSB + AudioTrack", ToolMilestone.PlannedV10),
            MayhemAppEntry("adsb_rx", "ADS-B RX", ToolCategory.Rx, "1090 MHz aircraft tracking & map overlay", ToolMilestone.PlannedV10),
            MayhemAppEntry("ais_rx", "AIS RX", ToolCategory.Rx, "162 MHz marine vessels & NMEA export", ToolMilestone.PlannedV10),
            MayhemAppEntry("aprs_rx", "APRS RX", ToolCategory.Rx, "144.8 / 144.39 MHz ham packet beacons", ToolMilestone.PlannedV10),
            MayhemAppEntry("pocsag_rx", "POCSAG RX", ToolCategory.Rx, "512 / 1200 / 2400 baud paging receiver", ToolMilestone.PlannedV10),
            MayhemAppEntry("sonde_rx", "Radiosonde RX", ToolCategory.Rx, "RS41 / M10 / DFM weather balloons + landing", ToolMilestone.PlannedV10),
            MayhemAppEntry("protoview", "ProtoView + .SUB", ToolCategory.Rx, "OOK/FSK pulse decoder & Flipper .sub viewer", ToolMilestone.PlannedV10),
            MayhemAppEntry("tpms_rx", "TPMS RX", ToolCategory.Rx, "315 / 433.92 MHz tire pressure sensors", ToolMilestone.PlannedV10),
            MayhemAppEntry("weather_rx", "Weather Stations", ToolCategory.Rx, "ISM sensors & rtl_433 protocol family", ToolMilestone.PlannedV10),
            MayhemAppEntry("odid_rx", "Drone Remote ID", ToolCategory.Rx, "EU/US OpenDroneID over BLE/Wi-Fi + SDR", ToolMilestone.PlannedV10),
            MayhemAppEntry("ft8_rx", "FT8 / FT4 RX", ToolCategory.Rx, "Weak-signal HF/VHF digital modes", ToolMilestone.PlannedV10),
            MayhemAppEntry("lrpt_rx", "Meteor-M LRPT", ToolCategory.Rx, "137 MHz weather satellite imagery + SGP4", ToolMilestone.PlannedV10),
            MayhemAppEntry("mictx", "Mic TX (PTT)", ToolCategory.Tx, "Amateur-band gated NFM/AM/SSB voice TX", ToolMilestone.PlannedV10),
            MayhemAppEntry("aprs_tx", "APRS TX", ToolCategory.Tx, "Amateur-band AX.25 position beacon TX", ToolMilestone.PlannedV10),
            MayhemAppEntry("sstv_tx", "SSTV TX", ToolCategory.Tx, "Amateur-band Robot36/Martin/Scottie image TX", ToolMilestone.PlannedV10),
            MayhemAppEntry("siggen", "Signal Generator", ToolCategory.Tx, "CW/tone/sweep bench generator (low power)", ToolMilestone.PlannedV10),
            MayhemAppEntry("time_sink", "IQ Time Sink", ToolCategory.Utilities, "Real-time I/Q oscilloscope & constellation", ToolMilestone.PlannedV10),

            // v2.0 Extended Parity
            MayhemAppEntry("tetra_rx", "TETRA Signaling", ToolCategory.Rx, "380-470 MHz cell/call signaling (no voice)", ToolMilestone.PlannedV20),
            MayhemAppEntry("dab_rx", "DAB+ RX", ToolCategory.Rx, "Band III OFDM digital broadcast radio", ToolMilestone.PlannedV20),
            MayhemAppEntry("vdl2_rx", "VDL Mode 2", ToolCategory.Rx, "136.9 MHz aviation digital datalink", ToolMilestone.PlannedV20),
            MayhemAppEntry("iridium_rx", "Iridium RX", ToolCategory.Rx, "1.6 GHz DQPSK burst / ring-alert decoder", ToolMilestone.PlannedV20),
            MayhemAppEntry("wmbus_rx", "Wireless M-Bus", ToolCategory.Rx, "868 MHz utility meters (T1/C1)", ToolMilestone.PlannedV20),
            MayhemAppEntry("kiss_tnc", "KISS TNC Bridge", ToolCategory.Rx, "TCP/BT KISS TNC interface for APRS apps", ToolMilestone.PlannedV20),
            MayhemAppEntry("vor_rx", "VOR RX", ToolCategory.Rx, "Aviation VHF radial demodulator", ToolMilestone.PlannedV20),
            MayhemAppEntry("morse_tx", "Morse Keyer TX", ToolCategory.Tx, "Amateur-band CW keyer & beacon", ToolMilestone.PlannedV20),
            MayhemAppEntry("rtty_tx", "RTTY TX", ToolCategory.Tx, "Amateur-band FSK teletype TX", ToolMilestone.PlannedV20),
            MayhemAppEntry("waterfall_art", "Waterfall Designer", ToolCategory.Tx, "Amateur-band spectral text/image TX", ToolMilestone.PlannedV20),
            MayhemAppEntry("rtl_tcp", "Network SDR", ToolCategory.Settings, "rtl_tcp, SpyServer & PlutoSDR iio:ip", ToolMilestone.PlannedV20, false),
        )
    }
}
