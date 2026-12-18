# Contributing to PrintRev

Thanks for wanting to help. Here is how to make it easy for both of us.

## Reporting

- **Bugs**: use the bug report form. Say which phone, which Android version and which printer.
  A photo of the wrong print or the diagnostics report (Settings > Diagnostics > Share report) is often
  the fastest way to the cause. The report contains printer addresses and settings, never your files.
- **Printers**: if you have a printer other than the Canon G3410, a printer report is gold, even when
  everything worked.
- **Ideas**: describe what you are trying to get done, not only the button you want.

Arabic or English, both are fine.

## Code

1. Fork, then create a branch from `main` (`fix/booklet-order`, `feat/usb-printing`).
2. Keep a pull request to one topic. Small ones get merged faster.
3. Run the tests before you push:
   ```sh
   ./gradlew :core:test :ipp:test :scan:test
   ```
4. Anything that decides what lands on the paper (layout, order, scaling, colour) belongs in `core`,
   with a unit test. The Android module should stay thin.
5. Every user-facing string goes in both `values/strings.xml` and `values-ar/strings.xml`.
   If you cannot write the Arabic, say so in the pull request and someone will.
6. Keep the APK small. Ask in an issue before adding a large dependency.

### Style

- Kotlin official style, 4 spaces, lines up to about 140 characters.
- Comments explain why, not what.
- Commit messages: a short summary line in the imperative ("Fix booklet order for odd page counts"),
  then a blank line and details if needed.

## Translations

Copy `app/src/main/res/values/strings.xml` to `values-<language>/strings.xml`, translate the text
between the tags, and leave the `name="..."` parts and `%1$s` / `%1$d` placeholders as they are.
Add the language to `app/src/main/res/xml/locales_config.xml`.

## Licence

By contributing you agree that your work is released under the GNU GPL v3.0, the same as the rest of the project.
