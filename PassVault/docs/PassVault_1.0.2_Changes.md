# PassVault 1.0.2 — review, corrections and additions

Reviewed 26 November 2026. Previous release: 1.0.1 (version code 2). This release: 1.0.2 (version code 3), same package `com.jonjackson.passvault` and the same RSA-4096 signing certificate (SHA-256 `e3e14c08…478cb8cb`), so it installs over 1.0.1 and 1.0.0 without losing the vault.

## Confirmed errors corrected

| Area | Error in 1.0.1 | Correction in 1.0.2 |
| --- | --- | --- |
| File picker and settings round trips | Opening Android's file picker (CSV import, QR image, backup export, restore) or the Autofill settings screen counted as leaving the app. With "Lock after leaving" set to Immediately the vault locked as soon as the picker opened, so CSV import and QR import always failed with "Unlock PassVault and select the CSV again", and an export could not record its "last verified export" date, so the backup reminder kept showing. A slow pick hit the same problem with the 15 or 30 second settings. | A trip to a picker or settings screen that PassVault itself opened gets up to 3 minutes (or the chosen timeout, if longer). Turning the screen off still locks at once, and any other trip away still uses the chosen timeout. |
| Back button on Password history | System Back went to the vault list instead of the item. | Returns to the item, like the on-screen back arrow. |
| Back button on Recover your vault | System Back closed the app instead of returning to the unlock screen. | Returns to the unlock screen. Wrong recovery keys still count towards the wait-before-retrying limit. |
| Back button while editing | After "Discard", system Back always went to the vault list, even when editing a saved item. | Goes back to the saved item, like the on-screen back arrow. |
| Changing type in Quick add | Choosing a different entry type renamed the screen "Edit item" although nothing had been saved yet. | Stays "Quick add" until the item is saved. |
| Open-source licences | The Apache 2.0 (ZXing) and CC BY 3.0 (EFF wordlist) terms require the licence and attribution to travel with the app, but the texts were only in the source archive. | Settings › Open-source licences shows the full texts for Bouncy Castle, ZXing and the EFF wordlist. JSON-java was listed but is not in the APK (Android's own org.json is used), so it is no longer named. |

## Added

- **More apps** (Settings): every other app by Jonathan Jackson, grouped as on the website, with its icon. Tapping one opens its page in the browser; a button opens the full list.
- **Check for a newer version** (Settings): opens the release notes page in the browser. PassVault still has no internet permission and never checks by itself.
- **PassVault website** link and **Developed by Jonathan Jackson ©** in About.
- **Bottom bar** in the house style: full-width, docked flat to the bottom edge (now also under the gesture area), solid background, icon over label, selected tab shown by a pill behind the icon.

## Checked and left as they were

The 1.0.1 corrections (lock generations, background timing, multi-window locking, backup validation, failed-save rollback, CSV duplicates, authenticator imports, editor drafts, clipboard ownership, autofill origin binding, opening screen, biometric work off the UI thread) were re-read and their tests re-run. No further errors were confirmed in Crypto, VaultStore, VaultSchema, CsvImport, Passwords, DeviceKeys or the autofill service.

## Validation

- 1,267 offline security, format, generator, TOTP and import checks passed (`python3 tools/test.py`).
- 62 Android simulation tests passed on Android 11/API 30 and Android 15/API 35: the 48 from 1.0.1 plus 14 new runs covering the picker grace and its 3-minute limit, screen-off locking during a pick, the back-button routes, the Quick add title, the About/More apps/licences screens and the bottom bar.
- `tools/check_apk.py` confirms the APK carries the More apps list with all 71 icons and the four licence files.
- The APK keeps the original certificate, has no INTERNET permission, and contains no build paths or tool names.

## Still to check on a phone

Same as before: biometric hardware, manufacturer autofill behaviour and system navigation combinations need the phone checklist in the handover. These simulation tests are not an independent security audit.
