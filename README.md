# HalfClubRF

No-root Android SDR app over USB-C/OTG (HackRF One first), built with C++20/NDK + Kotlin/Jetpack Compose.

## v0.1 Supports
- **USB OTG Architecture:** No-root Android USB Host API with 16 x 131 KB async buffer ring (HackRF One/Jawbreaker/rad1o, plus Airspy/PlutoSDR/RTL-SDR VID/PID auto-attach filters)
- **Native DSP Engine:** C++20/NDK (`arm64-v8a`, `armeabi-v7a`, `x86_64`, 16 KB page aligned) with 8 MB lock-free SPSC ring buffer, radix-2 FFT, Blackman-Harris window, and `O(N)` histogram noise-floor estimate
- **Spectrum & Waterfall UI:** Jetpack Compose + Material 3 with AMOLED Black, Red Night-Vision, Dark, Light, and Dynamic themes; Turbo/Viridis/Magma/Classic/Night-Red colormaps; dB grid, frequency ruler, peak hold, continuous pinch-zoom/pan, VFO keypad
- **IQ Recording & Formats:** Native `.cs8` and PortaPack `.C16` recording with automatic `.TXT` sidecar and SigMF v1.2.0 `.sigmf-meta` JSON; PortaPack `/FREQMAN/*.TXT` bank manager (add/delete/tune/import/export)
- **Offline Utilities & Registry:** Antenna length calculator, persistent DataStore radio calibration (gain, PPM, converter offset, bias-tee, ITU region), typed `SdrToolController` lifecycle registry
- **Demo Mode:** Synthetic RF test-IQ generator works without hardware attached
- **Tests:** 12/12 unit tests passing (`FrequencyMathTest`, `FreqmanParserTest`, `SigMfWriterTest`, `ToolRegistryLifecycleTest`)

## Docs
- `docs/PORTING_PLAN.md` — 4-batch porting plan for the 150-app PortaPack Mayhem parity matrix
- Master Blueprint & parity matrix maintained in workspace `../docs/MASTER_BLUEPRINT.md`

## Build
```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest
```
