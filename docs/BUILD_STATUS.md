# Verified preview build — 27 November 2026

## Source and automated build

Application code verified at commit [`4f4e576c976673bfe44375711ce629a6a521f9b5`](https://github.com/saurabhsahu20-svg/s-caller-2.0/commit/4f4e576c976673bfe44375711ce629a6a521f9b5).

[GitHub Actions run 46012785520](https://github.com/saurabhsahu20-svg/s-caller-2.0/actions/runs/46012785520) completed successfully. Its **S-Caller-Premium-APK** artifact contains the CI-built preview APK and a SHA-256 checksum file; **verification-reports** contains the test and lint reports.

| Check | Observed result |
| --- | --- |
| Kotlin and Java compilation | Passed locally and in GitHub Actions |
| `:app:assembleDebug` | Passed; APK generated |
| `:app:testDebugUnitTest` | 6 tests, 0 failures, 0 errors, 0 skipped |
| `:app:lintDebug` | Passed; 0 errors, 11 nonblocking warnings |
| APK signature | `apksigner verify` passed; APK Signature Scheme v2 |
| APK manifest inspection | `com.scaller.premium.preview`, version `2.0.0-preview`, minimum API 26, target API 37 |
| Physical-device incoming calls | **Not run** |
| Emulator installation / call simulation | **Not run** |

The six unit tests cover call selection during call waiting, a removed or disconnected selected call, remaining active calls, user-selected held calls, empty/disconnected state, and outgoing calls before connection. They do not simulate a carrier, Android's notification manager, real audio, or the Motorola lock screen.

The first lint run found an Android 8 theme compatibility error. The API 27-only base theme attribute was removed, and both local and GitHub gates passed afterward. Remaining lint warnings concern optional library updates, icon/theme metadata, KTX style suggestions and documented platform fallbacks; they are not suppressed with a lint baseline.

## APK delivered directly in chat

- Filename: `S-Caller-Premium-2.0.0-preview.apk`
- Size: 11,307,128 bytes (approximately 11.3 MB)
- SHA-256: `6ef03edf54231099dabcc6ee2e299c70dc3f04f832770514e7bbbd4d2734dde6`
- Build type: debug-signed personal testing preview

This checksum identifies the locally built APK delivered in chat. GitHub Actions signs its own artifact with a runner-local debug certificate, so its bytes and checksum are different even though the application source matches. Switching between separately signed previews may require uninstalling the previous Premium preview. Neither package replaces the old S Caller APK in place.

## Required phone acceptance

Use [DEVICE_TEST_PLAN.md](DEVICE_TEST_PLAN.md), starting with incoming calls while the Motorola Edge 60 Pro is locked with its screen off, while another app is open, and after swiping S Caller Premium out of Recents. Verify Answer and Decline on separate calls, then verify an ordinary outgoing call and audio controls.

The phone's exact Android build, SIM/carrier behavior and OEM settings remain unverified. A build pass is not a claim that the reported visibility bug is fixed on the actual phone, that every Android device is supported, or that the app is bug-free.
