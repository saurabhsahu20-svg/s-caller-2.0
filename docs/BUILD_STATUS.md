# S Caller Premium 2.3.0 preview — verification report

## Outcome and implemented scope

**The 2.3.0 preview is built and signed, and the final workflow passed all automated gates:** 80 JVM tests, 24 feature checks on Android 8, 24 on Android 17, and all 12 real-Telecom emulator checks, including Hold & answer, Swap, Merge and End conference. Physical Motorola/carrier acceptance remains unrun.

The tested source is [`a7273571f2db4e1a49629a334932a46d84ae2cf4`](https://github.com/saurabhsahu20-svg/s-caller-2.0/commit/a7273571f2db4e1a49629a334932a46d84ae2cf4), in [GitHub Actions run 46051269389](https://github.com/saurabhsahu20-svg/s-caller-2.0/actions/runs/46051269389). The application remains Android 8.0+ / minimum API 26, targeting API 37.

This update adds capability-aware waiting-call **Hold & answer**, **Swap calls**, **Add call**, **Merge calls** and conference participant management. It also removes the app's former 200-record history cap, adds call-type counts/filters, selected-call details and matching available history, explicit number selection/Copy/Share, keypad number/Latin-T9 matches and SIM controls, and the new emerald-glass adaptive launcher/header icon. Existing swipe, themes, Favorites, social shortcuts and one-handed keypad features remain. No private names, numbers or photos from the supplied screenshots are bundled.

See [FEATURES_2.3.md](FEATURES_2.3.md) for exact behavior and carrier limits, [ICON_DESIGN.md](ICON_DESIGN.md) for the icon asset and complete generation prompt, and [DEVICE_TEST_PLAN.md](DEVICE_TEST_PLAN.md) for physical acceptance.

## Verification results

| Gate | Observed result |
| --- | --- |
| Application and instrumentation APK compilation | Passed in the final workflow |
| JVM tests | 80 passed; 0 failures or skips |
| Android lint | 0 errors; 23 nonblocking warnings |
| Android 8 / API 26 feature instrumentation | 24 passed; 24 success records; runner exit 0 |
| Android 17 / API 37 feature instrumentation | 24 passed; 24 success records; runner exit 0 |
| Android 17 Telecom runtime suite | 12 passed; 0 failed, skipped or not exercised |
| Python evidence-parser/transport tests | 13 passed |
| Delivered APK signature | Verified with APK Signature Schemes v2 and v3 |
| Runtime crash buffer | No app crash markers in captured crash/main/radio logs |
| Runtime cleanup | No errors; no live calls remain after End conference |
| Physical Motorola, carrier/SIM, audio, sensors and external apps | Acceptance not run |

The build/signature facts are retained in [runtime/2.3.0-build-verification.json](runtime/2.3.0-build-verification.json). Both feature runner summaries are copied without modification: [Android 8](runtime/2.3.0-api26-feature-summary.json) and [Android 17](runtime/2.3.0-api37-feature-summary.json).

### Feature and policy coverage

The 24 Android checks on each version use actual Compose input, installed Android icon resources, persistent preferences and intercepted Android intents. They cover right/left swipe release, cancellation and reuse; vertical scrolling and physical directions in RTL; disabled gestures and accessibility alternatives; child-button routing; Favorites; navigation and saved keypad preference; left/right geometry; SMS/social/contact-editor intents; history selection routing; waiting/conference button gating and callbacks; and installed adaptive-icon layers. API 33+ also checks the monochrome icon layer. Intercepted external-app actions send no messages and place no real calls.

The 80 JVM tests include 34 multi-call policy regressions, 13 history/keypad cases, and retained selection, query, recipient-validation, flip-to-silence and saved-name policies. The waiting-call regressions cover exact identities, current and supported Hold capabilities, matching full phone accounts, a third live call, explicit foreground-drop warnings, callback ordering and a protected caller disconnecting. Passing a policy or button-callback test is not a substitute for an actual Telecom transition.

### Actual Telecom calls

All **12 runtime checks passed**, with no skipped or `not_exercised` cases. The seven retained checks cover a locked incoming call, Answer and ongoing notification/process survival, End, incoming visibility after background process death, Decline, and secure keyguard behavior. The five additional checks exercise the second caller, Hold & answer, Swap, Merge and complete conference teardown.

| Stage | First original call `TC@3` | Second original call `TC@4` | Conference |
| --- | --- | --- | --- |
| Second caller arrives | ACTIVE | RINGING | None |
| Hold & answer | ON_HOLD | ACTIVE | None |
| Swap calls | ACTIVE | ON_HOLD | None |
| Merge calls | ACTIVE child | ACTIVE child | New ACTIVE parent with exactly two children |
| End conference | Removed | Removed | Parent removed |

The observed conference parent was `8b4936a4-2902-44e2-a65f-b5acaed5fb16`; both original caller IDs were preserved as its children. Both the post-End checkpoint and final current-call lists were empty. Final diagnostics show keyguard `showing=true`, `occluded=false` and `deviceLocked=true`. No app crash markers were found in the captured crash/main/radio logs, and cleanup reported no errors.

The harness uses a disposable virtual modem and the real installed application. Live state comes from fresh `dumpsys telecom` **CallsManager → mCalls** records. The same exact call IDs must survive holding and swapping. Merge requires a new ACTIVE conference parent containing both original ACTIVE children; two unrelated ACTIVE calls do not count. Full details are retained without modification in [runtime/2.3.0-emulator-summary.json](runtime/2.3.0-emulator-summary.json).

The first seven regression checks use normal emulator console calls. For the additional concurrent caller, the test opens a separate modern modem HOST session because the console wrapper supports only one monitored inbound socket. The test reads this run's verbose startup log, uses only literal loopback, and can inject only synthetic INCOMING or teardown HANGUP. Answer/Hold/Swap/Merge still come from the app's real controls. Modem responses are diagnostic only. See [EMULATOR_TEST_PLAN.md](EMULATOR_TEST_PLAN.md) and [the recorded modem configuration](runtime/2.3.0-modem-configuration.json).

Runtime timing includes diagnostic capture and polling overhead; it is not a phone latency benchmark. The emulator provides no real cellular audio.

### Findings resolved before delivery

The initial [run 46044126824](https://github.com/saurabhsahu20-svg/s-caller-2.0/actions/runs/46044126824) passed compilation/lint, 66 initial JVM tests, 24 feature checks on both Android versions, and all seven original incoming-call regressions. Its concurrent-call case failed because the console reported success for the second event but no second call reached Telecom. The [original failed summary](runtime/2.3.0-initial-api37-summary.json) is preserved; it is not counted as a successful multiple-call test.

The next [run 46045903297](https://github.com/saurabhsahu20-svg/s-caller-2.0/actions/runs/46045903297) passed the corrected application's 75 JVM tests, lint and 24 feature checks per version. Its attempted legacy modem configuration was incompatible with the API 37 radio HAL: radio logs reported an empty `vendor.qemu.vport.modem`, and no first incoming call reached Telecom. The [failed summary](runtime/2.3.0-legacy-modem-api37-summary.json) and [requested configuration](runtime/2.3.0-legacy-modem-configuration.json) are preserved. The final test configuration restores the modern transport and uses its separate HOST session for the concurrent caller; none of the call-state assertions was weakened.

The modern-HOST [run 46048054638](https://github.com/saurabhsahu20-svg/s-caller-2.0/actions/runs/46048054638) then established that the second caller reached Telecom while the first stayed ACTIVE. It reported nine passed checks and three explicitly `not_exercised` checks: Android removed current HOLD when the second call arrived, and the app's initial guard disabled Hold & answer. Its [unaltered summary](runtime/2.3.0-support-hold-gate-summary.json) is preserved. A green job with those unavailable checks was not treated as successful Hold/Swap/Merge verification.

Source review corrected two related production issues. [AOSP Telephony defers standalone Hold while a waiting call exists](https://android.googlesource.com/platform/packages/services/Telephony/+/master/src/com/android/services/telephony/TelephonyConnection.java#1319), and [HoldTracker](https://android.googlesource.com/platform/packages/services/Telephony/+/refs/heads/main/src/com/android/services/telephony/HoldTracker.java) can remove current HOLD from both calls when two top-level calls exist. For exactly two calls on the same fully identified account, the app now allows native hold-and-answer or swapping when the relevant calls advertise HOLD or SUPPORT_HOLD. The ringing call's [foreground-drop warning](https://developer.android.com/reference/android/telecom/Connection#EXTRA_ANSWERING_DROPS_FG_CALL) still blocks unsafe answering. The SUPPORT_HOLD allowance never applies to different/unknown accounts or a third live call. Cross/unknown-account operations retain their current-HOLD requirements; swapping also rejects a third live call. Exact-ID observers handle callback order and a protected caller hanging up without duplicate commands or false timeouts. The corrected guards passed focused independent review and regression tests before the final runtime run.

The next [run 46049690448](https://github.com/saurabhsahu20-svg/s-caller-2.0/actions/runs/46049690448) passed 80 JVM tests, lint, both sets of 24 feature checks, and ten runtime checks including actual Hold & answer and Swap. It stopped at Merge because the evidence parser accepted ordinary `TC@` call IDs but rejected the canonical UUID Android assigned to the conference parent. Inspection of that run's final current-call records confirmed a new ACTIVE conference parent with two children and the same original ACTIVE child IDs; End conference was not exercised. The [unaltered failed summary](runtime/2.3.0-conference-parser-summary.json) is retained. A narrowly scoped parser correction accepts `TC@` numeric IDs or canonical UUIDs, with the existing record boundaries, required fields, duplicate rejection and exact topology assertions preserved. Its regression fixture uses the recorded parent/child structure and adds malformed UUID rejection. All 13 parser/transport tests passed before the final workflow run; no application-code change was needed for that correction.

### Visual review and evidence retention

Visual review included the installed adaptive icon and one-handed keypad on Android 8, and the actual waiting, answered/held, conference and final locked-screen captures on Android 17. The answered-call frame shows the second caller active, the first caller held and Swap/Merge controls. The conference frame shows two participants, Manage participants and End conference; the final frame shows the normal lock screen with its padlock. Some intermediate captures omit unchanged pixels in both app content and the SystemUI clock. A rendering/capture issue is a possible explanation, but the cause is unproven; those captures are not treated as proof of flawless visual rendering. The functional, accessibility and current-call-state checks passed; physical-device visual acceptance remains necessary.

Full logs, screenshots, UI hierarchies and runner output are in the final workflow's **Android-17-call-smoke-evidence** artifact, ID `15224164512`, ZIP SHA-256 `50aec34edcea2f015ab79e6f8047f654c795796541e456d2cfb0be1b135487b6`. The **Android-8-compatibility-evidence** artifact is ID `15224357501`, ZIP SHA-256 `691d8fa7624a0c799fe699e7f90a4b20544da3bddb2c66fc3806469bf48580c3`. Runtime artifacts have 14-day retention; the unmodified JSON outcomes and build identity remain in this repository.

## Chat-delivered APK identity

| Field | Value |
| --- | --- |
| Filename | `S-Caller-Premium-2.3.0-preview.apk` |
| Package | `com.scaller.premium.preview` |
| Version / code | `2.3.0-preview` / `20300` |
| Minimum / target API | 26 / 37 |
| Size | 12672704 bytes |
| SHA-256 | `00711d3cf49f6d5233a0e163808df80936fd7dd9e1704eb87ec1c0d1e0983e32` |
| Signing-certificate SHA-256 | `bb734212d7dc70253bc443a460969797cd987938287fbb14ada19d5f2471a92f` |
| Verified signature schemes | v2 and v3 |

The delivered APK is the final CI APK re-signed with the retained preview key. All **70 non-META-INF ZIP entries are byte-identical** to that tested CI APK: application code and resources were preserved. The CI APK's SHA-256 is `31ceb9ee04714c6fff6eff1f3173ba78ceea52eec7907b2618eaacb2932e900b`; the signed bytes differ because CI uses its runner-local identity.

The delivered package and certificate match the chat-delivered **2.1.0 and 2.2.0 previews**, and version code `20300` is higher. This makes it eligible for an in-place update over those particular previews without uninstalling them. Package/signature/version compatibility was verified; a physical-phone upgrade was not separately exercised. Older 2.0.x chat APKs and independently signed workflow artifacts may have different certificates. The original S Caller app remains a separate package. The retained signing key is outside the public repository.

## Remaining phone acceptance

Call waiting and conferences require the actual SIM/carrier and device to expose the necessary capabilities. Cross-SIM behavior, participant limits, separation, Bluetooth/audio routes and conference audio remain subject to physical acceptance. Android 8+ is the supported minimum configuration; testing two Android versions does not establish every manufacturer's firmware.

Saved-name speech remains optional and conditional, as documented in [FEATURES_2.2.md](FEATURES_2.2.md): Android can deny separate speech audio focus during SIM ringing. Its policy tests do not establish audible announcements on the Motorola phone. Sensor behavior and external SMS/social/contact apps also need their device checks.

This is a personal testing preview. The verified emulator results do not establish that the original Motorola incoming-call issue is fixed on the physical handset or that the app is bug-free. Previous verified builds are retained in [BUILD_2.2.0.md](BUILD_2.2.0.md), [BUILD_2.1.0.md](BUILD_2.1.0.md) and [BUILD_2.0.2.md](BUILD_2.0.2.md).
