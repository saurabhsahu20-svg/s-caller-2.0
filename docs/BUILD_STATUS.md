# S Caller Premium 2.4.0 preview — keypad and history verification

## Outcome

**The updated APK passed compilation, unit tests, lint, Android 8/17 feature checks and Android 17 Telecom checks.** It fixes the moving keypad, adds confirmed call-history deletion and number editing, and clearly explains recording availability.

The tested source is [`3fdfbfdd685c2d81eda1ed8fa2d75ba8a1641dea`](https://github.com/saurabhsahu20-svg/s-caller-2.0/commit/3fdfbfdd685c2d81eda1ed8fa2d75ba8a1641dea), in [workflow run 46096667882](https://github.com/saurabhsahu20-svg/s-caller-2.0/actions/runs/46096667882).

## Changes the owner can use

- Digit keys stay in place when contact match counts change. Matches open in a separate snapshot-based picker; choosing a match fills the number without calling.
- Call and backspace fit above navigation. The keypad retains physical left/right hand modes; compact layouts put messaging shortcuts in an accessible three-dot menu.
- The number field has an explicit Edit dialog for cursor changes and pasting, keeping a second keyboard from resizing ordinary dialpad entry.
- Recents cards offer **More → Edit number before call / Delete this call**. Details also offer contact editing when one saved contact is identified.
- **Select → Delete selected calls** supports multiple entries, including private-number records. Permission and confirmation are separate; only the confirmed call-log IDs are deleted. Saved contacts are retained.
- **Settings → Call recording** explains the limitation and opens general phone call settings. This APK does not record SIM calls or disable recording announcements.

See [FEATURES_2.4.md](FEATURES_2.4.md) for exact behavior, permissions, recording references and device acceptance steps.

## Observed verification

| Gate | Result |
| --- | --- |
| Application and matching instrumentation APK | Built successfully |
| JVM tests | 88 passed; 0 failures or skips, including 34 multi-call policy cases and 8 deletion-scope cases |
| Android lint | 0 errors; 23 nonblocking warnings |
| Android 8 / API 26 features | 32 passed; matching success records; runner exit 0 |
| Android 17 / API 37 features | 32 passed; matching success records; runner exit 0 |
| Android 17 virtual-modem Telecom tests | 12 passed; 0 failed or not exercised |
| Evidence-parser/transport checks | 14 passed |
| Delivered APK | Signature Schemes v2 and v3 verified |
| Owner-selected icon | Original uploaded JPEG bytes preserved |

The keypad regressions repeat taps at exactly the same physical position while results appear/change, check explicit picker selection, and exercise a 360 × 500 dp layout at 1.6× font scale. The actual app's left/right keypad screenshots and compact fixture were reviewed for visible controls and legibility.

The history flow runs the real Activity and Android call-log provider: opening/canceling confirmation preserves rows, confirming removes only the selected ID, another entry for the same number keeps its metadata, and Edit fills Keypad without an observed call. A separate provider test freezes selected IDs, adds a new same-number row, and proves it remains untouched. Tests insert and clean only their own synthetic IDs on a disposable emulator; user data is not involved. Filtered-row and deletion-confirmation screenshots were reviewed.

The Telecom suite exercises locked-screen incoming visibility, Answer/End, cold-background incoming/Decline, a waiting second call, Hold & answer, Swap, Merge and ending the conference while preserving secure keyguard. These results concern virtual modem calls, not real cellular audio. Cleanup errors: 0.

Unmodified summaries are retained for [API 26 features](runtime/2.4.0-api26-feature-summary.json), [API 37 features](runtime/2.4.0-api37-feature-summary.json), and [Telecom runtime](runtime/2.4.0-emulator-summary.json). [Build identity and artifact digests](runtime/2.4.0-build-verification.json) identify the tested and delivered files. Full images, UI hierarchies and logs are in the workflow evidence artifacts during their 14-day retention period.

## Delivered APK

| Field | Value |
| --- | --- |
| File | `S-Caller-Premium-2.4.0-preview.apk` |
| Package | `com.scaller.premium.preview` |
| Version / code | `2.4.0-preview` / `20400` |
| Minimum / target API | 26 / 37 |
| Size | 11345600 bytes |
| SHA-256 | `9b7d3ea46156b8ed31ec5b7d84e4962c1739c1097d2d8dea2442a9f56fcdb649` |
| Signing-certificate SHA-256 | `bb734212d7dc70253bc443a460969797cd987938287fbb14ada19d5f2471a92f` |
| CI APK SHA-256 | `a948130ddb8f77df56c54c9a26436a59413a5224b3580d89725df1c32962fd22` |

All 70 non-META-INF APK payload entries are byte-identical to the tested CI APK. The retained preview certificate matches the chat-delivered 2.1.0, 2.2.0, 2.3.0 and 2.3.1 versions; version code 20400 makes this eligible for an in-place update. A physical-phone upgrade was not separately exercised. Independently signed GitHub APKs and older 2.0.x previews can use different certificates.

The packaged `s_caller_icon_foreground.jpg` still matches the owner's upload, SHA-256 `df423e57ca45dbe9cae3e1c7921405634e1bc2350f6dd2553c6d87ad7726d0b1`.

## Verification corrections

The first attempt, [46093950809](https://github.com/saurabhsahu20-svg/s-caller-2.0/actions/runs/46093950809), exposed test synchronization around filtered lazy-list rows. The test now dismisses the search keyboard, waits for the exact result, scrolls by the record ID and reacquires the button. Review also found a truncated compact More label, which became the three-dot button.

The second attempt, [46094704246](https://github.com/saurabhsahu20-svg/s-caller-2.0/actions/runs/46094704246), passed the complete Android 17 job. Its Android 8 test stopped because Compose's dialog screenshot capture requires API 28+. The final test uses Android's display screenshot API instead. All cancel/delete/edit assertions were retained. A later API 26 check exposed search-focus/keyboard and window-transition timing after cancellation. The app now releases editor focus before opening history dialogs or the keypad. Tests stabilize platform window animations, settle the keyboard and scroll the actual button into view before a fresh tap. All functional assertions remain. Results above refer to the final run.

The third attempt, [46095508856](https://github.com/saurabhsahu20-svg/s-caller-2.0/actions/runs/46095508856), passed all 32 Android 17 feature tests but failed its first Telecom Answer check. The trace shows the app request reaching Telecom and a successful RIL Answer response, followed immediately by an empty radio call list and an incoming-missed disconnect. There was no app disconnect/reject request. This is distinct from the Android 8 focus/window issue; disabling animations does not explain or fix it. The failed result is retained rather than counted as a pass. The same APK payload had passed all 12 Telecom checks in the preceding run. The final source run completed all 12 Telecom checks with the same injection and ACTIVE-state assertions. No app call-control change was made for the earlier transient failure, whose exact modem cause remains unidentified. The harness now records optional bounded passive loopback diagnostics for the emulator modem; its availability and outcome are recorded in the final runtime summary. The [failed radio-run summary](runtime/2.4.0-prior-radio-failure.json) is retained separately.

## Remaining device acceptance

Android 8+ is the supported minimum, and Android 17 is the target. These emulator checks do not establish every phone/firmware/carrier combination. Real Motorola Edge 60 Pro calls, SIM audio, Bluetooth, OEM recording availability and physical upgrade behavior remain device acceptance work. The final locked-incoming capture showed the caller and complete Answer/Decline controls. Earlier partial rendering in some other headless call captures has not been systematically established as resolved by this keypad/history patch; a clear final capture does not establish every device or call state.

Use [DEVICE_TEST_PLAN.md](DEVICE_TEST_PLAN.md) for physical calling checks. Prior icon and call-feature reports remain in [BUILD_2.3.1.md](BUILD_2.3.1.md) and [BUILD_2.3.0.md](BUILD_2.3.0.md).
