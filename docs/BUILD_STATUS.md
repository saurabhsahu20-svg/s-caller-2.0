# Verified S Caller Premium 2.2.0 preview — 27 November 2026

## Current build and scope

**Build verification, 19 Android feature checks and all 7 incoming-call checks passed in [GitHub Actions run 46033250907](https://github.com/saurabhsahu20-svg/s-caller-2.0/actions/runs/46033250907).** The tested source is [`804637456282f35a2829c768ee7e870b484dd75b`](https://github.com/saurabhsahu20-svg/s-caller-2.0/commit/804637456282f35a2829c768ee7e870b484dd75b); the main feature implementation is [`65da81945a0e6056052bcb2427e6d695493c1b16`](https://github.com/saurabhsahu20-svg/s-caller-2.0/commit/65da81945a0e6056052bcb2427e6d695493c1b16).

Version 2.2 adds emerald AMOLED appearance, contact-photo editor handoff, local Favorites, contact/number counts, combined contact/recent-call search, WhatsApp and Telegram shortcuts, persistent swipe controls, one-handed keypad choices, optional flip-to-silence and saved-name announcement policies, an actual in-call audio-output chooser, device audio-capability information, and SIM/network settings access. See [FEATURES_2.2.md](FEATURES_2.2.md) for exact behavior, prerequisites and platform references. No private names, numbers or photos from the reference screenshots are bundled in the app or tests.

## Verification results

| Gate | Observed result |
| --- | --- |
| Application and instrumentation APK compilation | Passed |
| JVM unit tests | 33 passed |
| Android lint | Passed; 0 errors, 22 nonblocking warnings |
| Android UI, preferences and intent instrumentation | 19 passed; 19 successful per-test status records and shell exit code 0 |
| Incoming-call runtime suite | All 7 passed on Android 17 / API 37 |
| Runtime-evidence parser tests | All 6 passed |
| Final delivered APK signature | Verified with APK Signature Schemes v2 and v3 |
| Delivered APK manifest | Package `com.scaller.premium.preview`; version `2.2.0-preview`; code `20200`; minimum API 26; target API 37 |
| Crash buffer after runtime checks | Empty: 0 bytes |
| Runtime cleanup | No errors reported |
| Actual app-screen visual review | No blocking clipping, unreadable controls or incorrect hand placement found in the captured emulator views |
| Motorola Edge 60 Pro, real carrier/SIM, audio, sensors and external apps | Acceptance not run |

JVM coverage includes call selection, query cancellation, SMS/international-recipient validation, flip-to-silence policy and saved-name announcement policy. These policy checks do not simulate hardware sensors, a speech engine, real carrier audio or audible caller-name speech.

The first 2.2 workflow, [run 46032719832](https://github.com/saurabhsahu20-svg/s-caller-2.0/actions/runs/46032719832), stopped at a narrow lint false positive for `TelecomManager.silenceRinger`. The final implementation places the operation in a small helper that rechecks `defaultDialerPackage` immediately before the call and scopes its annotation to the legitimate default-phone-role alternative. No privileged permission was added. The final run passed lint with the results above.

### Android feature checks

The 19 checks use real Compose input and Android Intent/Uri objects. Actions are counted or intercepted so these checks do not place outgoing calls, send messages or modify real contacts.

| Coverage | Verified behavior |
| --- | --- |
| Swipe release and reuse | Right calls once after release beyond the threshold; left messages once; rows rebound and remain reusable |
| Partial, reversed or cancelled swipes | No action, including cancellation after crossing the threshold |
| Vertical scrolling and RTL | The parent actually scrolls without call/message activation; physical right/left directions remain correct in RTL |
| Swipe preference off | Drags do not act; ordinary taps, accessibility actions and child buttons remain usable |
| Fully disabled row | No gesture, tap or custom accessibility action |
| Contact-card child controls | Photo, Favorite, WhatsApp, Telegram, Message and Call each invoke only their own callback, without bubbling into a row call |
| Favorites | Persist across a new preferences owner; changing one favorite preserves the others |
| Navigation and preferences | Favorites and the Settings gear work; the one-handed choice survives activity recreation |
| One-handed geometry | Left/right alignment is physical in LTR and RTL; narrow available widths are respected |
| SMS composer | One normalized recipient, correct `ACTION_SENDTO`/`smsto` intent, and no message body or send command |
| Social shortcuts | Correct service and recipient; local numbers require an explicit country code rather than a guessed recipient; no message content |
| Contact editor | Targets the selected contact lookup/ID using an edit intent, without writing contact data itself |

The unmodified runner summary is retained as [runtime/2.2.0-feature-summary.json](runtime/2.2.0-feature-summary.json). Its source artifact filename is `swipe-instrumentation-summary.json`; the suite now covers more than swipes. The recorded interval was 16:29:21–16:31:05 UTC on 27 November 2026.

### Incoming-call regression

The separate suite used Android Telecom with the emulator's virtual modem. It verified:

1. App launch and default-dialer setup.
2. A secure, screen-off incoming call waking the screen and showing the correct Answer/Decline controls.
3. Answer connecting the same virtual Telecom call.
4. The application staying alive and actually posting ongoing notification `1003` after Answer.
5. End call removing the call while the secure keyguard remained locked.
6. Incoming-call visibility after the background process was confirmed absent and then recreated.
7. Decline removing the second call while preserving the secure lock.

The first call retained app PID `4865` after Answer. For the cold-process check, `am kill` left no app PID before the incoming call; the call recreated the process as PID `5803`. This was not a force-stop test. The observed live call-state sequence for `TC@1` was RINGING → ACTIVE → DISCONNECTING → REMOVED; `TC@2` was RINGING → REMOVED after Decline. The crash buffer was empty and cleanup reported no errors.

The system image was Android 17 / API 37, model `sdk_gphone64_x86_64`, fingerprint `google/sdk_gphone64_x86_64/emu64xa:17/CE2A.260420.051.A3/16571990:userdebug/dev-keys`. The unmodified call summary is retained as [runtime/2.2.0-emulator-summary.json](runtime/2.2.0-emulator-summary.json). The recorded interval was 16:31:05–16:32:01 UTC. Timing fields include diagnostic and polling overhead; they are not phone latency benchmarks.

### Visual review and evidence retention

The actual Settings, Favorites permission state, left-handed keypad and right-handed keypad captures were reviewed. Labels and controls were readable, keys were positioned on the intended physical side, and the empty-number Call button was correctly disabled. Incoming and ongoing call-screen controls were also reviewed; the ongoing view showed the actual Speaker route. These observations cover the captured emulator configuration, not every font size, orientation or physical device.

The isolated `feature-contact-card.png` fixture has a black contact title on a dark card. Its test wrapper uses a plain Box without a Surface/Scaffold to supply the foreground content color; the title inherits the default. Production cards are inside MainActivity's Scaffold. A production contrast defect has not been established by this fixture, but this image should not be distributed as a polished preview. The remaining card labels and controls were readable, and the child-action routing test passed.

Full logs, screenshots, UI hierarchies and runner output are in the workflow artifact **Android-17-call-smoke-evidence**, ID `15216290917`. Its ZIP SHA-256 is `25594bd37bf227ca4a7f9d59561d161fe43452e81dbcd8af6bef7a22a92f284a`. The artifact has **14-day retention**; both unmodified JSON summaries remain in this repository.

## Chat-delivered APK identity

| Field | Value |
| --- | --- |
| Filename | `S-Caller-Premium-2.2.0-preview.apk` |
| Package | `com.scaller.premium.preview` |
| Version / code | `2.2.0-preview` / `20200` |
| Minimum / target API | 26 / 37 |
| Size | 11,009,375 bytes |
| SHA-256 | `d404f03735b25ddac390f16575e07238e3f072eb28a2adb5e8ab262dd13a2aef` |
| Signing-certificate SHA-256 | `bb734212d7dc70253bc443a460969797cd987938287fbb14ada19d5f2471a92f` |
| Verified signature schemes | v2 and v3 |

The delivered APK is the successful CI APK re-signed with the retained preview key. All **66 non-META-INF ZIP entries are byte-identical** to the tested CI APK: application code and resources were preserved. The CI APK's SHA-256 is `30aeb1fa0157eb522f50b514abe25c8e44091f787d79f1ae7eb58eceaea3ed19`; its signed bytes differ because CI used its runner-local signing identity.

The delivered certificate matches the prior **chat-delivered 2.1.0 preview**, and version code `20200` is higher than `20100`. This makes 2.2.0 eligible for an **in-place update over that particular preview**, without uninstalling it. Package/signature/version compatibility was verified; an actual physical-phone upgrade was not separately tested. Earlier chat 2.0.x builds and independently signed workflow artifacts can have different certificates and may require a fresh installation of the Premium preview. The original S Caller app is a separate package.

This remains a personal testing preview. The signing key is retained outside the public repository.

## Conditional speech and phone acceptance

**Caller-name speech is conditional and is not verified as audible during real SIM ringing.** It requires an eligible saved contact, the requested permissions, a suitable installed offline voice and granted audio focus. Android Telecom can deny speech audio focus while a SIM call rings. The app then skips the announcement; it does not override the denial or take over ringtone ownership. Passing policy tests proves selection and cancellation rules, not audible speech. Details are in [FEATURES_2.2.md](FEATURES_2.2.md).

Use [DEVICE_TEST_PLAN.md](DEVICE_TEST_PLAN.md) for Motorola Edge 60 Pro acceptance, including locked/background incoming calls, actual upgrade behavior, dual-SIM/carrier calling, real audio outputs, sensors, external contact/SMS/social apps and conditional speech. Those device checks remain unrun. Emulator results do not establish that the original Motorola issue is fixed on the user's phone or that the app is bug-free.

Previous verified builds are preserved in [BUILD_2.1.0.md](BUILD_2.1.0.md) and [BUILD_2.0.2.md](BUILD_2.0.2.md).
