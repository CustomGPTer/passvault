# PassVault security

This page explains how PassVault protects your passwords, in plain terms, with pointers to the code so anyone can check it.

## What PassVault protects against

- **Someone picking up your phone.** The vault is locked behind your master password, with optional fingerprint unlock, and locks itself again after a time you choose.
- **Someone copying the app's files.** The vault file is encrypted, and is useless without your master password.
- **Leaks through the system.** Screens are hidden from screenshots, screen recording and the recent-apps preview, copied passwords are cleared from the clipboard, and Android backup is switched off.
- **Leaks over the network.** PassVault has no internet permission, so it cannot send anything anywhere.

## How the vault is encrypted

1. **Your master password is stretched with Argon2id** (64 MiB of memory, 3 passes, a random salt), so every guess is slow and needs real memory (`Crypto.java`).
2. **The vault is encrypted with AES-256-GCM**, which also detects any change to the file (`Crypto.java`, `VaultStore.java`).
3. **Fingerprint unlock uses Android Keystore.** It keeps a copy of the vault key sealed by a key in the phone's secure hardware that needs your fingerprint to be used (`DeviceKeys.java`).
4. **A recovery key** can open the vault if you forget your password. It is shown once, when you set up the vault, and never leaves your phone.

Bouncy Castle (Argon2id) and ZXing (QR codes) are used under their own licences.

## Permissions

Fingerprint (optional), and the autofill service if you switch it on. No internet, no adverts, no trackers and no analytics.

## Check the APK matches this code

Every release is checked automatically: the **Verify release** workflow builds PassVault from this source and compares every file inside the published APK with its own build. The only files allowed to differ are the signature files, which only the original signing key can make. You can run the same check yourself with `.github/verify_apk.py`.

## Reporting a problem

If you find a security problem, please email **hello@torusapps.com** with "PassVault security" in the subject, rather than opening a public issue. Reports are read by the developer, and confirmed issues are fixed and credited (with your permission) on torusapps.com.
