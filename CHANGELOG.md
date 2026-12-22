# Changelog

All notable changes to PrintRev are listed here. Dates are in YYYY-MM-DD.
The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow
[Semantic Versioning](https://semver.org/) (still 0.x, so settings files may change between versions).

## [Unreleased]

## [0.11.0] - 2026-12-22

### Added
- Accurate language packs built from the quickmt models (Arabic, French, German, Spanish, Italian,
  Turkish, Russian, Chinese, Persian and Urdu, each to and from English). The light packs stay for
  phones with little space.
- Reader library: covers, remove, move to a shelf by hand, pick several files, rename, search, undo.
- Watermark for PDFs and photos (Tools > Files): words or a logo, nine places or repeated, drag to
  move, size, angle, strength, colour, font, behind the text, chosen pages. The print settings use
  the same controls, and "Sign a file" puts a signature on a page the same way.
- File tools: page numbers, make a PDF smaller, PDF to images, add or remove a password.
- Ready-made pages: signature size, place, strength, ink colour, paper removal, line, name, title
  and date; logo size.

### Changed
- Translation under the lines: each translated line spans its own line at one even size, uses the
  space already on the page, and no longer adds empty pages. Code is left alone.
- Ink tanks count paper type, sheet size and quality, and learn from each new reading.
- Tools page: reader and translator first, the file tools on one board, the rest in clear sections.
- Downloads of language packs resume after a break.

### Fixed
- A job that starts while another prints waits its turn; stopped jobs count the pages they printed.
- "Print again" from the history works for files that are still there and says so when they are gone.
- Previews and long PDFs open faster and use less memory; a page is never printed blank when memory
  runs out.

## [0.10.0] - 2026-12-19

### Added
- Offline translation (Tools > Translate) for PDFs, scanned pages, photos and typed text. A text
  detector reads PDF text directly and reads pictures with an offline text reader (Arabic and Latin
  letters, digits included). OPUS-MT models translate whole sentences on the phone through ONNX
  Runtime; other pairs go through English. The result prints in place of the original or under each
  paragraph on a yellow, red or blue highlight. Equations, formulas and number lines are kept.
- The translated file keeps the original's look: pages are cut between lines and the translation is
  written under each line in small type on a highlight (the page shrinks slightly to stay one sheet),
  or written in place of each line on the paper's own colour. Copy the original or the translation.
- Built-in PDF reader (Tools > Reader): reopens each file at the page where you stopped, recent files,
  sections from the file's bookmarks (or equal parts) with "save these pages as a PDF", go to page,
  page slider, pinch and double-tap zoom, paper, sepia and night looks, its own brightness.
  Shelves sort the files by subject; a file whose name matches a shelf gets a one-tap suggestion.
- Lighter on the phone: the backdrop is painted once instead of on every frame.
- Language store: Arabic and English basics and ten more languages, downloaded from the project's
  own GitHub release (built by the "Language packs" workflow), and removable again.
- File tools: open the editor from Tools, merge PDFs and photos, split a PDF by ranges or into single
  pages, and reorder, turn or drop pages. PDF pages are copied, not turned into pictures.
- Editor: pinch to resize and turn text, a rotate slider, five more text fonts, pencil, calligraphy
  and spray brushes, smoother strokes, and an object eraser that fills from the surroundings.

### Changed
- Nothing is added to the print queue by itself: a file opened from Tools > Files > Edit stays aside
  and offers "Save a copy" or "Add to the print queue"; merged files and translations likewise.
- One APK per processor type (arm64-v8a, armeabi-v7a, x86_64) next to the universal one: the
  translator's native library is large.

### Fixed
- Dark and grey themes: text on see-through cards (printer names, icons) took black and was
  almost invisible. The crow feather backdrop now shows by default and is easier to see.

## [0.9.0] - 2026-12-19

### Added
- Ink tanks page (Tools > Colour > Ink tanks): photograph the tanks, in one photo or several, mark
  each tank with a box and the app reads its level. Readings, refills and hand-set levels are kept
  per tank, and each printed job takes off what it really used, measured from its pages (colour or
  black, one or two sides). Levels sent by the printer's own sensors are shown when it reports them.
- Cost of one sheet from the ink bottle prices and the price of a ream of paper (Settings > Cost).
- Scanner filters for every page of a scan: original, clean paper, vivid, grey, black and white.
- Editor: straighten slider with grid, shadows and highlights, sharpen, vignette, the scanner's
  paper filters, highlighter, line, arrow, box and circle, three text faces with bold and a label
  behind, redo, and press-and-hold to compare with the original.
- Ready-made pages: line colour, weight (thin, normal, bold) and pattern (solid, dashed, dotted)
  for each kind, a title at the top, a note and page numbers at the bottom, a logo and a signature.
  Each kind remembers its own look.
- "What's new" sheet on the first start after an update, shown once.
- Background motif follows the palette: crow feathers, dandelions or leaves (can be fixed by hand).

### Changed
- The chosen palette now tints the whole app (background, cards and bars), lightly, not only the
  swatches.
- Tools are grouped into square tiles (two-sided, colour and ink, pages) that open in place.
- Settings are split into tabs: Look, Printing, Cost, Scanning, General.
- Test pages added from Tools print on their own and no longer start the rest of the queue.


## [0.8.1] - 2026-12-19

### Added
- Font choice in Settings: five bundled typefaces that cover Arabic and Latin. Formal: Plex,
  Naskh, Tajawal. Casual: Lemonada, Marhey. Each card shows the font in its own face.
- Faint leaves behind the main tabs, tinted with the chosen palette in slightly different shades.
  They can be turned off in Settings.
- Ink estimate for tank printers that send no levels over the network (the Canon G series among
  them): tap "I just filled the tanks" on the printer card, and the app counts printed sides against
  the bottle yields to show what is probably left, on the card and in the queue's top card.
- Tablets, foldables and landscape get a side navigation rail, and the tabs keep a readable width
  instead of stretching across the screen.

### Changed
- The Print button now sits in a bar at the bottom of the queue, in thumb reach; the second
  "Add files" button is gone (the top card already has it).
- Reorder arrows show only on waiting jobs that can actually move.
- Palette dots redrawn: accent and its light tone split on the diagonal, readable in dark mode, with
  a clear ring around the chosen one.
- Ink names and percentages follow the app language (أسود، سماوي… and ٪).
- The printer card shows the address under the name instead of repeating the model, and no longer
  says "borderless: not reported".

### Fixed
- A test page now prints on its own; it no longer starts the other files waiting in the queue.
- The scan screen's Print button no longer breaks its label over two lines.
- "Share report" on a printer card wrapped to one letter per line on narrow phones.
- Printer database: DCP-T520W has its own entry with manual two-sided printing (it was merged with
  the T720DW, which turns paper automatically).

## [0.8.0] - 2026-12-18

### Added
- Camera-based colour calibration: print the 24-patch target sheet, photograph it in daylight (no
  Google or proprietary vision libraries), check the four corners, and let PrintRev normalize room
  lighting from the paper-white gutters and solve slider corrections via CIEDE2000.
- Community printer database (`printers/*.json`) bundled into the APK and validated in CI: matches
  printers by model string, supplies starting manual-duplex paths, ink bottle yields and notes in
  Arabic and English, and lets any printer card export a privacy-safe report in one tap.
- Settings backup and restore (`printrev-backup.json`): exports and restores saved printers,
  verified two-sided paper paths, colour profiles, custom presets, ink prices and appearance — useful
  when migrating from a debug-signed APK to a release-signed or F-Droid build.
- Quick note & clipboard printing right from the Queue top card (with optional checklist boxes), plus
  three new paper templates: Checklist, Weekly planner and Handwriting practice staves.
- Queue quick-preset chips strip, active queue count badge on the bottom navigation bar, and a
  printed sheets/sides statistics summary at the top of Print History.
- Release signing helper scripts (`scripts/make-release-key.ps1` and `scripts/make-release-key.sh`),
  reproducible-build `vcsInfo` stripping, and `-Pprintrev.unsigned=true` for F-Droid builds.

### Changed
- Renamed version-stamped files (`Settings07.kt` → `SettingsGroups.kt`, `strings_07.xml` →
  `strings_tools.xml`) and made ink bottle page yields editable in Settings.

### Fixed
- Nullable `pageCount` compile check in `JobSettingsScreen` when opening the numbered page picker.
- Consistent repository URL casing across F-Droid metadata and changelog links.

## [0.7.0] - 2026-12-18

This release joins the planned 0.5 (print from anywhere), 0.6 (smoother use) and 0.7 (cable and
publishing) steps into one update.

### Added
- Print from any app: PrintRev is now an Android print service. Jobs land in PrintRev's queue and
  print at once (or wait, if you turn that off). Two-sided jobs open the duplex guide.
- Quick Settings tiles "Print files" and "Scan document", and a home-screen widget that shows the
  queue and has Print and Scan buttons.
- Camera document scan: finds the page edges (on the phone, no Google libraries), lets you drag the
  corners, straightens the page and cleans it for printing (document, grey, black and white).
- Scans can be saved to a folder by themselves, as one PDF or a JPEG per page. Pick a folder that
  Nextcloud or Syncthing syncs and they reach your computer without another step.
- Printing over a USB cable for printers that speak IPP-over-USB. The printer shows up on the
  Printers tab when it is plugged in.
- Settings per printer: keep the current print settings as a printer's own; choosing that printer
  brings them back.
- Page picker with numbered buttons next to the typed page range.
- Pause between sheets (sends one sheet at a time and waits, so wet ink can settle).
- Nozzle check page, and a reminder after a set number of days without printing so the ink does
  not dry in the head. Tapping the reminder opens the check.
- Ink cost estimate in the print settings, from the bottle prices you enter.
- Animated guide for turning the stack over in manual two-sided printing.
- Release builds can be signed with your own key from `keystore.properties` or CI secrets, and a
  tag like `v0.7.0` builds and publishes a signed APK as a GitHub release.

### Changed
- Swipe left and right between the tabs.
- The plain Build workflow no longer runs on tags; the new Release workflow does.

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

[Unreleased]: https://github.com/weebos2/printrev/compare/v0.8.0...HEAD
[0.8.0]: https://github.com/weebos2/printrev/compare/v0.7.0...v0.8.0
[0.7.0]: https://github.com/weebos2/printrev/compare/v0.4.0...v0.7.0
[0.4.0]: https://github.com/weebos2/printrev/releases/tag/v0.4.0
