# HalfClubRF

No-root Android SDR suite over USB-C/OTG (HackRF One / Jawbreaker / rad1o first; VID/PID filters ready for Airspy, PlutoSDR, and RTL-SDR). Built with Kotlin, Jetpack Compose (Material 3), and a C++20/NDK DSP core (16 KB page aligned).

## Status Summary

**`100 / 101` catalog entries active** (`rtl_tcp` network SDR planned for v2.0):

| Group | Active | Details |
| --- | --- | --- |
| Core v0.1 | 5 | Spectrum & Waterfall, IQ Capture, FREQMAN, Antenna Calc, Radio Settings |
| Batch A — Offline Utilities | 16 | File Manager + Share Sheet, IQ Trim, WAV Viewer, Notepad, Playlist Editor, OOK/`.sub` Editor, Audio Test, Metronome, Morse Practice, 5-band EQ, Password Gen, RF Calc, Field Calendar, Stopwatch, Bubble Level |
| Batch B — RX Decoders | 43 | Audio/Analog/RDS, ADS-B/EHS, AIS, ACARS/VDL2, APRS/AFSK/KISS, POCSAG/FLEX/Two-Tone, Radiosonde/Horus, BLE/OpenDroneID, Sub-GHz/ProtoView/Weather/TPMS/Keyfob (RX), ERT/wM-Bus/Sigfox, nRF24/ANT+/Wi-Fi, FT8/WSPR/RTTY/WEFAX/CW, SSTV/LRPT/NOAA/DAB+/EPIRB/SCA/VOR |
| Batch C — Capture/Recon/Analysis | 12 | IQ Replay/Playlist, Looking Glass, Recon, Band Search, Scanner, Signal Hunter, Foxhunt, RF Detector, Time Sink, Freq Hopper, Wardrive (WiGLE CSV), Remote Control Bridge |
| Batch D — TX & Specialized RX | 24 | 13 band/callsign-gated dry-run TX modules (`ui_mictx`, `aprs_tx`, `sstvtx`, `siggen`, `morse_tx`, `morseradiotx`, `rtty_tx`, `waterfall_designer`, `soundboard`, `mdc_tx`, `two_tone_pager`, `ui_encoders`, `flippertx`) + 11 passive specialized RX monitors (`tetra_rx`, `iridium_rx`, `gsm_rx`, `umts_rx`, `lte_rx`, `nr_rx`, `fpv_rx`, `fpv_detect`, `analogtv`, `tempest_rx`, `subghz_chat`) |

## Working Now

- **Native C++20/NDK engine:** Lock-free SPSC ring buffer, FFT + noise floor/peak stats, synthetic demo IQ generator, and `.cs8` / PortaPack `.C16` IQ recorder with `.TXT` + SigMF `.sigmf-meta` sidecars.
- **UI & Field Themes:** Dynamic Color, AMOLED Black, Red Night-Vision, Turbo/Viridis/Magma colormaps, pinch-zoom/pan spectrum & waterfall, DataStore-persisted tuning/gain/PPM/bias-tee settings.
- **Offline Utilities & Storage:** All 21 Utilities entries, `/FREQMAN/*.TXT` import/export, WiGLE CSV v1.4 export, Flipper `.sub` parser/editor, Android Share Sheet via `FileProvider`.
- **Decoders, Scanners & Dry-Run TX:** Frame parsers, CRCs/BCH/FEC helpers, controller lifecycles (`ToolRegistry`), replay-to-decoder feed, sweep stitching, beacon/baseband preview builders with strict `TxBandGuard` ham/ISM + callsign gating.
- **Automated Verification:** 39 JVM unit tests passing (0 failed, 0 skipped).

## Needs Real HackRF Hardware / Next Steps

- **Live USB OTG streaming:** High-depth async `UsbRequest` driver (`16 x 128 KB`) is implemented for HackRF One/Jawbreaker/rad1o, but end-to-end sample-rate stability, USB reconnect, and gain/bias-tee control require testing on physical hardware.
- **Live RF demodulation & audio:** Batch B/D decoders currently process framed bytes, synthetic demo packets, or offline replay chunks; full live IQ-to-audio (`AudioTrack`) and continuous RF symbol-sync pipelines (e.g., WFM/NFM/SSB audio, live ADS-B/AIS/POCSAG/FT8/LRPT) need field capture tuning.
- **Live TX output:** All 13 Batch D TX modules intentionally operate in **dry-run baseband preview mode** only; hardware TX path (`epOut`) is not armed.
- **Multi-SDR & Network backends:** Airspy, PlutoSDR, RTL-SDR USB drivers, and `rtl_tcp` / SpyServer (`v2.0`) are not yet implemented.
- **HackRF Pro VID/PID:** Verify exact USB descriptor on physical HackRF Pro hardware if distinct from `1d50:6089`.

## Build & Test

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

- Debug APK output: `app/build/outputs/apk/debug/app-debug.apk`
- Requirements: Android SDK 35, NDK `27.2.12479018`, CMake `3.22.1`, JDK 21, `minSdk 31`.
