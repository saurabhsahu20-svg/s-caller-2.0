# S Caller Premium 2.6.0 preview — verified build

Source [commit `61bc0f760d7928c9b79d2542103044cd87e0f936`](https://github.com/saurabhsahu20-svg/s-caller-2.0/commit/61bc0f760d7928c9b79d2542103044cd87e0f936) completed [workflow run 46160965367](https://github.com/saurabhsahu20-svg/s-caller-2.0/actions/runs/46160965367). The delivered APK uses the retained preview signer and contains the same application payload as the APK tested in that run.

## What changed

- Compact Recents rows: tap the body for full history; the phone button calls. Social actions, detailed totals and the timeline are inside the history sheet. Exact individual/group deletion and editing remain available.
- A pinned incoming-call slider: right and release to Answer/Hold & answer, left and release to decline the ringing caller. Short, cancelled, vertical, off-thumb and stale gestures do not act. Active calls keep End call.
- Settings and Keypad share persistent Calling SIM choices: System default, Ask every time or an exact saved SIM. Reported slot/carrier details distinguish available choices; a removed saved SIM never silently selects another ordinary-call account.
- Saved SIM preferences are checked against fresh accounts and the current outgoing request. A positive Android emergency classification uses Android routing; no emergency call was made in testing.
- More compact headings, setup prompt and filter chips, with the owner's selected green icon retained.

Details: [2.6 behavior](FEATURES_2.6.md). Previous verified build: [2.5 report](BUILD_2.5.0.md).

## Observed results

| Check | Result |
| --- | --- |
| Build, app/test compilation and package verification | Passed |
| JVM tests | 127 passed; 0 failed or skipped |
| Android lint | 0 errors; 24 warnings |
| Python parser, modem and slider-oracle tests | 20 passed |
| Android 8 / API 26 feature instrumentation | 61 passed |
| Android 17 / API 37 feature instrumentation | 61 passed |
| Android 17 real virtual-modem Telecom gates | 13 passed; 0 failed or unexercised |
| Runtime fixture cleanup | 0 errors |

Feature coverage includes physical row taps versus call/swipe actions, full history, exact-ID individual deletion and frozen group deletion; incoming right/left releases and cancellation, pending/changed-call guards, accessible actions and RTL; SIM policy, exact selected-account callbacks, persistence and actual Settings-to-Keypad restoration. Existing search, keypad, icon and dial-intent checks also pass. Component callbacks alone do not establish network routing.

The separate outgoing gate enters `15551230005` on the installed keypad, verifies no call during typing, observes one fresh cellular Telecom call after Call, independently checks its full displayed number and ends that exact call. Incoming gates physically drag the installed slider using fresh observed UI bounds, then independently check secure-lock answer, process-recreated decline, waiting-call hold, swap and a conference parent with both real child calls. Final live calls are empty.

Raw summaries: [API 26 features](runtime/2.6.0-api26-feature-summary.json), [API 37 features](runtime/2.6.0-api37-feature-summary.json), [Telecom](runtime/2.6.0-emulator-summary.json), [build and APK identity](runtime/2.6.0-build-verification.json). Full screenshots, XML and logs remain in the workflow's evidence artifacts while retained by GitHub. Lint warnings are nonblocking recommendations, not hidden test failures.

## Delivered APK identity

| Field | Verified value |
| --- | --- |
| Filename | `S-Caller-Premium-2.6.0-preview.apk` |
| Version | `2.6.0-preview` / `20600` |
| Package | `com.scaller.premium.preview` |
| Minimum / target SDK | 26 / 37 |
| Size | 11,476,672 bytes |
| APK SHA-256 | `f079e5c24d137dcbb1a01acdf10778820ae1d47e4ebd717cf8590d16aa3e6f05` |
| Signing certificate SHA-256 | `bb734212d7dc70253bc443a460969797cd987938287fbb14ada19d5f2471a92f` |
| Signature verification | APK Signature Scheme v2 and v3 |
| Tested CI APK SHA-256 | `1742cd21c903bf951399a95e860432628233b88f292eb9a79d0fa7c93bad549e` |
| Identical application entries after signing | 70 non-META-INF entries |
| Selected icon bytes | Original image preserved; SHA-256 `df423e57ca45dbe9cae3e1c7921405634e1bc2350f6dd2553c6d87ad7726d0b1` |

The signer matches the chat-delivered 2.1–2.5 Premium previews, allowing a normal update over those matching packages. Independently signed GitHub CI artifacts and older 2.0.x previews can have different signers. The private key remains outside the repository.

## Physical-device scope

These observations come from disposable Android 8 and Android 17 emulators with synthetic fixtures. They do not establish Motorola Edge 60 Pro firmware behavior, physical SIM/carrier routing, real cellular audio, Bluetooth or physical dual-SIM compatibility. Follow the [device plan](DEVICE_TEST_PLAN.md) for those acceptance checks. No real phone call or message was sent by automation. This remains a personal-testing preview without a zero-bugs or universal-device claim.
