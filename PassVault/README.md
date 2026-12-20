# PassVault 1.0.2

An offline Android password manager for Android 11 (API 30) and above.
Created by Jonathan Jackson. Copyright © Jonathan Jackson 2026.

## Install

For an existing 1.0.0 or 1.0.1 installation, export an encrypted backup and install 1.0.2 over it. Do not uninstall. The package and original signing key are preserved, and a vault encrypted by the original code is covered by the compatibility tests.

Install `dist/PassVault_1.0.2.apk`, then create a unique master passphrase of at least 14 characters. Your vault starts empty. The screenshot examples are test data and are not installed in the app.

Keep your master password safe. Optionally create a recovery kit and record its key separately. Export an encrypted backup before uninstalling, changing phones or making major changes. Uninstalling removes the vault and this device's unlock keys.

## Selected features

- No INTERNET permission; no accounts, sync, analytics, advertising or network SDKs.
- AES-256-GCM full-vault encryption with Argon2id (64 MiB, three passes, one lane, version 19), independent random vault keys and authenticated metadata.
- Master-password access, optional strong biometric unlock through Android Keystore, and explicitly optional device-convenience opening.
- Favourites, quick add, save-and-add-another, folders, tags and custom secret fields.
- Comfortable list, compact list and two-column cards; Midnight, Light and AMOLED themes.
- Login, recovery-code, note, card, Wi-Fi and software-licence templates.
- Recovery codes individually revealed/copied and marked used; encrypted previous passwords and trash.
- Offline password/passphrase generator using a cryptographic random generator and the 7,776-word EFF list.
- Optional offline TOTP, manual secret entry and QR import from an image. No camera permission is requested.
- Android Autofill with explicit authentication, exact website matching, explicit browser trust and pinned app signing identities.
- Encrypted portable .pvault export, byte-for-byte export verification and authenticated restore preview.
- Restore with the backup's master password OR its recovery key; recovery-key restore requires a new master password.
- CSV login import for recognised Chrome, Firefox, Bitwarden, KeePass and generic headers; preview count and exact-duplicate skipping.
- Screenshot blocking by default, hidden recent-apps preview, sensitive clipboard marking, ownership-aware expiry and offline health estimates.
- System font scaling, additional text sizes, labelled controls, reduced motion and optional haptics.

## Building

You need Linux x86_64 with Python 3, a JDK (17 or 21) and these three downloads in `toolchain/`:

- `toolchain/jdk` — the JDK folder (a link to it is fine)
- `toolchain/sdk/build-tools/37.0.0` — https://dl.google.com/android/repository/build-tools_r37_linux.zip (unzip, rename the folder to 37.0.0)
- `toolchain/sdk/platforms/android-37.2` — https://dl.google.com/android/repository/platform-37.2_r02.zip (unzip, rename the folder to android-37.2)
- `toolchain/ecj-3.42.0.jar` — https://repo1.maven.org/maven2/org/eclipse/jdt/ecj/3.42.0/ecj-3.42.0.jar

Put the signing key in `private/passvault-release.jks` and its password, on one line, in `private/signing-password.txt` (both are in the handover set, never in this source). Then:

```sh
python3 tools/test.py            # 1,267 offline checks
python3 tools/build.py           # dist/PassVault_1.0.2.apk, signed with the original key
python3 tools/check_apk.py dist/PassVault_1.0.2.apk
```

For a new release, raise `android:versionCode` and `android:versionName` in `app/src/main/AndroidManifest.xml`, `VERSION` in `MainActivity.java`, and the file name in `tools/build.py`. Keep the package name and signing key, or the update will not install over the old app.

Settings › More apps, Check for a newer version, Website, Privacy policy and Email open torusapps.com (or the email app) in your own apps; PassVault itself never goes online.

Optional Robolectric simulation tests (Maven, network on first run): `mvn -f tests/pom.xml test`. `SiteShotsTest` draws the website screens into `docs/site-shots`.

See `docs/PassVault_Handover.md` for security boundaries and the phone test checklist, and `docs/PassVault_1.0.2_Changes.md` for this release.
