# PassVault 1.0.1 — error review and fixes

Reviewed 25 November 2026. Original release: 1.0.0 (version code 1). Corrected release: 1.0.1 (version code 2).

The second review found errors missed by the original tests. The issues below have been corrected and covered by additional regression tests. This is a source review and automated validation, not an independent security certification.

| Area | Finding in 1.0.0 | Correction in 1.0.1 |
| --- | --- | --- |
| Pending unlock and locking | A queued unlock could finish after a lock event and open the vault again. | A lock generation invalidates queued work and its completion. Results from a retired lock generation cannot expose an unlocked session. Biometric prompt results are checked too. |
| Background lock timing | Lock timing began at `onStop`, missing a paused activity that remained visible. Repeated background events could restart the timeout. | Timing begins on pause, preserves the original deadline and tracks active app windows. An unlock finishing in the background is checked against the original deadline. |
| Multiple app windows | Only the most recently resumed activity received lock notifications. Older views could retain decrypted contents. | Every live activity receives lock events, dismisses sensitive dialogs and replaces its content with the unlock screen. |
| Authenticated backup validation | Valid encryption alone was accepted without validating individual records and settings. An authenticated malformed payload could reach replacement before failing. | Validate record objects, unique IDs, field types, supported entry types, nested arrays, limits and setting ranges before accepting or writing a vault. Failed restore leaves the existing vault usable. Adoption and key cleanup are separated. |
| Failed saves | Some UI settings were changed in memory before writing; a write failure could leave the displayed state out of sync with the saved vault. | Maintain a committed in-memory checkpoint and restore it if saving fails. Explicitly flush/sync and read the committed file back before reporting success. |
| CSV duplicate detection | Entries with identical login fields but different notes, folders or authenticator details could be discarded as duplicates. Preview also missed repeated rows within the selected CSV. | Compare all supported credential content, retain distinct variants, count duplicates within the file and existing vault, and perform imports in a single store transaction. Hash-based matching avoids quadratic duplicate scans. |
| Authenticator imports | `otpauth://` CSV values were retained as raw strings, so their codes could not be generated directly. | Use the same parser for imported and edited secrets; preserve supported algorithm/digits/period values and reject ambiguous or unsupported parameters. A replacement bare secret resets old URI parameters. |
| Editor drafts | Changing an entry template could lose unsaved recovery codes and custom fields. Custom-field parsing also stripped meaningful trailing spaces from secret values. | Preserve draft values, code used-status and custom fields across template changes. Preserve secret whitespace while removing the editor's one formatting separator. |
| Clipboard expiry | Cleanup state belonged to an activity, which weakened overdue cleanup when returning through a different activity. | Keep ownership and deadlines in the application. Retired timers cannot clear a newer copy; unrelated clipboard content is preserved. Android's background restrictions still apply. |
| Autofill hardening | Website identity was collected globally across the view tree rather than bound to the selected fields' ancestry. Missing scheme information was treated as acceptable. | Bind selected fields to their own reported HTTPS ancestor. Reject missing/HTTP/conflicting origins, bound traversal, require a nonempty signing identity and recheck request expiry at delivery. Native visible-password fields are recognised too. |
| Opening screen | Pausing before the opening transition could leave the opening screen stuck when returning to a locked/new vault. | Resume the correct unlock/setup view after a paused opening transition. |
| Biometric responsiveness | Vault-file decryption following a biometric result ran on the UI thread. | Run key unwrapping, vault decryption and biometric-setup persistence on the serial worker. |

## Validation results

- **1,267 core checks passed.** Includes AES-256-GCM and Argon2id known-answer vectors, authenticated tamper rejection, recovery operations, password generation, all RFC 6238 TOTP vectors, CSV parsing, authenticator URI handling and structural validation.
- **48 Android simulation tests passed:** the original 22 executions plus 26 review regression executions across Android 11/API 30 and Android 15/API 35.
- Specific regressions cover queued unlock after lock, pause without stop, repeated background timing, background unlock completion, multiple activities, malformed authenticated backup rejection, forced write failure, clipboard ownership/deadlines, CSV content variants, editor drafts and field-specific autofill origins.
- A fixture encrypted using the **original 1.0.0 Crypto.java** was restored and reopened by the corrected implementation. Vault format version remains 1.
- The APK uses the **original RSA-4096 signing key** and package name `com.jonjackson.passvault`, with version code increased to 2. APK signature and ZIP alignment verification passed; INTERNET permission remains absent.
- The private recovery archive contains the updated source, tests, dependency JARs, signing material and offline Linux toolchain. Rebuild verification is recorded separately in `docs/offline-rebuild-verification.txt`.

## Installing the correction

Export an encrypted backup first, then install `PassVault_1.0.1.apk` over 1.0.0. **Do not uninstall the existing app:** uninstalling removes the private vault. Keep the private recovery ZIP secure because it contains the signing key and its password. APK signing material cannot decrypt your vault.

## Remaining verification limits

No physical Samsung/Android device has been connected, so real biometric hardware, manufacturer-specific autofill behaviour and system navigation/keyboard combinations still need the phone checks in the handover. The simulated tests do not constitute an independent security audit or prove that no further bugs exist. Clipboard expiry remains subject to Android's access restrictions.

Platform behavior was cross-checked against the official [Android activity lifecycle documentation](https://developer.android.com/guide/components/activities/activity-lifecycle) and [AtomicFile implementation](https://android.googlesource.com/platform/frameworks/base.git/+/master/core/java/android/util/AtomicFile.java).
