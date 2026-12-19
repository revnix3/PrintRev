# Printer database (`printers/`)

Android cannot install desktop printer drivers (`.ppd`, `.inf`, Windows/CUPS filters). Instead, PrintRev
speaks **IPP Everywhere / Mopria** directly to the printer, and complements what IPP reports with small
community JSON files in this folder:

- How the stack turns over for manual two-sided printing (`duplex.reloadOrder`, `duplex.backRotation`)
- Which scanner protocol answers (`escl` or `wsd`)
- Official ink bottle / cartridge yields (`ink.blackYieldPages`, `ink.colorYieldPages`) for cost estimates
- Short practical notes in English and Arabic (`notes.en`, `notes.ar`)

Every `.json` file here (except `_template.json`) is bundled into the APK under `assets/printers/` at build
time and checked by `PrinterDbTest` during `./gradlew :core:test`.

## Adding or updating a printer

1. Connect your printer in PrintRev (Wi-Fi or USB OTG) and tap **Refresh** on its card so capabilities and
   scanner info are read.
2. Run the **Two-sided calibration test** (*Tools → Test pages → Two-sided test*) if your printer uses manual
   duplex, so the flip direction is confirmed.
3. On the **Printers** tab, tap **Share report** on your printer card. It creates a privacy-safe JSON draft
   (no IP address, UUID or serial number).
4. Either paste it into a [Printer report issue](https://github.com/weebos2/printrev/issues/new?template=printer_report.yml)
   or copy `_template.json` to `printers/<maker-model>.json` and open a pull request.

## Status values

| `status` | Meaning |
|---|---|
| `tested` | Verified directly by a maintainer on real hardware |
| `reported` | Confirmed by one or more community printer reports |
| `reference` | Populated from Mopria / manufacturer specs; waiting for a community report to promote to `reported` |
| `partial` | Prints or scans with known limitations described in `notes` |
