# Verified preview build — 27 November 2026

## Source and automated build

Application code for **2.0.2-preview** is verified at commit [`b9d0ea0fa36b95a0afe74e336e46c8f32b78b59c`](https://github.com/saurabhsahu20-svg/s-caller-2.0/commit/b9d0ea0fa36b95a0afe74e336e46c8f32b78b59c). The final runtime run uses [`09e7a4d8a3e0a95314d4e7ee760b9a876c28575c`](https://github.com/saurabhsahu20-svg/s-caller-2.0/commit/09e7a4d8a3e0a95314d4e7ee760b9a876c28575c), which changes only diagnostic retry behavior in the test harness; the application source is identical.

**Both jobs passed in [GitHub Actions run 46021921279](https://github.com/saurabhsahu20-svg/s-caller-2.0/actions/runs/46021921279): build verification and Android 17 incoming-call testing.** Its **S-Caller-Premium-APK** artifact contains the CI-built preview APK and a SHA-256 checksum file; **verification-reports** contains the test and lint reports. The **Android-17-call-smoke-evidence** artifact contains runtime screenshots, UI hierarchies and system diagnostics. A permanent copy of the machine-readable outcome is [runtime/2.0.2-emulator-summary.json](runtime/2.0.2-emulator-summary.json).

| Check | Observed result |
| --- | --- |
| Kotlin and Java compilation | Passed locally and in GitHub Actions |
| `:app:assembleDebug` | Passed; APK generated |
| `:app:testDebugUnitTest` | 8 tests, 0 failures, 0 errors, 0 skipped |
| `:app:lintDebug` | Passed; CI report has 0 errors and 16 nonblocking warnings; the local report has 0 errors and 11 warnings |
| Test-harness regression tests | 6 passed |
| APK signature | `apksigner verify` passed; APK Signature Scheme v2 |
| APK manifest inspection | `com.scaller.premium.preview`, version `2.0.2-preview`, version code 20002, minimum API 26, target API 37 |
| Physical-device incoming calls | **Not run** |
| Android 17 emulator installation and launcher | Passed for 2.0.2; corrected empty-history screen, no false load error |
| Runtime incoming-call checks | All 7 checks passed; details below |

Six unit tests cover call selection during call waiting, a removed or disconnected selected call, remaining active calls, user-selected held calls, empty/disconnected state, and outgoing calls before connection. Two additional tests verify that cancellation of an old data refresh cannot overwrite fresh results with an error, while a real query failure remains available to the error UI. These unit tests do not simulate a carrier, Android's notification manager, real audio, or the Motorola lock screen.

The first lint run found an Android 8 theme compatibility error. The API 27-only base theme attribute was removed, and both local and GitHub gates passed afterward. Remaining lint warnings concern optional library updates, icon/theme metadata, KTX style suggestions and documented platform fallbacks; they are not suppressed with a lint baseline.

## Verified Android 17 runtime behavior

The CI-built APK ran on Google's Android 17 / API 37 x86_64 emulator image, build fingerprint `google/sdk_gphone64_x86_64/emu64xa:17/CE2A.260420.051.A3/16571990:userdebug/dev-keys`. The test assigned the default Phone role, granted the required permissions and enabled full-screen access before injecting virtual modem calls. It did not manually open the private incoming-call activity. These are provisioned test preconditions, not a verification of every real-phone permission-dialog flow.

| Runtime check | Observed result |
| --- | --- |
| App launch and default Phone setup | Passed; normal launcher opened and the role/access preconditions were recorded |
| Incoming call while locked and asleep | Passed; the screen woke, the full caller number and Answer/Decline controls appeared, and the PIN lock remained active |
| Answer | Passed; tapping Answer changed the same system call `TC@1` from RINGING to ACTIVE |
| Answer-transition crash regression | Passed; app PID remained `2418`, and the exact ongoing notification 1003 was present in NotificationManager's active records |
| End call | Passed; tapping End call disconnected and removed `TC@1`; live diagnostics confirmed the secure keyguard remained locked |
| Incoming call after background process death | Passed; the app process was confirmed absent after `am kill`, then the next call recreated it as PID `5069` and showed the actual incoming UI |
| Decline | Passed; tapping Decline removed the second system call `TC@2`; the secure keyguard remained locked |

The final application crash buffer was empty, and test cleanup reported no errors. The final keyguard checkpoint reported `showing=true`, `occluded=false`, and user 0 `deviceLocked=1`. Screenshots and accessibility hierarchies were reviewed for the call controls and complete caller numbers. The JSON's `seconds_until_controls` measurements include ADB polling and diagnostic/UI-dump overhead; they are not a call-presentation latency benchmark.

Runtime evidence artifact: `15208368533`, ZIP SHA-256 `2d1c0aa70e101a2f50e15f840aa512f2d76428d6e39dc35ae8d1ed14c9071df8`. GitHub retains the full runtime artifact for 14 days; the summary above remains in this repository.

## Corrections found during emulator testing

The first Android 17 launcher screenshot showed a false **Unable to load** message in Recents despite granted call-log permission. Source review found that the initial data query can be canceled by the activity's resume refresh; generic `runCatching` converted that normal coroutine cancellation into an error. The replacement query could finish without clearing the error. Version 2.0.1 propagates cancellation and explicitly clears errors after a successful query. No specific call-log provider exception was captured, and the provider schema was not changed.

The same run established that Android 17's window-policy diagnostic no longer prints `secure=`. The test now verifies the PIN during setup and requires the current user's live TrustManager locked state plus showing keyguard at each call checkpoint. See [EMULATOR_TEST_PLAN.md](EMULATOR_TEST_PLAN.md) for the strict assertions and evidence requirements.

Run [46018761868](https://github.com/saurabhsahu20-svg/s-caller-2.0/actions/runs/46018761868) then reproduced a runtime crash after Answer: Telecom made the synthetic call ACTIVE, but Android rejected the outgoing/ongoing CallStyle notification with `IllegalArgumentException` because it was not associated with a foreground service, eligible job or full-screen intent. That terminated the app and hid its call controls. Version 2.0.2 uses a standard CATEGORY_CALL notification for non-ringing calls, retaining End call, the return-to-call intent and chronometer. Incoming CallStyle and full-screen presentation are retained. Notification rejection is also guarded and reported without terminating the call controller.

The regression run requires both unchanged app PID and the exact active ongoing-notification key after Answer, then actual End call behavior. This prevents an exception catch from being mistaken for successful notification delivery. See [ANDROID_COMPATIBILITY.md](ANDROID_COMPATIBILITY.md) for the documented notification behavior and primary references.

Run [46020387585](https://github.com/saurabhsahu20-svg/s-caller-2.0/actions/runs/46020387585) confirmed the Answer crash fix but stopped after End when `dumpsys trust` briefly returned no content. Window policy already reported showing keyguard, and the final fresh trust dump reported `deviceLocked=1`; there was no observed unlock. The final harness retries fresh diagnostics for up to 20 seconds using the same strict lock predicate, without sending lock, unlock or screen commands. The successful run verified the post-End state in 0.20 seconds and post-Decline state in 0.28 seconds.

## APK delivered directly in chat

- Filename: `S-Caller-Premium-2.0.2-preview.apk`
- Size: 10,880,501 bytes (approximately 10.9 MB)
- SHA-256: `71e2be270c15221bef197ba630bf96a162e8c7500fa8131ce946757b6bf1c9ad`
- Build type: debug-signed personal testing preview

This checksum identifies the locally built APK delivered in chat. Its signing-certificate SHA-256 is `694692db97b77dec29a1776a243640837dd185187a5cfc0db63699b9af99e884`, matching the previous chat-delivered 2.0.0 and 2.0.1 previews, and its version code is higher. It can update either of those particular previews in place. Package/signature compatibility was verified; an upgrade installation was not separately exercised.

GitHub Actions signs its own artifact with a runner-local debug certificate, so its bytes and checksum are different even though the application source matches. Switching between separately signed previews may require uninstalling the previous Premium preview. Neither package replaces the original S Caller APK in place.

The earlier 2.0.0 chat artifact was 11,307,128 bytes with SHA-256 `6ef03edf54231099dabcc6ee2e299c70dc3f04f832770514e7bbbd4d2734dde6`; its initial build-only verification was [run 46012785520](https://github.com/saurabhsahu20-svg/s-caller-2.0/actions/runs/46012785520).

## Required phone acceptance

Use [DEVICE_TEST_PLAN.md](DEVICE_TEST_PLAN.md), starting with incoming calls while the Motorola Edge 60 Pro is locked with its screen off, while another app is open, and after swiping S Caller Premium out of Recents. Verify Answer and Decline on separate calls, then verify an ordinary outgoing call and audio controls.

The phone's exact Android build, SIM/carrier behavior and OEM settings remain unverified. A build pass is not a claim that the reported visibility bug is fixed on the actual phone, that every Android device is supported, or that the app is bug-free.
