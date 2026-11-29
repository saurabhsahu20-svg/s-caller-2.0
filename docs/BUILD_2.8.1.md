# S Caller Premium 2.8.1 preview — verified build

Source [commit `9811f08b415f2238bfafa102cf68289cc554b7b9`](https://github.com/saurabhsahu20-svg/s-caller-2.0/commit/9811f08b415f2238bfafa102cf68289cc554b7b9) completed [workflow run 46227937705](https://github.com/saurabhsahu20-svg/s-caller-2.0/actions/runs/46227937705). The delivered APK uses the retained preview signer and has byte-identical application entries to that run's tested APK.

## What changed

- Fixed swipe actions after searching Contacts by name or phone number. The search branch previously used a separate clickable row with no swipe handler or message callback. It now uses the same `SwipeActionRow` as Contacts: physical right calls the selected full number, physical left opens its message composer, and the saved swipe preference applies in search too.
- Tapping a contact name opens contact details. The selected number appears first, followed by that saved contact's other numbers. Each number has explicit Call and Message buttons. Edit contact, Delete contact and Close remain separate actions; opening or editing details does not place a call.
- Delete contact first requests Contacts write access if needed, then prepares a fresh confirmation showing the saved name, all numbers and linked-contact/account scope. Permission approval alone never deletes. The confirmed request is checked against the provider's contact identity and linked-source versions before the single-contact deletion; changed, missing, read-only or unavailable records return a recoverable result. Call history stays separate.
- Keyed search-result state cancels an unfinished drag if that result is replaced. Search text changes do not themselves call anyone. Explicit phone buttons, edit-number and history menu actions retain their original callbacks. Busy deletion states block repeated confirmation and dismissal; the details sheet can scroll with larger text and many numbers.
- The contact-details sheet matches status/navigation icon contrast to the selected app theme. At larger font sizes or narrow widths, Call and Message stack at full width. Its large-text regression measures the actual dialog font scale at 1.6, requires a single-line Message label without visual overflow, and checks scrolling to the management actions.
- The 2.8 Settings call-setup card and full-screen incoming/outgoing saved-contact photos remain. The original icon, fixed dialpad, speed dial, grouped history, SIM selection and multi-call controls remain; call recording stays removed.

Details: [2.8.1 behavior](FEATURES_2.8.1.md). Previous verified release: [2.8 report](BUILD_2.8.0.md).

## Observed checks

| Check | Result |
| --- | --- |
| App/test compilation, packaging and signatures | Passed |
| JVM tests | 140 passed; 0 failed or skipped |
| Android lint | 0 errors; 28 warnings |
| Python evidence/parser/transport tests | 25 passed |
| Android 8 / API 26 feature instrumentation | 98 passed; 0 skipped |
| Android 17 / API 37 feature instrumentation | 98 passed; 0 skipped |
| Focused contact-search/details/deletion cases within each native suite | 15 executed and passed |
| Android 17 virtual-modem Telecom checks | 14 passed; 0 failed or unexercised |
| Runtime cleanup | 0 errors |

The native totals come from the raw runner's declared total, distinct test start/success records and final successful result. The report requires the exact full set of class/method names declared in this tested source tree on both APIs. It separately requires every contact-search, contact-card, details-sheet, deletion-provider and MainActivity contact-details navigation case. Failed, ignored and assumption-skipped records are rejected.

Search regression tests type progressive names and phone-number fragments, then send physical horizontal gestures through the production compact search result. They verify full-number callbacks, one action per completed swipe, unchanged search text, disabled-swipe behavior and cancellation when a result changes mid-drag. The name, numeric-search, details, large-text and confirmation screenshots are fresh captures from this run.

The contact-details UI tests verify selected-number ordering, exclusion of another contact's rows, separate management/number callbacks and scrollable large-text layouts. The confirmation test checks Cancel, explicit confirmation and disabled actions/Back while busy. The separate real MainActivity flow inserts synthetic multi-number Contacts entries, opens search and details, verifies Cancel preserves data, and verifies confirmed deletion removes only the target fixture. Native Contacts-provider tests run against their own synthetic fixtures. No user contact is involved.

The full suite retains the 2.8 photo-loader/presentation and call-setup navigation cases. The separate virtual-modem run verifies exact keypad and speed-dial outgoing calls, locked incoming wake/answer/End, cold-background decline, waiting-call hold, swap and an actual conference parent with both original child calls. It finishes with all fixture calls removed. The virtual modem uses synthetic numbers and does not place a physical SIM call or send a message.

Raw results: [API 26 features](runtime/2.8.1-api26-feature-summary.json), [API 37 features](runtime/2.8.1-api37-feature-summary.json), [Telecom checks](runtime/2.8.1-emulator-summary.json), and [build, named test and artifact identity](runtime/2.8.1-build-verification.json). Screenshots, UI XML and raw logs remain in the workflow artifacts for their GitHub retention period. Lint warnings remain visible in the report.

## Delivered APK

| Field | Verified value |
| --- | --- |
| Filename | `S-Caller-Premium-2.8.1-preview.apk` |
| Version | `2.8.1-preview` / `20801` |
| Package | `com.scaller.premium.preview` |
| Minimum / target SDK | 26 / 37 |
| Size | 11,677,475 bytes |
| APK SHA-256 | `fbdf774e9c70a44ffc3211593f0a5c6dc3df5158905619ff2f1d6fbc4c475620` |
| Signing certificate SHA-256 | `bb734212d7dc70253bc443a460969797cd987938287fbb14ada19d5f2471a92f` |
| Signature verification | APK Signature Scheme v2 and v3 |
| Tested CI APK SHA-256 | `48ba4706bbccdd560a43874f283079fc9b61213803abffe5fa7b17d6219ad50b` |
| Unchanged application entries after signing | 70 non-META-INF entries |
| Owner-selected icon | Original bytes; SHA-256 `df423e57ca45dbe9cae3e1c7921405634e1bc2350f6dd2553c6d87ad7726d0b1` |

The signer matches the chat-delivered 2.1–2.8 Premium previews, allowing normal updates over those matching packages. Independently signed GitHub CI artifacts and older 2.0.x previews may use different certificates. The retained private key remains outside the repository.

## Test scope and physical-device limits

The contact-search call/message checks use the production UI with synthetic contact data and counted callbacks. They establish gesture routing to the exact number, not an end-to-end physical SIM call originating from a real saved contact search. The provider/navigation checks manipulate synthetic emulator Contacts rows and do not establish every manufacturer's account-sync or permission-dialog behavior.

Motorola Edge 60 Pro firmware, real SIM/carrier routing, cellular audio, Bluetooth, physical dual-SIM behavior and vibration hardware remain device acceptance checks in the [device plan](DEVICE_TEST_PLAN.md). Saved-contact photo display still depends on the available photo and its resolution. This is an emulator-verified personal-testing preview with no zero-bug or universal-device claim.
