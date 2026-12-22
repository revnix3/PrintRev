<div align="center">

<img src="docs/images/icon.svg" width="104" alt="PrintRev icon">

# PrintRev

**Print and scan from your Android phone, without drivers.**

Made for the Canon PIXMA G3410, and works with most Wi-Fi and USB OTG printers that speak IPP Everywhere or Mopria.

[![Release](https://img.shields.io/github/v/release/weebos2/printrev?include_prereleases&label=release&color=C8102E)](https://github.com/revnix3/PrintRev/releases)
[![License: GPL v3](https://img.shields.io/badge/license-GPLv3-111114)](LICENSE)
![Android 8.0+](https://img.shields.io/badge/android-8.0%2B-3DDC84?logo=android&logoColor=white)
[![Build](https://github.com/weebos2/printrev/actions/workflows/build.yml/badge.svg)](https://github.com/weebos2/printrev/actions/workflows/build.yml)

[العربية](README_ar.md) · [Download](#download) · [Printers](printers/README.md) · [Changelog](CHANGELOG.md) · [Contributing](CONTRIBUTING.md)

</div>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.jpg" width="19%" alt="Print queue">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/11.jpg" width="19%" alt="Tools">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/9.jpg" width="19%" alt="Ink tanks">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/10.jpg" width="19%" alt="Template pages">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/8.jpg" width="19%" alt="Arabic, dark theme">
</p>

## About

PrintRev talks to the printer directly over your Wi-Fi (or a USB OTG cable) using IPP, the same protocol
desktop systems use for driverless printing. There is nothing to install on the printer side and nothing
leaves your network. It started as a tool for one Canon G3410 and grew into a full print and scan app.

## Features

**Printing**
- Finds printers on the network by itself (mDNS), or add one by its IP address. Printers that speak
  IPP-over-USB also work over a USB OTG cable.
- Community printer database ([`printers/`](printers/README.md)): bundled JSON profiles supply bottle yields,
  manual-duplex hints and practical notes, with one-tap privacy-safe report export from your printer card.
- Print from any app: PrintRev is an Android `PrintService`. Turn it on once in Android's print settings.
- Quick Settings tiles (print files, scan a document), a home-screen queue widget, and a **Quick note**
  button to type or paste clipboard text or checklists straight into the queue.
- A queue for many files at once: PDF (password-protected too on Android 15+), photos including HEIC, text and HTML,
  with one-tap preset chips and an active job badge on the navigation bar.
- Settings for all files, for one file, or for a group you pick. Options sit under folding sections,
  each with a one-line summary, so the page stays short.
- Borderless photos where the printer allows it, with a small edge extension to avoid white lines.
- 2 to 16 pages per sheet, booklet, poster across several sheets, photo and passport grids, ID card
  front and back on one page, plus manual drag-and-pinch placement on the sheet.
- Two-sided printing by hand, with a wizard, a 2-sheet calibration test, jam recovery, and an animated flip guide.
- Settings per printer, a numbered page picker, pause between sheets, print statistics, nozzle check with
  idle-days reminder, cost of one sheet from your ink and paper prices, and full JSON settings backup & restore.
- Ink tanks for printers that report no levels (like the Canon G series): read each tank from one or more
  photos, log refills per tank, and every job subtracts the ink measured from its own pages, by paper type,
  sheet size and quality.

**Editing and colour**
- An editor before printing: crop and straighten, light, shadows and highlights, colour, sharpen, paper
  filters, text in three faces, pen, highlighter, arrows and shapes, with undo, redo and hold-to-compare.
- Three ways to calibrate colour per paper type:
  1. **Camera calibration**: print the 24-patch target, photograph it in daylight (room light and shadows
     are cancelled from the paper-white gutters, no closed libraries), and auto-solve via CIEDE2000.
  2. **Calibration chart**: primary and 21-step brightness ramps, skin tones and your own photo, with live before/after sliders.
  3. **Guided ring-around**: pick the best of nine variations across three rounds.
- Ten true-scale template pages: lined, checklist, weekly planner, Cornell notes, graph, dots, isometric,
  handwriting staves, music staves and a millimetre ruler frame. Each kind keeps its own line colour,
  weight and pattern, with an optional title, note, page numbers, logo and a signature block (size, place,
  ink colour, name, title and date).

**Files and reading**
- A built-in PDF reader that reopens each file where you stopped, with sections, shelves you sort yourself,
  search, and a sepia or night look.
- Offline translation of PDFs, scans, photos and typed text. The page keeps its look: each line's translation
  sits right under it at the same width, or takes its place. Language packs download from this project's releases.
- File tools that never touch the original: watermark (words or a logo, placed by hand or repeated), sign, page
  numbers, merge, split, reorder, make smaller, PDF to images, add or remove a password.

**Scanning**
- Scans from the printer's glass over **eSCL (AirScan)** or **WSD (WS-Scan)**, whichever the printer answers.
- Scan documents with the camera: finds page edges on the phone (zero Google/proprietary libraries),
  lets you adjust corners, straightens perspective and cleans the paper for printing.
- Filters for every scanned page: original, clean paper, vivid, grey, black and white.
- Reorder and rotate pages, add gallery photos, export one PDF or JPEGs, print a copy, or auto-save every
  scan into a folder synced by Nextcloud or Syncthing.

**Look and feel**
- Arabic and English, laid out right-to-left in Arabic with IBM Plex Sans Arabic.
- Light, dark and pure black OLED themes, five palettes that tint the whole app, Material You colours on Android 12+,
  three corner styles, and a faint feather, dandelion or leaf drawing behind the tabs.
- Five fonts covering Arabic and Latin (Plex, Naskh, Tajawal, Lemonada, Marhey), and a side rail on tablets.

## Download

Get the signed APK from the [releases page](https://github.com/revnix3/PrintRev/releases) (Android 8.0+, about 19 MB for most phones: pick `arm64-v8a`).
Store metadata and reproducible unsigned builds are ready for **IzzyOnDroid** and **F-Droid**
(see [docs/fdroid/com.printrev.app.yml](docs/fdroid/com.printrev.app.yml) and [docs/RELEASING_ar.md](docs/RELEASING_ar.md)).

Release APKs are signed with the maintainer's release key and published automatically by GitHub Actions
(`.github/workflows/release.yml`) whenever a `v*` tag is pushed. If you are upgrading from an older
debug-signed build, export a backup in *Settings → Backup and restore* first, uninstall the old build once,
install the signed release, and restore your backup.

## Printers

Profiles live in [`printers/`](printers/README.md) and are validated automatically in CI:

| Printer | Print | Scan | Status | Notes |
|---|---|---|---|---|
| Canon PIXMA G3410 | yes | yes (WSD) | tested | Shows up as "G3010 series". Manual duplex. Borderless on photo paper. |
| Canon PIXMA G3420 / G3430 | IPP | eSCL | reference | GI-41 ink yields bundled; awaiting user report to promote to `reported`. |
| Epson EcoTank L3250 / ET-2810 | IPP | eSCL | reference | EcoTank 103 yields bundled; borderless up to 10×15 cm on photo paper. |
| HP Smart Tank 580 / 515 | IPP | eSCL | reference | GT53XL/GT52 yields bundled; manual duplex from rear tray. |
| Brother DCP-T520W / T720DW | IPP | eSCL | reference | BTD60BK/BT5000 yields bundled; T720DW has automatic duplex. |

Tried another printer? Tap **Share report** on your printer card in the app and open a
[printer report](https://github.com/weebos2/printrev/issues/new?template=printer_report.yml).

## Building & Release Signing

You need Android Studio (Ladybug or newer) with SDK 35, or JDK 17+ and the Android command-line tools.

```sh
git clone https://github.com/weebos2/printrev.git
cd printrev
./gradlew :app:assembleDebug                 # debug APK in app/build/outputs/apk/debug/
./gradlew :core:test :ipp:test :scan:test    # 101 pure-JVM unit tests, no device needed
```

To generate your permanent 4096-bit release key (stored safely outside the repo in `~/keys/printrev-release.jks`),
write `keystore.properties`, and get the Base64 secret for GitHub Actions:

```powershell
# Windows (PowerShell)
.\scripts\make-release-key.ps1

# Linux / macOS
sh ./scripts/make-release-key.sh
```

Then run `./gradlew :app:assembleRelease` (or push a tag like `v0.8.0` to let GitHub Actions test, sign,
verify that it is not debug-signed, checksum, and publish the GitHub Release). For F-Droid's unsigned build
mode, pass `-Pprintrev.unsigned=true`.

## Project layout

| Module | What is inside |
|---|---|
| `core` | Plain Kotlin: paper sizes, settings, layouts, duplex planner, colour LUTs & camera CIEDE2000 solver, printer DB, JSON backup |
| `ipp` | IPP client on top of [jipp](https://github.com/HPInc/jipp), PWG raster encoder, TOFU TLS |
| `scan` | eSCL (AirScan) and WSD (WS-Scan) scanning clients |
| `app` | Android: mDNS & USB OTG bridge, rendering, `PrintRevPrintService`, tiles/widget, camera scan, Compose UI |
| `printers` | Community printer profiles (`*.json`) bundled into the APK and checked by `PrinterDbTest` |

More detail in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Privacy

No account, no analytics, no ads, no proprietary SDKs. The app only talks to printers on your local network or USB cable.

## Contributing

Bug reports, printer reports, translations and pull requests are all welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) first.

## Credits

- [jipp](https://github.com/HPInc/jipp) by HP Inc., MIT licence
- [IBM Plex Sans Arabic](https://github.com/IBM/plex), SIL Open Font Licence
- [PDFBox-Android](https://github.com/TomRoush/PdfBox-Android) and [ONNX Runtime](https://github.com/microsoft/onnxruntime), Apache 2.0 and MIT
- Translation models: [quickmt](https://huggingface.co/quickmt) and [OPUS-MT](https://github.com/Helsinki-NLP/Opus-MT) (University of Helsinki), CC BY 4.0
- Text reader models: [PaddleOCR](https://github.com/PaddlePaddle/PaddleOCR), Apache 2.0
- Jetpack Compose and the AndroidX libraries, Apache 2.0

## Licence

PrintRev is free software under the [GNU General Public License v3.0](LICENSE).
You may use, study, share and change it; changed versions you share must stay under the same licence.
