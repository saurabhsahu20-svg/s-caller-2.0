# S Caller Premium 2.5.0 preview — verified build

The source in [commit `aba0a3f9a743cc60bac2448641594798781830e6`](https://github.com/saurabhsahu20-svg/s-caller-2.0/commit/aba0a3f9a743cc60bac2448641594798781830e6) completed [workflow run 46155269644](https://github.com/saurabhsahu20-svg/s-caller-2.0/actions/runs/46155269644). The delivered APK uses the retained chat-preview signer and contains the same application payload as the APK tested in that run.

## What changed

- Live name/number search with an explicit direct-call action, separate number editing and saved-contact editing.
- Fixed-height keypad matches, distinct fill-number and Call controls, and preserved invalid pasted/imported text.
- One Recents card per visible number, combining incoming, outgoing and missed records; History retains each event's recorded time and duration.
- Single-event deletion and group deletion with confirmed, frozen record IDs. A new record arriving while confirmation is open is preserved.
- Request-generation and intent-sequence checks, fresh SIM validation, and a bounded duplicate-dispatch guard. Activity recreation restores edited digits without restoring executable requests.

Details: [2.5 feature behavior](FEATURES_2.5.md). Previous verified build: [2.4 report](BUILD_2.4.0.md).

## Observed results

| Check | Result |
| --- | --- |
| Build, app/test compilation and package verification | Passed |
| JVM tests | 117 passed; 0 failed or skipped |
| Android lint | 0 errors; 23 warnings |
| Python live-state parser and modem-transport tests | 17 passed |
| Android 8 / API 26 feature instrumentation | 44 passed |
| Android 17 / API 37 feature instrumentation | 44 passed |
| Android 17 real virtual-modem Telecom gates | 13 passed; 0 failed or unexercised |
| Runtime fixture cleanup | 0 errors |

The feature instrumentation covers live search, exact callback recipients, repeated physical keypad taps, compact large-font layout, pasted-number validation, actual Android country normalization, grouped history, cancellation, exact-ID individual deletion, group deletion with a late-arriving record, and dial-intent replacement/recreation. Component call callbacks do not establish carrier connectivity; the separate outgoing gate supplies the platform-call evidence.

The new outgoing gate types `15551230005` through the installed keypad, verifies no call exists during entry, taps the green Call button, observes one fresh cellular call in Telecom, independently checks the full number on the real call screen, and ends that exact call. It injects neither DIALING nor ACTIVE. The retained incoming gates check secure-lock Answer/End, process recreation and Decline, second incoming-call visibility, Hold & answer, Swap, platform conference parent/children, and cleanup.

Raw summaries: [API 26 features](runtime/2.5.0-api26-feature-summary.json), [API 37 features](runtime/2.5.0-api37-feature-summary.json), [Telecom](runtime/2.5.0-emulator-summary.json), [build and artifact identity](runtime/2.5.0-build-verification.json). Full logs, XML hierarchies and screenshots are in that workflow's evidence artifacts while GitHub retains them.

Lint warnings remain nonblocking dependency/version, API/style and resource recommendations. They are reported separately from application or test failures.

The earlier run 46154100135 stopped at two instrumentation issues: the history flow did not wait for deletion feedback to clear before a physical More tap, and ActivityScenario lost lifecycle tracking after the tested Activity correctly changed its launch Intent. The history failure was consistent with the Snackbar covering the footer. The follow-up waits for the complete success-feedback lifecycle and restores launch metadata only during fixture teardown, after number-replacement and no-call assertions. The exact-ID, frozen-group and physical-menu assertions remain required. API 28+ confirmation images now capture the asserted dialog window directly. The earlier run did not exercise Telecom. Its [failure observations](runtime/2.5.0-initial-verification-failure.json), [API 26 summary](runtime/2.5.0-initial-api26-feature-summary.json) and [API 37 summary](runtime/2.5.0-initial-api37-feature-summary.json) are retained.

## Delivered APK identity

| Field | Verified value |
| --- | --- |
| Filename | `S-Caller-Premium-2.5.0-preview.apk` |
| Version | `2.5.0-preview` / `20500` |
| Package | `com.scaller.premium.preview` |
| Minimum / target SDK | 26 / 37 |
| Size | 11,411,136 bytes |
| APK SHA-256 | `46e30ac848f595b284aa31125498eee42bafeaabda9f3ac5625d112609d36a71` |
| Signing certificate SHA-256 | `bb734212d7dc70253bc443a460969797cd987938287fbb14ada19d5f2471a92f` |
| Signature verification | APK Signature Scheme v2 and v3 |
| Tested CI APK SHA-256 | `900db667f20ca93de0caffe80abcefe48c47e403c81b8dc5e0e9f71c90e90f2c` |
| Identical application entries after signing | 70 non-META-INF entries |
| Owner's selected icon | Original image bytes preserved; SHA-256 `df423e57ca45dbe9cae3e1c7921405634e1bc2350f6dd2553c6d87ad7726d0b1` |

The signer matches the chat-delivered 2.1–2.4 Premium previews, allowing a normal update over those matching packages. Independently signed GitHub CI artifacts and older 2.0.x previews use a different signer. The private key stays outside the repository.

## Limits and device acceptance

These results come from disposable Android 8 and Android 17 emulators with synthetic fixtures. They do not establish Motorola Edge 60 Pro firmware, physical SIM/carrier connectivity, real call audio, Bluetooth or real dual-SIM behavior. The [device plan](DEVICE_TEST_PLAN.md) includes the exact 2.5 search, dial and grouped-deletion checks to run on the phone. No real phone call or message was sent by automation.

The implementation remains a personal-testing preview, with no claim of zero bugs or universal manufacturer compatibility. Existing recording availability, incoming-call setup and carrier-dependent controls retain their documented limits.
