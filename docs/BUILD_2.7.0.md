# S Caller Premium 2.7.0 preview — verified build

Source [commit `10b3aa1c3305838d64a53175564d4a432c08c2b5`](https://github.com/saurabhsahu20-svg/s-caller-2.0/commit/10b3aa1c3305838d64a53175564d4a432c08c2b5) completed [workflow run 46166301291](https://github.com/saurabhsahu20-svg/s-caller-2.0/actions/runs/46166301291). The delivered APK uses the retained preview signer and contains the same application payload as the APK tested by that run.

## What changed

- Removed the unavailable Call recording card and shortcut. Call waiting/carrier settings remain.
- Persistent speed dial on keys 2–9: assign an exact contact number or enter one; Save does not call. Hold a configured key on an empty keypad to call through the existing permission/SIM controls. Short taps still type digits; populated drafts and changed held targets cannot trigger a shortcut.
- Explicit number actions: Paste validates one clipboard text item and fills a draft, Save to contacts opens Android's editor, and Last outgoing number fills a reviewable draft from permitted call history. These actions never place a call themselves.
- Polished number field and key surfaces, assigned-person labels when space permits, fixed match-panel geometry and pinned Call/backspace/More controls.
- A persistent keypad haptics switch that uses standard Android touch feedback. The chosen green icon, compact history, incoming slider and saved SIM preferences remain.

Details: [2.7 behavior](FEATURES_2.7.md). Previous verified release: [2.6 report](BUILD_2.6.0.md).

## Observed checks

| Check | Result |
| --- | --- |
| App and test compilation, packaging and signatures | Passed |
| JVM tests | 137 passed; 0 failed or skipped |
| Android lint | 0 errors; 26 warnings |
| Python evidence/parser/transport tests | 25 passed |
| Android 8 / API 26 feature instrumentation | 74 passed |
| Android 17 / API 37 feature instrumentation | 74 passed |
| Android 17 virtual-modem Telecom checks | 14 passed; 0 failed or unexercised |
| Runtime cleanup | 0 errors |

New feature checks cover malformed or changed speed-dial data, full-number persistence, same-name contact choice, explicit Save/removal, actual MainActivity preference restoration, exact clipboard drafts and invalid-paste preservation, intercepted Contacts editor intents, touch-input tap versus hold, changed-target cancellation, number-action gating and retained bounds. Settings checks cover recording removal, haptics and carrier callbacks. Existing search, swipe, history deletion, incoming slider, SIM, icon and navigation checks also pass. Physical vibration is not established by a switch test.

The virtual-modem run assigns a synthetic speed-dial number through the app's visible editor, independently verifies no live call during assignment, presses and holds the observed key using touch input, checks a fresh outgoing Telecom call with that full number, ends it and removes the fixture assignment. It also retains exact keypad dialing, locked incoming answer/End, cold-background decline, second-call waiting/hold, swap and a conference parent with both child calls. No physical phone call or message is sent.

Raw results: [API 26 features](runtime/2.7.0-api26-feature-summary.json), [API 37 features](runtime/2.7.0-api37-feature-summary.json), [Telecom checks](runtime/2.7.0-emulator-summary.json), [build and artifact identity](runtime/2.7.0-build-verification.json). Screenshots, UI XML and logs are retained in the workflow's evidence artifacts for their GitHub retention period. Lint warnings remain visible in the report and do not fail the configured lint gate.

## Delivered APK

| Field | Verified value |
| --- | --- |
| Filename | `S-Caller-Premium-2.7.0-preview.apk` |
| Version | `2.7.0-preview` / `20700` |
| Package | `com.scaller.premium.preview` |
| Minimum / target SDK | 26 / 37 |
| Size | 11,525,824 bytes |
| APK SHA-256 | `aa080a6d1813eea231fbfbf170587ebe67e5a415258c1671e354c4e7b08902ba` |
| Signing certificate SHA-256 | `bb734212d7dc70253bc443a460969797cd987938287fbb14ada19d5f2471a92f` |
| Signature verification | APK Signature Scheme v2 and v3 |
| Tested CI APK SHA-256 | `b25abf9587411e87ac3a351a549b6560b5654a0a8273c371fdb4ba836e6f4503` |
| Unchanged application entries after signing | 70 non-META-INF entries |
| Owner-selected icon | Original bytes; SHA-256 `df423e57ca45dbe9cae3e1c7921405634e1bc2350f6dd2553c6d87ad7726d0b1` |

The signer matches the chat-delivered 2.1–2.6 Premium previews, allowing normal updates over those matching packages. Independently signed GitHub CI artifacts and older 2.0.x previews can have different certificates. The retained private signing key is outside the repository.

## Physical-device scope

These results come from disposable Android 8 and Android 17 emulators and synthetic fixtures. Motorola Edge 60 Pro firmware, physical SIM/carrier routing, cellular audio, Bluetooth, physical dual-SIM behavior and vibration hardware remain device acceptance checks in the [device plan](DEVICE_TEST_PLAN.md). This is a personal-testing preview with no zero-bug or universal-device claim.
