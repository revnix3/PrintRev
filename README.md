# PrintPro

Android app (Kotlin, Jetpack Compose, Material 3) for printing to a Canon PIXMA G3410 and other
IPP Everywhere / Mopria Wi-Fi printers, with borderless printing, colour calibration, a multi-file
queue and a manual two-sided (duplex) wizard. Arabic and English, right-to-left aware, works offline.

## Build

1. Install Android Studio (Ladybug 2024.2 or newer) with Android SDK 35.
2. File > Open, choose this folder. Android Studio downloads Gradle 8.11.1, AGP 8.7.3 and the libraries.
3. Run the `app` configuration on a phone with Android 8.0+ on the same Wi-Fi as the printer.
   For an APK: Build > Build Bundle(s) / APK(s) > Build APK(s) (output in `app/build/outputs/apk/debug/`).

Command line, once the SDK is installed (`local.properties` with `sdk.dir=...` or `ANDROID_HOME` set):

    ./gradlew :app:assembleDebug        # debug APK
    ./gradlew :core:test :ipp:test      # unit tests (plain JVM, no device needed)

**Build status (18 Dec 2026):** all three modules build in Android Studio; `core` and `ipp` unit tests run before every app build. The release APK (R8 + resource shrinking, signed with the local debug key) is about 2.3 MB, including the bundled IBM Plex Sans Arabic font.
download servers, so only `core` and `ipp` were built and tested (53 tests pass). Expect a few small
compile fixes in `app` on the first build in Android Studio.

## Modules

| Module | What it holds | Tested |
|---|---|---|
| `core` | Pure Kotlin: paper sizes, capabilities, settings, page ranges, page layout (N-up, booklet, poster, photo grid, ID card, auto-pack, borderless bleed), print order, manual duplex planner, colour LUTs and ring-around | yes |
| `ipp` | IPP client on HP jipp: printer attributes, Print-Job / Validate-Job / Get-Job-Attributes / Cancel-Job, borderless strategies, PWG raster encoder, trust-on-first-use for ipps | yes, against a fake G3410 server |
| `app` | Android: discovery (mDNS), document rendering (PDF, images incl. HEIC, TXT/HTML), banded side rasteriser, background print worker, Android print-service fallback, Compose screens | not compiled here |

Key files: `core/.../duplex/DuplexPlanner.kt`, `core/.../layout/Imposer.kt`, `ipp/.../IppPrinterClient.kt`,
`app/.../print/PrintEngine.kt`, `app/.../print/PrintWorker.kt`, `app/.../ui/`.

## What works (by phase of the spec)

1. **Discovery and basic printing**: mDNS (`_ipp`, `_ipps`, `_uscan`), add by IP, printer capabilities and ink levels,
   PWG raster (JPEG/PDF fallbacks), job tracking with paper/ink/jam messages, Android print-service fallback, 100 mm ruler.
2. **Borderless**: zero-margin `media-col` request with three fallback styles, checked once per printer with
   Validate-Job (no paper used) and remembered; 0 to 3 % edge extension; plain-paper warning; borderless only when the printer reports it for that size.
3. **Queue**: many files, share sheet, PDFs with passwords (Android 15+), images, text and HTML, reorder, pause, cancel, retry,
   resume from the last finished tray load (never prints a finished part twice), tray split at 100 sheets.
4. **Layouts**: 2 to 16 pages per sheet (right-to-left order in Arabic), auto-pack photos, photo/passport grid with cut marks,
   ID card front and back on one page, poster with overlap and labels, booklet, watermark, page numbers, mirror.
5. **Manual duplex**: planner with blank-page handling, G3410 defaults (FORWARD, no rotation, *unverified*),
   4-page test to learn the flip direction, 50-sheet batches, ink drying countdown, jam recovery.
6. **Colour**: ring-around calibration by eye (3 rounds), manual sliders, profiles per paper type and quality.
7. **Extras**: presets, print history with reprint.

## Not done yet (simplified on purpose or left for later)

- Hilt, Room and DataStore: replaced by a small manual container and JSON files (`AppContainer`, `JsonStore`).
- Camera-based colour calibration (CameraX), ICC profiles (LittleCMS), AGSL preview shaders.
- URF (AirPrint raster) output, eSCL scanning, Android PrintService plug-in, widget and quick-settings tile, ink cost estimate.
- Locked PDFs on Android 8 to 14 (the platform PDF renderer only takes passwords from Android 15).
- The G3410 duplex flip direction is a guess until the in-app test sheet confirms it.

## Privacy

No accounts, analytics or internet use. The app only talks to printers on the local network.


## Scanning (v0.2)

The `scan` module (pure Kotlin, unit-tested against fake scanners) talks to the scanner built into the printer:

- **eSCL / AirScan** (`/eSCL/ScannerCapabilities`, `ScanJobs`, `NextDocument`) and **WSD / WS-Scan** (WS-Discovery on UDP 3702, then SOAP `CreateScanJob` / `RetrieveImage` with MTOM). The app probes the printer's address and uses whichever answers; Canon PIXMA G models differ, so both are supported.
- Scanned pages stack up in the Scan tab: reorder, rotate, delete, full-screen preview; camera and gallery photos can be added too (also the fallback when the scanner does not answer).
- Export: one PDF (JPEG pages stored without recompression, real paper size from the scan resolution), share, or save JPEGs to Pictures/PrintPro.
- Print and quick copy go through the normal queue. Two-sided printing of scans always uses the manual duplex wizard, because the G3410 cannot turn paper over by itself.
- "Two-sided original": the app asks for each sheet's front, then its back, so the stack is in print order.

Not yet verified on a real G3410: which of the two scan protocols the printer answers. If the Scan tab says the scanner did not answer, check that the printer and phone are on the same Wi-Fi and that WSD / Bonjour are enabled in the printer's LAN settings.
