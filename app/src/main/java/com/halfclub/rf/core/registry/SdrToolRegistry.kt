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

            // Batch C Active Capture & Spectrum Tools
            MayhemAppEntry("ui_looking_glass_app", "Looking Glass", ToolCategory.Spectrum, "HackRF hardware 20 MS/s sweep up to 6 GHz", ToolMilestone.ActiveV01),
            MayhemAppEntry("ui_recon", "Recon / Search", ToolCategory.Spectrum, "Scan FreqMan ranges & auto-record hits", ToolMilestone.ActiveV01),
            MayhemAppEntry("ui_search", "Band Search", ToolCategory.Spectrum, "Peak-triggered FFT SNR search & dedupe", ToolMilestone.ActiveV01),
            MayhemAppEntry("scanner", "Channel Scanner", ToolCategory.Spectrum, "Bookmark scan list with squelch hold & priority", ToolMilestone.ActiveV01),
            MayhemAppEntry("signal_hunter", "Signal Hunter", ToolCategory.Spectrum, "RSSI rolling avg & bearing estimator", ToolMilestone.ActiveV01),
            MayhemAppEntry("foxhunt", "Foxhunt Tracker", ToolCategory.Spectrum, "Bearing logger & Geiger interval tracker", ToolMilestone.ActiveV01),
            MayhemAppEntry("detector_rx", "RF Detector", ToolCategory.Spectrum, "Baseline-calibrated RF energy alert log", ToolMilestone.ActiveV01),
            MayhemAppEntry("hopper", "Freq Hopper Monitor", ToolCategory.Spectrum, "Channel occupancy & hop-rate tracker", ToolMilestone.ActiveV01),
            MayhemAppEntry("ui_playlist", "IQ Replay / Playlist", ToolCategory.Capture, "Offline .ppl/IQ replay feed to RX decoders", ToolMilestone.ActiveV01, false),
            // Batch B Active RX Decoders (43 apps)
            MayhemAppEntry("analog_audio", "Analog Audio RX", ToolCategory.Rx, "WFM stereo/NFM/AM/USB/LSB audio demod", ToolMilestone.ActiveV01),
            MayhemAppEntry("fmradio", "FM Radio", ToolCategory.Rx, "Broadcast WFM receiver with stereo pilot", ToolMilestone.ActiveV01),
            MayhemAppEntry("rds_rx", "RDS RX", ToolCategory.Rx, "FM Radio Data System PI/PS/RT decoder", ToolMilestone.ActiveV01),
            MayhemAppEntry("tuner", "Tuner", ToolCategory.Rx, "Quick-tune narrowband/wideband receiver", ToolMilestone.ActiveV01),
            MayhemAppEntry("adsbrx", "ADS-B RX", ToolCategory.Rx, "1090 MHz Mode S/ADS-B CRC-24 aircraft RX", ToolMilestone.ActiveV01),
            MayhemAppEntry("ehs_rx", "Mode S EHS RX", ToolCategory.Rx, "1090 MHz Comm-B DF20/DF21 enhanced surveillance", ToolMilestone.ActiveV01),
            MayhemAppEntry("ais_rx", "AIS RX", ToolCategory.Rx, "162 MHz marine vessels & NMEA/CRC-16", ToolMilestone.ActiveV01),
            MayhemAppEntry("acars_rx", "ACARS RX", ToolCategory.Rx, "131.55 MHz aviation AM-MSK datalink", ToolMilestone.ActiveV01),
            MayhemAppEntry("vdl2_rx", "VDL Mode 2", ToolCategory.Rx, "136.975 MHz aviation D8PSK datalink", ToolMilestone.ActiveV01),
            MayhemAppEntry("aprs_rx", "APRS RX", ToolCategory.Rx, "144.8 / 144.39 MHz AX.25 packet beacons", ToolMilestone.ActiveV01),
            MayhemAppEntry("afsk_rx", "AFSK1200 RX", ToolCategory.Rx, "Bell 202 1200/2200 Hz NRZI frame RX", ToolMilestone.ActiveV01),
            MayhemAppEntry("kiss_tnc", "KISS TNC Bridge", ToolCategory.Rx, "KISS framing codec & AX.25 packet bridge", ToolMilestone.ActiveV01),
            MayhemAppEntry("pocsag_app", "POCSAG RX", ToolCategory.Rx, "512 / 1200 / 2400 baud BCH(31,21) paging", ToolMilestone.ActiveV01),
            MayhemAppEntry("flex_rx", "FLEX Pager RX", ToolCategory.Rx, "929 MHz 4-FSK alphanumeric paging RX", ToolMilestone.ActiveV01),
            MayhemAppEntry("two_tone_rx", "Two-Tone RX", ToolCategory.Rx, "Goertzel A/B fire & alert tone detector", ToolMilestone.ActiveV01),
            MayhemAppEntry("ui_sonde", "Radiosonde RX", ToolCategory.Rx, "RS41 / M10 / DFM weather balloon telemetry", ToolMilestone.ActiveV01),
            MayhemAppEntry("horus_rx", "Horus Binary RX", ToolCategory.Rx, "437 MHz 4-FSK HAB payload + CRC-16", ToolMilestone.ActiveV01),
            MayhemAppEntry("ui_btle_rx", "BTLE Packet RX", ToolCategory.Rx, "2.4 GHz BLE adv PDU, dewhiten & CRC-24", ToolMilestone.ActiveV01),
            MayhemAppEntry("ble_rx_app", "BLE Scanner RX", ToolCategory.Rx, "2.4 GHz BLE advertising monitor", ToolMilestone.ActiveV01),
            MayhemAppEntry("odid_rx", "OpenDroneID RX", ToolCategory.Rx, "EU/US drone BasicID & Location frames", ToolMilestone.ActiveV01),
            MayhemAppEntry("ui_subghzd", "Sub-GHz Decoder", ToolCategory.Rx, "315/433/868 MHz OOK/FSK burst decoder", ToolMilestone.ActiveV01),
            MayhemAppEntry("protoview", "ProtoView + .SUB", ToolCategory.Rx, "OOK/ASK/FSK pulse decoder & .sub parser", ToolMilestone.ActiveV01),
            MayhemAppEntry("ui_weatherstation", "Weather Stations", ToolCategory.Rx, "ISM temp/humidity sensors + CRC-8", ToolMilestone.ActiveV01),
            MayhemAppEntry("tpmsrx", "TPMS RX", ToolCategory.Rx, "315 / 433.92 MHz tire pressure sensors", ToolMilestone.ActiveV01),
            MayhemAppEntry("keyfob", "Keyfob Analyzer (RX)", ToolCategory.Rx, "Passive OOK/PWM keyfob timing analyzer", ToolMilestone.ActiveV01),
            MayhemAppEntry("ert", "ERT Utility Meters", ToolCategory.Rx, "915 MHz Itron SCM/IDM meter decoder", ToolMilestone.ActiveV01),
            MayhemAppEntry("wmbus_rx", "Wireless M-Bus", ToolCategory.Rx, "868 MHz utility meters (T1/C1) + CRC-16", ToolMilestone.ActiveV01),
            MayhemAppEntry("ui_sigfrx", "Sigfox UNB RX", ToolCategory.Rx, "868.13 MHz 100 bps DBPSK UNB frames", ToolMilestone.ActiveV01),
            MayhemAppEntry("nrf_rx", "nRF24 RX", ToolCategory.Rx, "2.4 GHz Enhanced ShockBurst + CRC-16", ToolMilestone.ActiveV01),
            MayhemAppEntry("antplus_rx", "ANT+ RX", ToolCategory.Rx, "2.457 GHz broadcast telemetry RX", ToolMilestone.ActiveV01),
            MayhemAppEntry("wifi_rx", "Wi-Fi Beacon RX", ToolCategory.Rx, "Passive 802.11 management/beacon parser", ToolMilestone.ActiveV01),
            MayhemAppEntry("ft8_rx", "FT8 / FT4 RX", ToolCategory.Rx, "Weak-signal HF/VHF 8-GFSK digital modes", ToolMilestone.ActiveV01),
            MayhemAppEntry("wspr_rx", "WSPR RX", ToolCategory.Rx, "Weak-signal propagation 4-FSK beacons", ToolMilestone.ActiveV01),
            MayhemAppEntry("rtty_rx", "RTTY RX", ToolCategory.Rx, "45.45 Bd ITA2 Baudot FSK teletype RX", ToolMilestone.ActiveV01),
            MayhemAppEntry("wefax_rx", "WEFAX RX", ToolCategory.Rx, "HF marine weather fax APT scanlines", ToolMilestone.ActiveV01),
            MayhemAppEntry("morse_radio", "CW / Morse RX", ToolCategory.Rx, "HF/VHF ITU CW dot/dash decoder", ToolMilestone.ActiveV01),
            MayhemAppEntry("sstvrx", "SSTV RX", ToolCategory.Rx, "VIS Robot36/Martin/Scottie image RX", ToolMilestone.ActiveV01),
            MayhemAppEntry("lrpt_rx", "Meteor-M LRPT", ToolCategory.Rx, "137.9 MHz CCSDS CADU QPSK weather sat", ToolMilestone.ActiveV01),
            MayhemAppEntry("noaaapt_rx", "NOAA APT RX", ToolCategory.Rx, "137.1 MHz APT weather satellite lines", ToolMilestone.ActiveV01),
            MayhemAppEntry("dab_rx", "DAB+ RX", ToolCategory.Rx, "Band III COFDM FIC/FIB broadcast RX", ToolMilestone.ActiveV01),
            MayhemAppEntry("epirb_rx", "EPIRB 406 RX", ToolCategory.Rx, "Passive 406 MHz COSPAS-SARSAT monitor", ToolMilestone.ActiveV01),
            MayhemAppEntry("subcarrx", "FM Subcarrier RX", ToolCategory.Rx, "67 / 92 kHz FM SCA Goertzel detector", ToolMilestone.ActiveV01),
            MayhemAppEntry("vor_rx", "VOR Bearing RX", ToolCategory.Rx, "Aviation VHF 30 Hz phase radial RX", ToolMilestone.ActiveV01),

            // Batch D Active Authorized TX (13 apps) & Specialized Passive RX (11 apps)
            MayhemAppEntry("ui_mictx", "Mic TX (PTT)", ToolCategory.Tx, "Amateur-band gated NFM/AM/SSB voice TX", ToolMilestone.ActiveV01),
            MayhemAppEntry("aprs_tx", "APRS TX", ToolCategory.Tx, "Amateur-band AX.25 position beacon TX", ToolMilestone.ActiveV01),
            MayhemAppEntry("sstvtx", "SSTV TX", ToolCategory.Tx, "Amateur-band Robot36/Martin/Scottie VIS TX", ToolMilestone.ActiveV01),
            MayhemAppEntry("siggen", "Signal Generator", ToolCategory.Tx, "CW/tone/sweep bench generator (low power)", ToolMilestone.ActiveV01),
            MayhemAppEntry("morse_tx", "Morse Keyer TX", ToolCategory.Tx, "Amateur-band CW keyer & beacon", ToolMilestone.ActiveV01),
            MayhemAppEntry("morseradiotx", "Morse Radio TX", ToolCategory.Tx, "Amateur-band CW text encoder preview", ToolMilestone.ActiveV01),
            MayhemAppEntry("rtty_tx", "RTTY TX", ToolCategory.Tx, "Amateur-band FSK ITA2 teletype TX", ToolMilestone.ActiveV01),
            MayhemAppEntry("waterfall_designer", "Waterfall Designer", ToolCategory.Tx, "Amateur-band spectral text/image TX", ToolMilestone.ActiveV01),
            MayhemAppEntry("soundboard", "Soundboard TX", ToolCategory.Tx, "Amateur-band audio clip PTT modulator", ToolMilestone.ActiveV01),
            MayhemAppEntry("mdc_tx", "MDC-1200 TX", ToolCategory.Tx, "Amateur/lab MSK ID burst encoder", ToolMilestone.ActiveV01),
            MayhemAppEntry("two_tone_pager", "Two-Tone Encoder", ToolCategory.Tx, "Lab/ham two-tone alert audio encoder", ToolMilestone.ActiveV01),
            MayhemAppEntry("ui_encoders", "OOK Encoders", ToolCategory.Tx, "Authorized ISM/lab OOK/Manchester encoder", ToolMilestone.ActiveV01),
            MayhemAppEntry("flippertx", "Flipper .sub TX", ToolCategory.Tx, "Authorized ISM/lab .sub RAW formatter", ToolMilestone.ActiveV01),
            MayhemAppEntry("tetra_rx", "TETRA Signaling", ToolCategory.Rx, "380-470 MHz cell/call signaling (no voice)", ToolMilestone.ActiveV01),
            MayhemAppEntry("iridium_rx", "Iridium RX", ToolCategory.Rx, "1.6 GHz DQPSK burst / ring-alert decoder", ToolMilestone.ActiveV01),
            MayhemAppEntry("gsm_rx", "GSM Energy Scan", ToolCategory.Rx, "Passive BCCH/ARFCN power scan", ToolMilestone.ActiveV01),
            MayhemAppEntry("umts_rx", "UMTS Energy Scan", ToolCategory.Rx, "Passive UARFCN power scan", ToolMilestone.ActiveV01),
            MayhemAppEntry("lte_rx", "LTE Energy Scan", ToolCategory.Rx, "Passive EARFCN/PSS energy scan", ToolMilestone.ActiveV01),
            MayhemAppEntry("nr_rx", "5G NR Energy Scan", ToolCategory.Rx, "Passive NR-ARFCN SSB energy scan", ToolMilestone.ActiveV01),
            MayhemAppEntry("fpv_rx", "FPV Video Monitor", ToolCategory.Rx, "5.8 GHz analog Raceband channel monitor", ToolMilestone.ActiveV01),
            MayhemAppEntry("fpv_detect", "FPV Detector", ToolCategory.Rx, "5.8 GHz analog FPV spike detector", ToolMilestone.ActiveV01),
            MayhemAppEntry("analogtv", "Analog TV Analyzer", ToolCategory.Rx, "PAL/NTSC HSync/VSync line analyzer", ToolMilestone.ActiveV01),
            MayhemAppEntry("tempest_rx", "TEMPEST Lab RX", ToolCategory.Rx, "Passive EM raster sync visualizer", ToolMilestone.ActiveV01),
            MayhemAppEntry("subghz_chat", "Sub-GHz Chat", ToolCategory.Rx, "CRC-16 framed ISM/ham text packets", ToolMilestone.ActiveV01),
            MayhemAppEntry("time_sink", "IQ Time Sink", ToolCategory.Utilities, "Real-time I/Q oscilloscope & constellation", ToolMilestone.ActiveV01, false),
            MayhemAppEntry("wardrivemap", "Wardrive Map", ToolCategory.Utilities, "Offline WiGLE CSV v1.4 logger & exporter", ToolMilestone.ActiveV01, false),
            MayhemAppEntry("remote", "Remote Control Bridge", ToolCategory.Utilities, "Local text command router (FREQ/SR/PEAK)", ToolMilestone.ActiveV01, false),
            MayhemAppEntry("rtl_tcp", "Network SDR", ToolCategory.Settings, "rtl_tcp, SpyServer & PlutoSDR iio:ip", ToolMilestone.PlannedV20, false),
        )
    }
}
