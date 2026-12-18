<div align="center">

<img src="docs/images/icon.svg" width="104" alt="PrintRev icon">

# PrintRev

**Print and scan from your Android phone, without drivers.**

Made for the Canon PIXMA G3410, and works with most Wi-Fi printers that speak IPP Everywhere or Mopria.

[![Release](https://img.shields.io/github/v/release/weebos2/printrev?include_prereleases&label=release&color=C8102E)](https://github.com/weebos2/printrev/releases)
[![License: GPL v3](https://img.shields.io/badge/license-GPLv3-111114)](LICENSE)
![Android 8.0+](https://img.shields.io/badge/android-8.0%2B-3DDC84?logo=android&logoColor=white)
[![Build](https://github.com/weebos2/printrev/actions/workflows/build.yml/badge.svg)](https://github.com/weebos2/printrev/actions/workflows/build.yml)

[العربية](README_ar.md) · [Download](#download) · [Changelog](CHANGELOG.md) · [Contributing](CONTRIBUTING.md)

</div>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.jpg" width="19%" alt="Print queue">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.jpg" width="19%" alt="Print settings">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.jpg" width="19%" alt="Colour calibration">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.jpg" width="19%" alt="Editor">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/8.jpg" width="19%" alt="Dark theme">
</p>

## About

PrintRev talks to the printer directly over your Wi-Fi using IPP, the same protocol desktop systems use
for driverless printing. There is nothing to install on the printer side and nothing leaves your network.
It started as a tool for one Canon G3410 and grew into a full print and scan app.

## Features

**Printing**
- Finds printers on the network by itself (mDNS), or add one by its IP address.
- A queue for many files at once: PDF (password-protected too), photos including HEIC, text and HTML.
- Settings for all files, for one file, or for a group you pick. Options sit under folding sections,
  each with a one-line summary, so the page stays short.
- Borderless photos where the printer allows it, with a small edge extension to avoid white lines.
- 2 to 16 pages per sheet, booklet, poster across several sheets, photo and passport grids, ID card
  front and back on one page.
- Move and resize a page on the sheet by hand, with a live preview.
- Two-sided printing by hand, with a wizard that tells you how to put the stack back in.
- Pause, resume, cancel. A restart never prints a finished part twice.

**Editing and colour**
- A light editor before printing: crop, turn, light and colour, text and drawing.
- Colour calibration: print a chart with ramps of each primary, a brightness ramp, skin tones and your
  own photo, then tune with sliders and a before/after preview. Profiles are kept per paper type.
- Template pages: lined, graph, dots, isometric, music, Cornell notes and a ruler frame.

**Scanning**
- Scans from the printer's glass over eSCL (AirScan) or WSD, whichever the printer answers.
- Reorder and rotate pages, add camera or gallery photos, export one PDF or JPEGs, or print a copy.

**Look and feel**
- Arabic and English, laid out right-to-left in Arabic.
- Light, dark and pure black themes, five palettes, Material You colours on Android 12+, three corner styles.

## Download

Get the APK from the [releases page](https://github.com/weebos2/printrev/releases).
Android 8.0 or newer. The APK is about 2.5 MB.

Release APKs are currently signed with the maintainer's own key. If you build it yourself, uninstall the
release first, since Android will not update an app signed with a different key.

## Printers

| Printer | Print | Scan | Notes |
|---|---|---|---|
| Canon PIXMA G3410 | yes | yes (WSD) | Shows up as "G3010 series". Two-sided by hand only. Borderless on photo paper. |
| Other IPP Everywhere / Mopria printers | should work | eSCL or WSD | Not tested yet. Reports are welcome. |

If you try it with another printer, please open a
[printer report](https://github.com/weebos2/printrev/issues/new?template=printer_report.yml).
It helps more than anything else.

## Building

You need Android Studio (Ladybug or newer) with SDK 35, or JDK 17 and the Android command line tools.

```sh
git clone https://github.com/weebos2/printrev.git
cd printrev
./gradlew :app:assembleDebug                 # debug APK in app/build/outputs/apk/debug/
./gradlew :core:test :ipp:test :scan:test    # unit tests, plain JVM, no device needed
```

For a release build use `./gradlew :app:assembleRelease`. In Android Studio, run that Gradle task
rather than the Run button: Run adds `testOnly`, and phones refuse to install such an APK by hand.

## Project layout

| Module | What is inside |
|---|---|
| `core` | Plain Kotlin: paper sizes, settings, page layout, two-sided planning, colour tables |
| `ipp` | IPP client on top of [jipp](https://github.com/HPInc/jipp), PWG raster encoder |
| `scan` | eSCL and WSD scanning clients |
| `app` | Android: discovery, rendering, the print worker and the Compose screens |

More detail in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Privacy

No account, no analytics, no ads. The app only talks to printers on your local network.

## Contributing

Bug reports, printer reports, translations and pull requests are all welcome.
Read [CONTRIBUTING.md](CONTRIBUTING.md) first.

## Credits

- [jipp](https://github.com/HPInc/jipp) by HP Inc., MIT licence
- [IBM Plex Sans Arabic](https://github.com/IBM/plex), SIL Open Font Licence
- Jetpack Compose and the AndroidX libraries, Apache 2.0

## Licence

PrintRev is free software under the [GNU General Public License v3.0](LICENSE).
You may use, study, share and change it; changed versions you share must stay under the same licence.
