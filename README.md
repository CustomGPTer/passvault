<p align="center"><img src="screens/passvault-icon.svg" width="96" height="96" alt="PassVault icon"></p>

<h1 align="center">PassVault</h1>

<p align="center"><b>Offline password manager.</b><br>A free Android app. No adverts, no tracking, no internet access.</p>

<p align="center"><a href="https://torusapps.com/passvault/"><b>Download PassVault APK</b></a> &nbsp;·&nbsp; <a href="https://torusapps.com/apps/">All Torus apps</a> &nbsp;·&nbsp; <a href="https://torusapps.com/passvault/privacy/">Privacy policy</a></p>

<p align="center"><img src="screens/passvault-1.webp" width="220" alt="PassVault screen 1"> <img src="screens/passvault-2.webp" width="220" alt="PassVault screen 2"> <img src="screens/passvault-3.webp" width="220" alt="PassVault screen 3"></p>

## Open source

PassVault is free and open source under the [GNU GPL version 3](LICENSE), with the additional terms in [NOTICE](NOTICE). Anyone can read the code, check what it does and build it themselves.

- **Source code:** the [`PassVault/`](PassVault/) folder.
- **How it is secured:** [SECURITY.md](SECURITY.md) explains what it protects against and how.
- **Every release is checked:** the [Verify release](../../actions/workflows/verify.yml) workflow builds PassVault from this code and confirms the published APK matches it file for file (apart from its signature).
- **Forks are welcome,** but they must keep the credit "Based on PassVault by Jonathan Jackson – torusapps.com" in their About screen, use their own name and icon, and stay under GPL-3.0.
- **Questions and ideas:** [Torus Apps community](https://github.com/CustomGPTer/torus-community/discussions).

### Build it yourself

Python 3, JDK 21 and the Android SDK (build tools 37.0.0, platform 37.2), on Linux or WSL. Make a `toolchain` folder in `PassVault` holding `jdk`, `sdk/build-tools/37.0.0`, `sdk/platforms/android-37.2` and `ecj-3.42.0.jar` (links are fine), then:

```
cd PassVault
python3 tools/test.py
python3 tools/build.py
python3 ../.github/verify_apk.py PassVault.apk dist/PassVault_1.0.4.apk
```

`tools/build.py` signs with `private/passvault-release.jks` (password in `private/signing-password.txt`); for your own build, make a throwaway key there with keytool, alias `passvault`. The last line compares your build with an APK downloaded from torusapps.com or the Releases page.

## About PassVault

PassVault keeps your passwords, recovery codes, notes, cards and Wi-Fi keys in one encrypted vault on your phone, with a password generator, an offline authenticator, autofill and encrypted backups. It has no internet permission.

### Your vault

- **Six kinds of item:** Logins, recovery codes, secure notes, payment cards, Wi-Fi networks and software licences, each with the fields it needs.
- **Favourites, folders and tags:** Star what you use most, file items in folders, tag them, and search names, usernames, folders and tags.
- **Recovery codes done properly:** Each code is revealed and copied on its own, and marked used when you use it, so you always know how many are left.
- **History and trash:** Previous passwords are kept, encrypted, and deleted items wait in the trash for the time you choose.

### Passwords

- **Strong password generator:** Up to 128 characters, with the character groups you choose and ambiguous characters left out unless you want them.
- **Memorable passphrases:** Four to ten random words from the EFF's 7,776-word list, picked with the phone's secure random generator.
- **Vault health:** Finds weak, reused, incomplete and year-old logins, all checked on the phone.

### Signing in

- **Android autofill:** Fills logins in apps and supported browsers after you unlock and choose the login. Websites must match exactly, and apps are pinned to their signing identity.
- **Offline authenticator:** Optional two-step codes from a secret or a QR code picture, made on the phone with no camera permission.
- **Clipboard that clears itself:** Copied secrets are marked sensitive and cleared after 15, 30 or 60 seconds, where Android allows.

### Locking

- **Master password with Argon2id:** Your password is stretched with Argon2id using 64 MB of memory, so guessing it from a stolen file is slow and costly.
- **Fingerprint or face:** Unlock with your phone's strong biometrics, with the key held by Android's secure hardware.
- **Locks itself:** When the screen goes off, and after you leave the app for the time you choose. Screenshots and the recent-apps preview are blocked by default.

### Backups and moving phones

- **Encrypted backups:** Export the whole vault as one encrypted file, saved where you choose and read back to check every byte.
- **Restore anywhere:** Restore on a new phone with the backup's password or its recovery key, after a preview of what it holds.
- **Bring your passwords in:** Import CSV exports from Chrome, Google Password Manager, Firefox, Bitwarden, KeePass and others.

### Make it yours

- **Three themes:** Midnight, Light and AMOLED black.
- **Three layouts:** Comfortable list, compact list or two-column cards.
- **Easy to read:** Follows your phone's font size, with larger text, reduced motion and haptics switches of its own.

## Download the PassVault APK

- **Official download:** [torusapps.com/passvault](https://torusapps.com/passvault/), with the app's screens, release notes and privacy X-ray.
- **From GitHub:** the APK is attached to each release on the [Releases page](https://github.com/CustomGPTer/passvault/releases).
- **Needs:** Android 11 or later. **Works on:** phones, tablets, foldables.
- **Updates:** the free [Torus Apps](https://torusapps.com/torusapps/) app installs every Torus app and keeps them up to date.

## Privacy

| Adverts | Trackers | Internet access |
| :---: | :---: | :---: |
| None | None | No |

Full details: [privacy policy](https://torusapps.com/passvault/privacy/) and [terms of use](https://torusapps.com/passvault/terms/).

---

PassVault is developed by Jonathan Jackson and is one of the free Android apps at [Torus Apps](https://torusapps.com/), all with no adverts and no tracking. Questions: [hello@torusapps.com](mailto:hello@torusapps.com).

If it's useful to you, you can [buy me a coffee](https://torusapps.com/coffee?from=github). Even one helps, and nothing is ever locked.
