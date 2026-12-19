# Architecture

PrintRev is split into three plain Kotlin modules that run and are tested on the JVM, and one Android
module that holds everything tied to the platform. Most of the logic that decides what ends up on the
paper lives in `core`, so it can be tested without a phone or a printer.

## Modules

| Module | What it holds | Tested |
|---|---|---|
| `core` | Pure Kotlin: paper sizes, capabilities, settings, page ranges, page layout (N-up, booklet, poster, photo grid, ID card, auto-pack, borderless bleed), print order, manual duplex planner, colour LUTs, ring-around & 24-patch camera CIEDE2000 solver, community printer DB, JSON settings backup | yes |
| `ipp` | IPP client on HP jipp: printer attributes, Print-Job / Validate-Job / Get-Job-Attributes / Cancel-Job, borderless strategies, PWG raster encoder, trust-on-first-use for ipps | yes, against a fake G3410 server |
| `scan` | eSCL and WSD (WS-Scan) clients | yes, against fake scanners |
| `app` | Android: discovery (mDNS & USB OTG), document rendering (PDF, images incl. HEIC, TXT/HTML, quick notes), banded side rasteriser, background print worker, Android `PrintService`, tiles/widget, Compose screens | on device |

Key files: `core/.../duplex/DuplexPlanner.kt`, `core/.../layout/Imposer.kt`, `ipp/.../IppPrinterClient.kt`,
`app/.../print/PrintEngine.kt`, `app/.../print/PrintWorker.kt`, `app/.../ui/`.

## Feature areas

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
6. **Colour**: calibration chart with live preview, ring-around calibration by eye (3 rounds), profiles per paper type and quality.
7. **Extras**: presets, print history with reprint.

## Not done yet (simplified on purpose or left for later)

- Hilt, Room and DataStore: replaced by a small manual container and JSON files (`AppContainer`, `JsonStore`).
- ICC v4 profiles (LittleCMS) and AGSL preview shaders (3D sRGB LUTs + camera CIEDE2000 calibration are built in).
- URF (AirPrint raster) output (PWG raster, JPEG and PDF are built in).
- Scanning over the USB cable (printing over USB works; the scanner is reached over eSCL/WSD on the network, or via camera document scan).
- Locked PDFs on Android 8 to 14 (the platform PDF renderer only takes passwords from Android 15).
- The G3410 duplex flip direction is a guess until the in-app test sheet confirms it.


## Scanning

The `scan` module (pure Kotlin, unit-tested against fake scanners) talks to the scanner built into the printer:

- **eSCL / AirScan** (`/eSCL/ScannerCapabilities`, `ScanJobs`, `NextDocument`) and **WSD / WS-Scan** (WS-Discovery on UDP 3702, then SOAP `CreateScanJob` / `RetrieveImage` with MTOM). The app probes the printer's address and uses whichever answers; Canon PIXMA G models differ, so both are supported.
- Scanned pages stack up in the Scan tab: reorder, rotate, delete, full-screen preview; camera and gallery photos can be added too (also the fallback when the scanner does not answer).
- Export: one PDF (JPEG pages stored without recompression, real paper size from the scan resolution), share, or save JPEGs to Pictures/PrintRev.
- Print and quick copy go through the normal queue. Two-sided printing of scans always uses the manual duplex wizard, because the G3410 cannot turn paper over by itself.
- "Two-sided original": the app asks for each sheet's front, then its back, so the stack is in print order.

On the Canon G3410 the scanner answers over WSD; its `CreateScanJob` needs a `JobInformation` element or it refuses the job.


## Since 0.3

- `core/layout/Geometry.kt` places one page on the sheet with a zoom and an offset in millimetres
  (hand placement). `Imposer` passes the settings through.
- `app/render/EditPipeline.kt` is the light editor: turn and flip, crop, one colour matrix, then the
  drawings and text. The screen preview uses the same matrix on the GPU, and saving renders the full size once.
- `app/render/CalChart.kt` draws the colour calibration chart and its small screen preview. Colour test
  pages are printed without a saved profile on top, see `PrintEngine`.
- `app/render/Templates.kt` draws the template pages at true size.

## Since 0.7

- `app/system/PrintRevPrintService.kt` is the Android print service. A job from another app is copied
  into `files/queue_files`, becomes a normal `QueueItem` (paper, colour, copies and page ranges mapped
  from Android's attributes) and the Android job is completed at once; PrintRev's own worker prints it.
  Its printer list is the saved printers plus a "PrintRev queue" entry that only queues.
- `app/system/AppActions.kt`, `Tiles.kt`, `QueueWidget.kt`: the tiles and the widget only open the app
  with an action (pick files, scan, open the queue); `MainActivity` turns the action into a tab or page.
  `PrintRevApp` refreshes the widget when the queue changes.
- `core/scan/DocumentDetector.kt` finds a page in a photo with plain arithmetic (blur, Otsu threshold,
  largest bright region, convex hull, largest quadrilateral), so no ML Kit or OpenCV is needed.
  `DocumentFilter.kt` evens out the paper light and applies document, grey or black-and-white looks.
  `app/scan/DocScan.kt` warps with `Matrix.setPolyToPoly` and works in strips to keep memory low.
- `app/scan/ScanAutoSave.kt` writes scans into a folder picked with the Storage Access Framework
  (one PDF rewritten as the stack changes, or one JPEG per page).
- `app/usb/`: IPP-over-USB (interface class 7/1/4). `UsbBridge` listens on 127.0.0.1 and relays one
  HTTP exchange at a time to the bulk endpoints with `core/net/HttpFraming.kt` (unit-tested), so the
  normal IPP client prints to `usb://vid-pid/serial` printers unchanged.
- `core/ink/InkCost.kt` estimates ink from the first side's CMYK coverage and Canon's ISO yields.
  `core/maintenance/Maintenance.kt` decides when the nozzle-check reminder is due; `MaintenanceWorker` runs daily.
- `SavedPrinter.defaultSettings` holds a printer's own starting settings, applied when it is chosen.
- `AppSettings.sheetPauseSeconds` makes `PrintWorker` send one sheet per job with a wait in between.
- Release signing reads `keystore.properties` or `PRINTREV_*` environment variables;
  `.github/workflows/release.yml` builds and publishes on a `v*` tag.

## Since 0.8

- `printers/*.json` + `core/printers/PrinterDb.kt` + `app/data/AssetPrinterDb.kt`: community printer
  profiles bundled into `assets/printers/` at build time (`syncPrinterDb`) and checked by `PrinterDbTest`.
  Supplies starting duplex paper paths, bottle page yields and localized notes, plus a privacy-safe
  `PrinterDb.buildReport` exporter on each printer card.
- `core/color/CameraCalibration.kt` + `TestPages.CAM_CAL`: pure-Kotlin 24-patch camera calibration.
  Each patch is surrounded by an unprinted paper-white ring; normalizing linear RGB by local paper white
  cancels ambient lamp colour temperature and spatial shadows, checks all 4 rotations, and solves
  `ColorAdjustments` by coordinate descent on CIEDE2000.
- `core/backup/SettingsBackup.kt`: portable JSON export/restore of printers, duplex calibration, colour
  profiles, presets, ink prices and theme preferences (stripping install-bound SAF tree permissions).
- Quick note / clipboard printing (`AppViewModel.addQuickNote`) and three additional true-scale templates
  (`CHECKLIST`, `WEEKLY`, `HANDWRITING`), plus `scripts/make-release-key.{ps1,sh}` and
  `-Pprintrev.unsigned=true` for reproducible F-Droid builds.

## Storage

No database. Settings, the queue and history are JSON files written by `JsonStore`, held in a small
manual container (`AppContainer`) instead of a DI framework. Files shared into the app are copied to
`files/queue_files` so they can still be read after the sharing app's permission ends.
