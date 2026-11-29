# S Caller Premium 2.9.0 preview — local build and signature verified

The new APK has been built, signed with the retained Premium preview key, and made available as **S-Caller-Premium-2.9.0-preview.apk**. This build has passing local checks. **Its Android emulator and physical-device runtime checks have not run.** The previous 2.8.1 runtime results are preserved in [BUILD_2.8.1.md](BUILD_2.8.1.md) and do not establish 2.9.0 behavior.

## Included changes

- Locked-screen incoming presentation: screen-on preparation and one permission/DND-gated Telecom fallback for an incoming call that remains hidden.
- Accidental-touch protection: initialize actual audio routing earlier, guard earpiece calls with proximity, cancel interrupted touches, and offer **Lock call controls** with a one-second **Hold to unlock** action.
- Dialpad-number swipes: right calls the typed number through existing validation and calling-SIM selection; left opens its message composer. Disabled, invalid, cancelled and replaced drafts do not dispatch calls.
- Separate SMS/mobile-data default SIM summaries and public system-settings actions alongside calling-SIM preferences.
- Five original ringtones and five short message tones with preview, explicit default-sound selection, system write-access handling and a Messages app sound-settings shortcut.

Exact behavior and settings paths: [FEATURES_2.9.md](FEATURES_2.9.md). Message tones set the phone's default notification sound; the messaging app may use its own notification channel sound.

## Observed verification

| Check | Actual result |
| --- | --- |
| Main APK and instrumentation APK compilation/package | Passed |
| JVM unit tests | 154 passed across 20 suites; 0 failures, errors or skips |
| Python evidence/parser/transport checks | 28 passed |
| Android lint | 0 errors, 0 fatals; 25 warnings |
| APK signatures | v2 and v3 verified |
| Delivered versus built application entries | All 70 non-META-INF entries byte-identical |
| Signing certificate versus delivered 2.8.1 | Exact match |
| Original selected icon | Exact byte/hash match |
| Android 8 / API 26 native runtime | Not run for 2.9.0 |
| Android 17 / API 37 native runtime | Not run for 2.9.0 |
| Physical Motorola Edge 60 Pro / SIM / audio | Not run |

The combined local Gradle build completed successfully in 59 seconds. An initial test-source import error was fixed before that successful build. The instrumentation APK compiles; that is not a native-test pass. All verification values are retained in [the local build record](runtime/2.9.0-local-build-verification.json).

## APK identity

| Field | Verified value |
| --- | --- |
| Filename | `S-Caller-Premium-2.9.0-preview.apk` |
| Version / code | `2.9.0-preview` / `20900` |
| Package | `com.scaller.premium.preview` |
| Minimum / target SDK | 26 / 37 |
| Size | 11,775,779 bytes |
| APK SHA-256 | `1438a78866e18f223539f12cc3f6e32d5726aede50b5c212088ea872275070cb` |
| Signing certificate SHA-256 | `bb734212d7dc70253bc443a460969797cd987938287fbb14ada19d5f2471a92f` |

The certificate matches the previously delivered 2.8.1 Premium preview and supports an in-place update of that matching package. Independently signed GitHub artifacts can have a different signer. The private key remains outside the repository.

## Why remote tests remain pending

Automatic approval review rejected the source-tree upload to the public GitHub repository, stating that explicit permission to publish the updated source had not been established. The prior repository-development and GitHub Actions instructions were retrieved and supplied in a recheck; that recheck was also rejected. No GitHub tree, commit or workflow run was created for 2.9.0. No alternate upload path was used. The signed local APK delivery is unaffected.

The local environment has no Android emulator/system image or KVM. The new native feature tests and virtual-modem checks are ready for a later authorized run. Their unexecuted status remains explicit, including manual touch-lock and near/far sensor acceptance. The source changes remain in the local checkout.

## Device checks for this preview

On the Motorola, confirm incoming calls with the phone locked, answer/decline, controls protected near the ear and restored away from it, deliberate manual unlock, and speaker/Bluetooth transitions. Check SMS/data SIM settings and the installed Messages app's sound separately. The app's setup card reports default Phone role, call alerts and full-screen access. These checks establish device behavior that local compilation and unit tests cannot establish.
