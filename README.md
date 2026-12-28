# HalfClubRF

**No-root Android SDR suite over USB OTG** — inspired by PortaPack Mayhem & All-Radio-Tools, built with **Kotlin + Jetpack Compose + Material 3 + C++20/NDK (16 KB page aligned)**.

> **Status:** MVP `v0.1.0` — local repository only (not pushed). See `../docs/MASTER_BLUEPRINT.md` and `../docs/ATTRIBUTION_NOTES.md`.

## What's Inside v0.1
- **Native C++20/NDK DSP Engine (`app/src/main/cpp/`):**
  - Lock-free cache-line-aligned SPSC ring buffer (`8 MB`)
  - Cooley-Tukey radix-2 FFT with Blackman-Harris window, DC removal, and `O(N)` 300-bin histogram noise-floor estimation
  - Buffered native IQ recorder supporting `.cs8` (`ci8`) and PortaPack Mayhem `.C16` (`ci16_le`)
  - Built-in synthetic RF test-IQ generator (works without hardware attached)
- **No-Root Android USB Host Driver (`core/usb/`):**
  - Auto-attach `usb_devices.xml` covering HackRF One / Jawbreaker / rad1o, Airspy, PlutoSDR, and 42 RTL-SDR VID/PIDs
  - High-depth **16 × 131 KB** async `UsbRequest` ring (2 MB in flight, 4× deeper than reference implementations)
  - Clean cancel → drain → close URB teardown (prevents `SIGABRT` on reopen)
  - Persistent calibration via DataStore (frequency, sample rate, LNA/VGA/AMP/TXVGA, bias-tee, **PPM**, converter offset, ITU region)
- **Field-Grade Compose UI (`core/ui/`, `apps/`):**
  - Themes: **Dynamic**, **Dark**, **AMOLED Black**, **Red Night-Vision**, **Light**
  - Scientific colormaps: **Turbo**, **Viridis**, **Magma**, **Classic**, **Night Red**
  - Zero-alloc ring-buffer waterfall, dB grid & frequency ruler, peak hold, continuous pinch-zoom & horizontal pan-to-retune
  - PortaPack `/FREQMAN/*.TXT` manager & Antenna Length Calculator
  - Mayhem-style category hub (`Spectrum`, `Capture`, `RX`, `TX`, `Utilities`, `Settings`) with roadmap badges
- **Typed Lifecycle Registry (`core/registry/`):**
  - Reflection-free `SdrToolController` + `ToolRegistry` guaranteeing clean `stopAll()` on detach/teardown

## Build & Test
```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest
```
Output APK: `app/build/outputs/apk/debug/app-debug.apk`
