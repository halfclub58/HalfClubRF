# HalfClubRF — Mayhem App Porting Plan (Batches A–D)

Source baseline: **150 unique PortaPack Mayhem apps** (see `../docs/MASTER_BLUEPRINT.md`: ~36 Yes, ~24 Partial, ~90 No vs All-Radio-Tools v1.30).  
Already live in **v0.1**: `spectrum_analysis` / `spec_an`, `capture`, `freqman`, `antenna_length`, `settings`, `about` (**6 apps**).  
Excluded (**Skip**): 10 games (`battleship`, `blackjack`, `breakout`, `dinogame`, `doom`, `game2048`, `snake`, `spaceinv`, `tetris`, `spainter`), 19 HW-only PortaPack STM32/LPC/LCD tools (`ui_debug`, `ui_battinfo`, `ui_debug_max17055`, `mcu_temperature`, `ui_touch_calibration`, `lcd_gamma`, `ui_flash_utility`, `ui_dfu_menu`, `hard_reset`, `sd_wipe`, `ui_bmp_file_viewer`, `ui_ss_viewer`, `font_viewer`, `app_manager`, `extsensors`, `debug_pmem`, `ui_modemsetup`, `ble_comm_app`, `sdusb`), and 24 restricted/illegal TX tools (`adsbtx`, `gpssim`, `gps_tx`, `epirb_tx`, `jammer`, `blespam`, `ble_tx_app`, `cvs_spam`, `wifi_tx`, `keeloqtx`, `secplustx`, `ookbrute`, `ui_touchtunes`, `bht_tx`, `lcr`, `lge`, `tv_tx`, `shoppingcart_lock`, `coasterp`, `adult_toys_controller`, `p25_tx`, `pocsag_tx`, `flex_tx`, `same_tx`, `vor_tx`, `tpms_tx`/`tpmstx`, `antplus_tx`, `rds_tx`).  
Remaining **target apps to port across Batches A–D: 95 apps** (16 + 43 + 12 + 24 = 95).

---

## Batch A — Pure UI / Offline Utilities, Generators & File Managers (**16 apps**)
Zero live RF required to build and unit-test.

| App Name | Target Package | Complexity |
| --- | --- | --- |
| `ui_fileman` (File Manager + SAF) | `apps/utilities/fileman` | M |
| `ui_iq_trim` (IQ Trim `.C16`/`.cs8`/SigMF) | `apps/capture/iqtrim`, `cpp/iq_trim.cpp` | M |
| `wav_view` (WAV Waveform Viewer) | `apps/utilities/wavview` | S |
| `ui_text_editor` (Notepad / Metadata Editor) | `apps/utilities/notepad` | S |
| `fileshare` (Android Share Sheet helper) | `apps/utilities/fileshare` | S |
| `playlist_editor` (Replay Playlist Editor) | `apps/capture/playlist` | S |
| `ook_editor` (Offline `.sub`/OOK Editor) | `apps/utilities/ookeditor` | M |
| `audio_test` (Tone/Audio Test Generator) | `apps/utilities/audiotest` | S |
| `metronome` (BPM Metronome) | `apps/utilities/metronome` | S |
| `morse_practice` (CW Trainer) | `apps/utilities/morse` | S |
| `gfxeq` (Parametric Audio EQ UI/DSP) | `core/dsp/audio`, `apps/utilities/eq` | M |
| `random_password` (CSPRNG Password Gen) | `apps/utilities/password` | S |
| `calculator` (RF/dB/Unit Calculator) | `apps/utilities/calc` | S |
| `calendar` / `stopwatch` (Field Timer & Log) | `apps/utilities/timer` | S |
| `level` (Phone Accelerometer Bubble Level) | `apps/utilities/level` | S |

## Batch B — Standard RX Decoders (**43 apps**)
Unit-testable with synthetic & offline `.C16`/`.cs8`/SigMF captures.

| App Name | Target Package | Complexity |
| --- | --- | --- |
| `analog_audio`, `fmradio`, `rds_rx`, `tuner` | `apps/rx/audio`, `cpp/demod_analog.cpp` | L |
| `adsbrx`, `ehs_rx` (1090 MHz ADS-B + Mode S Comm-B) | `apps/rx/adsb`, `cpp/adsb_demod.cpp` | L |
| `ais_rx` (162 MHz Marine) | `apps/rx/ais` | M |
| `aprs_rx`, `afsk_rx`, `kiss_tnc` | `apps/rx/aprs` | M |
| `acars_rx`, `vdl2_rx` | `apps/rx/aviation` | M |
| `pocsag_app`, `flex_rx`, `two_tone_rx` | `apps/rx/pagers` | M |
| `ui_sonde`, `horus_rx` (Radiosondes) | `apps/rx/sondes` | M |
| `ui_btle_rx`, `ble_rx_app`, `odid_rx` | `apps/rx/ble`, `apps/rx/remoteid` | M |
| `ui_subghzd`, `protoview`, `ui_weatherstation`, `tpmsrx`, `keyfob` | `apps/rx/subghz` | L |
| `ert`, `wmbus_rx`, `ui_sigfrx` | `apps/rx/meters` | M |
| `nrf_rx`, `antplus_rx`, `wifi_rx` | `apps/rx/ism24` | M |
| `ft8_rx`, `wspr_rx`, `rtty_rx`, `wefax_rx`, `morse_radio` | `apps/rx/hf` | L |
| `sstvrx`, `lrpt_rx`, `noaaapt_rx`, `dab_rx` | `apps/rx/media` | L |
| `epirb_rx`, `subcarrx`, `vor_rx` | `apps/rx/special` | M |

*(Note: grouped entries represent 43 Mayhem apps total.)*

## Batch C — Capture/Replay, Recon, Scanner & Signal Analysis (**12 apps**)

| App Name | Target Package | Complexity |
| --- | --- | --- |
| `ui_playlist` (IQ Replay / Offline Decoder Feed) | `apps/capture/replay`, `cpp/iq_reader.cpp` | L |
| `ui_looking_glass_app` (HackRF 20 MS/s Sweep) | `apps/spectrum/lookingglass` | M |
| `ui_recon` (Band Recon + Auto-Record) | `apps/spectrum/recon` | L |
| `ui_search` (Peak-Triggered Band Search) | `apps/spectrum/search` | M |
| `scanner` (Bookmark Priority Scanner) | `apps/spectrum/scanner` | M |
| `signal_hunter`, `foxhunt` (RSSI/Bearing Hunter) | `apps/spectrum/hunter` | M |
| `detector_rx` (RF Energy / Bug Detector) | `apps/spectrum/detector` | M |
| `time_sink` (Real-time I/Q Oscilloscope) | `apps/utilities/timesink` | M |
| `hopper` (Freq Hopper Monitor) | `apps/spectrum/hopper` | S |
| `wardrivemap` (OSMDroid + WiGLE CSV) | `apps/utilities/wardrive` | L |
| `remote` (LAN/USB Control Bridge) | `apps/utilities/remote` | M |

## Batch D — TX (Authorized Only) & Specialized/Niche RX (**24 apps**)

| App Name | Target Package | Complexity |
| --- | --- | --- |
| `ui_mictx` (PTT NFM/AM/SSB, amateur-gated) | `apps/tx/mictx`, `cpp/tx_mod.cpp` | L |
| `aprs_tx` (AX.25 Beacon, callsign-gated) | `apps/tx/aprs` | M |
| `sstvtx` (Robot36/Martin/Scottie, callsign-gated) | `apps/tx/sstv` | M |
| `siggen` (CW/Tone/Sweep Bench Generator) | `apps/tx/siggen` | S |
| `morse_tx`, `morseradiotx`, `rtty_tx` (amateur-gated) | `apps/tx/digital` | M |
| `waterfall_designer`, `soundboard`, `mdc_tx`, `two_tone_pager` | `apps/tx/misc` | M |
| `ui_encoders`, `flippertx` (authorized ISM/lab only) | `apps/tx/ook` | M |
| `tetra_rx` (signaling only), `iridium_rx` | `apps/rx/trunked`, `apps/rx/sat` | L |
| `gsm_rx`, `umts_rx`, `lte_rx`, `nr_rx` (broadcast/energy scan) | `apps/rx/cellular` | L |
| `fpv_rx`, `fpv_detect`, `analogtv` | `apps/rx/video` | M |
| `tempest_rx`, `subghz_chat` | `apps/rx/experimental` | L |
