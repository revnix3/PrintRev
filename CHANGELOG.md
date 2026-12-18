# Changelog

All notable changes to PrintRev are listed here. Dates are in YYYY-MM-DD.
The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow
[Semantic Versioning](https://semver.org/) (still 0.x, so settings files may change between versions).

## [Unreleased]

### Fixed
- The first tap on a calibration slider could throw it to the far end, because the Reset button
  appeared under the finger and pushed the slider down.
- Slider labels and section summaries in calibration could differ by one.
- "1 pages" and "1 sides on 1 sheets": counts now read "Pages: 1" and "Sides: 1 · sheets: 1".

## [0.4.0] - 2026-12-18

### Added
- Print settings can apply to all files, to one file, or to a group of files you tick.
- Print settings are grouped under folding sections (paper, quality, pages, layout, extras, two-sided),
  each with a one-line summary of what is set.
- Hand placement: move and resize the page on the sheet by dragging and pinching, or with buttons in
  1 mm and 5 mm steps. Open it by tapping the preview.
- Light editor for pictures and pages: crop with ratio presets, turn and mirror, brightness, contrast,
  saturation and warmth with presets, text, freehand drawing with a highlighter, undo.
  An edited PDF page is added to the queue as a picture after its file, so the PDF stays untouched.
- Colour calibration chart: ramps of cyan, magenta, yellow, red, green, blue and black, a 21-step
  brightness ramp, skin tones, and optionally your own photo. Sliders for brightness, contrast,
  mid-tones, black depth, saturation and each channel, with a before/after preview on screen.

### Changed
- The old colour screen is replaced by the calibration screen. The guided "pick the best of nine"
  route is still there under its own section, and its result can be fine-tuned with the sliders.
- Hand placement draws over the settings page, so its buttons stay clear of the navigation bar.

### Fixed
- Colour test pages were printed with the saved colour profile applied on top, so the correction
  counted twice.
- The settings preview could show an older render when settings changed quickly.

## [0.3.0] - 2026-12-18

### Added
- New name, PrintRev, and a new icon: a crow feather that ends in a pen nib, with a drop of red ink.
- Appearance settings: system, light or dark theme; five palettes (red ink, crow blue, moss, sepia,
  graphite); Material You colours on Android 12+; pure black for OLED screens; three corner styles.
- Template pages: lined, graph, dots, isometric, music staves, Cornell notes and a ruler frame, drawn
  at true size for A4, Letter or A5.
- Finished and cancelled jobs move into a "Completed" section that folds away.

### Changed
- Package and application id are now `com.printrev.app`. This is a new app for Android, so 0.2
  must be uninstalled by hand.
- Calmer cards with a single colour instead of two-colour gradients.

### Fixed
- Scanning on the Canon G3410 over WSD confirmed working with the `JobInformation` fix from 0.2.2.

## [0.2.2] - 2026-12

### Fixed
- WSD scan jobs now include `JobInformation`; the G3410 refused jobs without it.

## [0.2.0] - 2026-12

### Added
- Scanning from the printer's glass over eSCL (AirScan) and WSD (WS-Scan).
- Scan tab: reorder, rotate and delete pages, add camera or gallery photos, export one PDF or JPEGs,
  print or make a quick copy.
- Two-sided originals: scan all fronts, then all backs, and the app puts them in order.

## [0.1.0] - 2026-12

### Added
- First version, under the name PrintPro.
- Printer discovery over mDNS, or by IP address. Ink levels and printer messages.
- PWG raster printing with JPEG and PDF fallbacks; Android print service as a last resort.
- Borderless printing, checked once per printer with Validate-Job so no paper is used.
- A queue for many files: PDF, images (HEIC too), text and HTML. Pause, resume, cancel and retry.
- Layouts: N-up, booklet, poster, photo and passport grids, ID card, auto-pack, watermark,
  page numbers, mirror.
- Manual two-sided printing with a test sheet to learn how the printer turns paper.
- Ring-around colour calibration, presets and print history.
- Arabic and English.

[Unreleased]: https://github.com/weebos2/printrev/compare/v0.4.0...HEAD
[0.4.0]: https://github.com/weebos2/printrev/releases/tag/v0.4.0
