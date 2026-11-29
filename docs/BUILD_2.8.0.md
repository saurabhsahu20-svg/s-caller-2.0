# S Caller Premium 2.8.0 preview — verified build

Source [commit `4286f7b5aefee49bb7c3a22721b119196007cc9e`](https://github.com/saurabhsahu20-svg/s-caller-2.0/commit/4286f7b5aefee49bb7c3a22721b119196007cc9e) completed [workflow run 46171550158](https://github.com/saurabhsahu20-svg/s-caller-2.0/actions/runs/46171550158). The delivered APK uses the retained preview signer and has byte-identical application entries to that run's tested APK.

## What changed

- Removed the call-setup banner from Recents and the other main lists. Settings now groups the five calling-access actions in one expandable card near the top: default phone, notifications, incoming-alert channel, full-screen incoming calls and calling permission. The same controls remain available after setup is complete.
- Incoming and outgoing call screens use the current contact's available local photo as a full-screen background. Shaded identity and control surfaces keep names, numbers and actions readable. Photo layouts pin the incoming slider and the outgoing/connected hang-up control while the remaining content can scroll.
- The photo loader runs provider reads and decoding off the UI thread, limits dimensions/pixels, uses AndroidX ExifInterface 1.4.2 for EXIF orientation (including short JPEGs on Android 8) and hides the previous caller's image as soon as caller identity or URI changes. Missing or unreadable photos use the initials/silhouette fallback; conferences do not borrow one participant's portrait.
- The original icon, speed dial, fixed dialpad, grouped history, edit/delete actions, SIM selection and existing call controls remain. Call recording remains removed.

Details: [2.8 behavior](FEATURES_2.8.md). Previous verified release: [2.7 report](BUILD_2.7.0.md).

## Observed checks

| Check | Result |
| --- | --- |
| App/test compilation, packaging and signatures | Passed |
| JVM tests | 140 passed; 0 failed or skipped |
| New photo-budget JVM cases | 3 passed |
| Android lint | 0 errors; 27 warnings |
| Python evidence/parser/transport tests | 25 passed |
| Android 8 / API 26 feature instrumentation | 85 passed; 0 skipped |
| Android 17 / API 37 feature instrumentation | 85 passed; 0 skipped |
| New photo/setup cases within each native suite | 11 executed and passed |
| Android 17 virtual-modem Telecom checks | 14 passed; 0 failed or unexercised |
| Runtime cleanup | 0 errors |

The native totals come from the raw runner's declared total, distinct test start/success records and final successful result. Every new photo-loader, photo-presentation and setup test is checked by class/method name on both APIs; ignored, failed or assumption-skipped records are rejected. The new navigation regression exercises actual Recents → Settings → recreation → Recents behavior. Setup tests cover all five callbacks and incomplete/complete access states.

Photo checks exercise the production presentation with synthetic artwork: full-scene coverage, incoming answer/decline IDs, outgoing/connected actions, bright-image contrast in the Light theme, compact large-font controls and missing-photo/conference fallback. Native decoder checks cover bounded off-thread reads, stream closure, missing/denied providers, eight JPEG EXIF orientations with fixtures kept below 5,000 bytes, cancellation and caller/URI changes. Fresh screenshots for these cases and the relocated Settings control are present in both API artifacts.

The separate virtual-modem run verifies exact keypad and speed-dial outgoing calls, locked incoming wake/answer/End, cold-background decline, waiting-call hold, swap and an actual conference parent with both original child calls. It finishes with all fixture calls removed. These use synthetic numbers and do not send a physical phone call or message.

Raw results: [API 26 features](runtime/2.8.0-api26-feature-summary.json), [API 37 features](runtime/2.8.0-api37-feature-summary.json), [Telecom checks](runtime/2.8.0-emulator-summary.json), and [build, named test and artifact identity](runtime/2.8.0-build-verification.json). Screenshots, UI XML and raw logs remain in the workflow artifacts for their GitHub retention period. Lint warnings remain visible in the report.

## Delivered APK

| Field | Verified value |
| --- | --- |
| Filename | `S-Caller-Premium-2.8.0-preview.apk` |
| Version | `2.8.0-preview` / `20800` |
| Package | `com.scaller.premium.preview` |
| Minimum / target SDK | 26 / 37 |
| Size | 11,611,939 bytes |
| APK SHA-256 | `25d9733e398d5689023ba7c941a652147a4edc7caf6b6578947d68f2c5997563` |
| Signing certificate SHA-256 | `bb734212d7dc70253bc443a460969797cd987938287fbb14ada19d5f2471a92f` |
| Signature verification | APK Signature Scheme v2 and v3 |
| Tested CI APK SHA-256 | `e9978f4eb503e8216116b07a0c250de8201f3abeaffb5d75e532f55d84a74059` |
| Unchanged application entries after signing | 70 non-META-INF entries |
| Owner-selected icon | Original bytes; SHA-256 `df423e57ca45dbe9cae3e1c7921405634e1bc2350f6dd2553c6d87ad7726d0b1` |

The signer matches the chat-delivered 2.1–2.7 Premium previews, allowing normal updates over those matching packages. Independently signed GitHub CI artifacts and older 2.0.x previews may use different certificates. The retained private key remains outside the repository.

## Photo capture and physical-device scope

Photo screenshots use synthetic artwork in the production renderer, and native decoder tests use private local image fixtures. They contain no personal contact photo. The Telecom smoke uses synthetic numbers without a seeded Contacts-provider portrait, so it does not establish end-to-end retrieval of a real saved contact photo during a physical SIM call. Display quality also depends on the resolution and crop of the photo stored in Contacts.

Motorola Edge 60 Pro firmware, real SIM/carrier routing, cellular audio, Bluetooth, physical dual-SIM behavior and vibration hardware remain device acceptance checks in the [device plan](DEVICE_TEST_PLAN.md). This is an emulator-verified personal-testing preview with no zero-bug or universal-device claim.
