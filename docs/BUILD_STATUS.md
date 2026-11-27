# Verified S Caller Premium 2.1.0 preview — 27 November 2026

## Added in this version

Contacts and Recents now support physical right swipe to Call and left swipe to Message. A deliberate drag must pass the action threshold and be released; partial, cancelled or pulled-back gestures return the row without activating the swipe action. The row remains in the list. Call reuses the existing permission/default-role/SIM-selection flow. Message opens the selected single recipient in an external SMS composer and never sends a message automatically.

The UI reveals green Call and blue Message actions, includes a short discovery hint, and offers visible buttons and TalkBack actions. Private entries without a number are disabled. Settings displays the actual build version.

## Verified results

Feature source: [`aaf06af0b97f5af37855a8d784ff16ddddf103ee`](https://github.com/saurabhsahu20-svg/s-caller-2.0/commit/aaf06af0b97f5af37855a8d784ff16ddddf103ee). The final test dependency is pinned at [`440e30246ccded24293ee795a67986f85625441c`](https://github.com/saurabhsahu20-svg/s-caller-2.0/commit/440e30246ccded24293ee795a67986f85625441c); this changes only the instrumentation dependency, not the application source. **Both jobs passed in [run 46028820766](https://github.com/saurabhsahu20-svg/s-caller-2.0/actions/runs/46028820766): build verification and Android 17 swipe/incoming-call testing.**

| Gate | Current result |
| --- | --- |
| APK compilation | Passed locally and in GitHub Actions |
| JVM unit tests | 13 passed; 0 failures, errors or skipped tests |
| Android lint | Passed; 0 errors, 16 nonblocking warnings in CI and 11 locally |
| Instrumentation APK compilation | Passed; app and test APK target packages checked |
| Local APK signature | Passed; APK Signature Scheme v2 |
| Android gesture/SMS instrumentation | All 10 passed on Android 17; 10 successful per-test status records and complete runner result |
| Existing incoming-call runtime suite | All 7 passed on the 2.1.0 APK |
| Runtime evidence parser tests | All 6 passed |
| Motorola Edge 60 Pro / real SIM / audio | Not run |

The five additional JVM tests validate SMS recipient normalization and reject hidden callers, multiple-recipient/query input, service codes and oversized values. Android instrumentation exercises real Compose touch events and Android Intent/Uri behavior, using callbacks/intercepted intents so the tests do not make outgoing calls or send messages. The separate incoming-call suite uses the emulator's virtual modem.

The first instrumentation attempt, [46027763941](https://github.com/saurabhsahu20-svg/s-caller-2.0/actions/runs/46027763941), passed both SMS-intent checks but the eight Compose cases stopped during Espresso initialization. Compose's transitive Espresso 3.5.0 attempted reflective `InputManager.getInstance()` access, which failed on Android 17 before the gesture assertions ran. Pinning the test-only `espresso-core:3.7.0` uses the [official compatibility fix](https://developer.android.com/jetpack/androidx/releases/test#espresso-3.7.0). No hidden-API bypass flags or weaker assertions were added.

The earlier successfully tested version remains documented in [BUILD_2.0.2.md](BUILD_2.0.2.md).

### Gesture and SMS coverage

| Behavior | Verified outcome |
| --- | --- |
| Right swipe | Calls once on release past the threshold; holding past it does not call |
| Left swipe and reuse | Messages once, returns to its place, and supports subsequent left/right gestures |
| Short swipe or pulling back | No action; row returns to its original bounds |
| Cancel after threshold | No action; row remains reusable |
| Vertical scrolling | Parent actually scrolls without either horizontal action |
| RTL layout | Physical right still calls; physical left still messages |
| Accessibility and ordinary tap | Named Call/Message actions work; tap calls once |
| Disabled/private row | No action from swipes, taps or custom accessibility actions |
| Android SMS intent | ACTION_SENDTO with the exact normalized single smsto recipient and no body/send extras |
| Composer entry point | Exactly one correctly addressed launch intent, intercepted without opening or sending a message |

The instrumentation result is retained in [runtime/2.1.0-swipe-summary.json](runtime/2.1.0-swipe-summary.json). These checks do not prove behavior inside a particular external SMS app or actual SMS delivery; those remain phone acceptance items.

### Incoming-call regression

The same run verified the real launcher and default-phone preconditions; screen-off locked incoming UI; Answer changing the same Telecom call to ACTIVE; app survival with ongoing notification 1003; End removing the call while keeping the secure keyguard; incoming visibility after an absent background process was recreated; and Decline removing the second call while keeping the lock.

App PID `4451` survived Answer. After the process was confirmed absent, the second incoming call recreated it as PID `5713`. Telecom call `TC@1` progressed through RINGING, ANSWERED, ACTIVE, DISCONNECTING, DISCONNECTED and REMOVED; `TC@2` progressed from RINGING to REMOVED after Decline. The final application crash buffer was empty and cleanup reported no errors.

The system image was Android 17 / API 37, fingerprint `google/sdk_gphone64_x86_64/emu64xa:17/CE2A.260420.051.A3/16571990:userdebug/dev-keys`. The call outcome is retained in [runtime/2.1.0-emulator-summary.json](runtime/2.1.0-emulator-summary.json). Timing fields include diagnostic/polling overhead and are not latency benchmarks.

Full logs, screenshots and hierarchies are in workflow artifact **Android-17-call-smoke-evidence**, ID `15212664876`, ZIP SHA-256 `8fd14f2072a2b4135991a80cc7672071c049cfe5f04454661b765a042249dedf`. That artifact has 14-day retention; the two summaries remain in this repository.

## Chat-delivered APK identity and installation

- Filename: `S-Caller-Premium-2.1.0-preview.apk`
- Package: `com.scaller.premium.preview`
- Version: `2.1.0-preview`, version code `20100`
- Size: 10,896,885 bytes
- SHA-256: `ffbc5eca3ad90b9bc27ab572154174b76d38e22e142affca533c950881a61c5f`
- Signing-certificate SHA-256: `bb734212d7dc70253bc443a460969797cd987938287fbb14ada19d5f2471a92f`

**A fresh installation is required over the previous chat-delivered 2.0.x previews.** Their signer was `694692db97b77dec29a1776a243640837dd185187a5cfc0db63699b9af99e884`, and the original private signing key is no longer available in this workspace. This 2.1.0 APK has a different verified signer, so Android cannot accept it as an in-place update. Uninstall the previous **S Caller Premium preview**, install this APK, then choose the default Phone role and grant access again. The original S Caller app is a separate package.

The current preview signing material is preserved separately from the public repository for subsequent builds. Do not commit private signing keys. CI uses its own runner-local debug certificate; the CI-tested app has the same source but different signed bytes from the chat-delivered APK. This remains a debug-signed personal testing preview, not a store release.

## Phone acceptance

Follow the swipe cases W1–W8 in [DEVICE_TEST_PLAN.md](DEVICE_TEST_PLAN.md), along with the locked/background incoming-call cases. A passing emulator suite does not establish Motorola firmware, carrier/SIM or audio behavior. This is a personal testing preview.

## Android contracts

The composer uses Android's [ACTION_SENDTO/smsto text-message contract](https://developer.android.com/guide/components/intents-common#Messaging). It launches directly and handles an unavailable activity, following Android's [package-visibility guidance for launching another app](https://developer.android.com/training/package-visibility/use-cases#launch-another-app). Instrumentation uses the documented [ADB AndroidJUnitRunner invocation](https://developer.android.com/studio/test/command-line#RunTestsDevice).
