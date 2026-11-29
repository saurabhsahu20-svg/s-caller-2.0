# S Caller Premium

A native Android phone app with AMOLED emerald, midnight blue, light and system appearances. Incoming calls use Android Telecom and the platform's call-notification path.

**Version:** 2.8.1 preview · **Android:** 8.0+ (API 26) · **Target SDK:** Android 17 / API 37 · **Package for testing:** `com.scaller.premium.preview`.

This is a new implementation, not a patched copy of the old S Caller APK. It installs alongside the old app. The old app's private data and signing key are not reused.

## Download an APK from this repository

1. Open **Actions → Build S Caller APK**.
2. Open the latest successful run (green check).
3. Under **Artifacts**, download **S-Caller-Premium-APK**. You must be signed into GitHub to download workflow artifacts.
4. Extract the ZIP and install `S-Caller-Premium-2.8.1-preview.apk` on your phone. If Android asks, allow installation from the browser or file manager that you used.
5. Open **S Caller Premium** and tap the **Settings gear** at the top. Expand **Finish call setup** (or **Call setup complete**), then choose S Caller Premium under **Default phone app**, allow **Call notifications** and **Calling permission**, and check **Incoming call alerts** for high-priority alerts/pop on screen. Enable **Full-screen incoming calls** when Android offers that setting. Return to **Settings** and confirm **Call setup complete**. **Contacts** and **Call history** are optional access for saved caller details and recent calls. **Call history changes** is optional write access requested when you choose deletion; permission alone never deletes a record.
6. Follow [the device test plan](docs/DEVICE_TEST_PLAN.md) before relying on this preview as your everyday phone app.

If a workflow is red, it did not produce a verified APK. Open the failed step instead of downloading an older build and assuming it contains the latest changes. Manual builds can be started using **Actions → Build S Caller APK → Run workflow**.

### Preview signing

The workflow creates a debug-signed APK for personal testing. It does not publish a store release or use the old app's signing key. A fresh GitHub runner may use a different debug certificate; a later preview can require uninstalling the previous **Premium preview** first. This does not require uninstalling the old S Caller app. A production release needs an owner-controlled signing key stored outside the repository and completed device acceptance testing.

The chat APK uses a retained preview signer shared with the chat-delivered **2.1.0, 2.2.0, 2.3.0, 2.3.1, 2.4.0, 2.5.0, 2.6.0, 2.7.0 and 2.8.0** versions. GitHub's independently signed CI artifacts and the older 2.0.x chat previews have different certificates. See [the build report](docs/BUILD_STATUS.md) for the current artifact's verified identity, certificate and update compatibility; do not uninstall an existing copy unless its signer actually differs.

### Runtime call checks

After compilation, the workflow installs that run's exact APK in a clean Android 17 emulator. The call test exercises real Android Telecom callbacks using virtual modem calls: the visible keypad places the exact entered synthetic number and ends that call, an assigned speed-dial key places its exact saved synthetic number through a long press, then locked-screen slide-to-answer/End Call, then incoming-call visibility and slide-to-decline after the app's background process is killed, followed by a two-call waiting/hold/swap scenario and capability-dependent conference checks. It saves screenshots, UI hierarchies, system diagnostics and a machine-readable result in the **Android-17-call-smoke-evidence** artifact. A separate Android 8 emulator runs the feature instrumentation to check the minimum supported version.

The workflow also runs Compose gesture, preference/navigation and external-intent checks before the call tests. The app and instrumentation APK are built together so their signatures match. Gesture checks use callbacks and external-app checks intercept launch intents; they do not place real outgoing calls or send messages. History-mutation tests provision the default Phone role on the disposable emulator, insert synthetic call-log rows and delete only their own returned IDs; real user history is never used. Contact tests similarly create synthetic local contacts and only delete their own confirmed fixture IDs; cancellation and unrelated-contact preservation are checked. See [the current build report](docs/BUILD_STATUS.md) for actual results. The [2.0.2 baseline report](docs/BUILD_2.0.2.md) remains available separately.

**2.8.1 fix:** Name and number search results now support the same right-to-call and left-to-message gestures as the Contacts list. The swipe setting applies to search too. Tapping a contact opens its details with all saved numbers, Edit and confirmed Delete; phone buttons and swipe gestures still call directly. See [search swipe behavior](docs/FEATURES_2.8.1.md) and the [previous 2.8 verified report](docs/BUILD_2.8.0.md).

**2.8 update:** Call setup now lives in an expandable card near the top of Settings, keeping Recents clear. Incoming and outgoing calls use the saved contact photo as a full-screen background with readable controls and a fallback when no photo is available. See [2.8 behavior](docs/FEATURES_2.8.md) and the [previous 2.7 verified report](docs/BUILD_2.7.0.md).

**2.7 update:** Removed the unavailable Call recording section. Added persistent 2–9 speed dial, explicit Paste number / Save to contacts / last outgoing number actions, and a keypad haptics switch. The dialpad keeps its stable layout and pinned Call controls. See [2.7 behavior](docs/FEATURES_2.7.md).

**2.6 update:** Recents now shows compact rows with one number per row. Tap the row for its complete call history and chat/edit/delete actions; its phone button remains a separate Call action. Incoming calls use a pinned right-to-answer / left-to-decline slider, including Hold & answer for waiting calls. Settings and Keypad share a persistent Calling SIM selector with System default, Ask every time and exact saved SIM choices. See [2.6 behavior](docs/FEATURES_2.6.md). The [previous 2.5 report](docs/BUILD_2.5.0.md) and [2.5 feature notes](docs/FEATURES_2.5.md) are retained.

The owner-selected framed artwork remains in the launcher and app header. The previous icon verification is preserved in [BUILD_2.3.1.md](docs/BUILD_2.3.1.md).

**Current verification:** see [the current build report](docs/BUILD_STATUS.md) for observed results and unverified cases. The previous successful 2.2 run and its exact results are preserved in [BUILD_2.2.0.md](docs/BUILD_2.2.0.md); older [2.1 results](docs/BUILD_2.1.0.md) also remain available.

These tests refuse physical devices and do not place real phone calls. Their result must be read from the workflow run; merely adding the test does not mean it passed. See [the emulator test plan](docs/EMULATOR_TEST_PLAN.md). Motorola device and carrier testing remains a separate acceptance gate.

## Swipe to call or message

In **Contacts**, **Recents**, **Favorites** or their **name/number search results**, slide a person's row to the **right** and release to call. Slide to the **left** and release to open your phone's SMS app with that number selected. The row reveals a green **Call** or blue **Message** action as you move it, then returns to its place. **Settings → Swipe to call or message** switches gestures off without disabling ordinary buttons or accessible actions.

A short or cancelled drag does not activate a swipe action, and normal vertical scrolling remains available. Contacts and saved-contact search results open contact details on tap; their phone buttons call directly. Recents row taps open history; the separate phone button calls. Message and social shortcuts are inside that history view. TalkBack actions remain available. Private entries without a number have no call/message action. Message composition does not send anything automatically and does not need SMS permission in S Caller.

## Implemented scope

- Default Phone role request and a real `InCallService` bound by Android Telecom.
- Incoming and ongoing call notifications, with answer/decline/hang-up actions tied to the specific call.
- Full-screen incoming-call activity when Android allows it; heads-up call notification when Android chooses that presentation.
- Incoming, outgoing and ongoing call screens; mute, available audio-output selection, hold/resume and DTMF keypad where supported by the call.
- Multiple calls tracked separately so that a stale notification cannot act on a different call; capability-aware slide to Hold & answer, Swap, Add call, Merge and conference participant controls.
- Device contacts, actual loaded number counts and all call-log records currently exposed by Android, with live name/number search, one Recents card per number, call-type filters, full group details, number editing and explicit selection/Copy/Share/Delete. Deletion requires the default Phone role, write permission and confirmation, and only removes the selected call-log IDs.
- Persistent Favorites, contact details with all saved numbers, editing through the phone's Contacts editor, confirmed single-contact deletion, and WhatsApp/Telegram chat shortcuts with explicit international-number validation.
- Swipe right to call and left to compose an SMS from Contacts and Recents, with visible buttons and accessibility alternatives.
- Outgoing calls through `TelecomManager.placeCall`; account selection when multiple calling accounts are available.
- A setup screen that reports actual default-phone, notification and full-screen status.
- AMOLED emerald appearance, the redesigned emerald-glass adaptive launcher icon, a stable left/right one-handed keypad with explicit number/Latin-T9 match selection, and SIM/network and carrier call-settings shortcuts.
- Optional flip-to-silence, off by default. Saved-name announcement is also opt-in and device-dependent: Android can block speech during SIM ringing, so audible announcement is not a verified feature of this preview.
- Device audio-effect capability information that distinguishes app-owned microphone sessions from carrier-controlled cellular call processing.

The app has no internet permission, ad SDK, analytics, cloud database, call recording or online reverse-number lookup. Tapping a WhatsApp/Telegram shortcut explicitly passes that number to the chosen service through an official chat link; it never sends a message automatically. Unknown callers show their actual available number; names and pictures come from local contacts or Telecom. Saved-name announcements only use a trusted local contact match. See [2.5 search, dialing and grouped-history behavior](docs/FEATURES_2.5.md), [2.4 keypad/history/recording behavior](docs/FEATURES_2.4.md), [2.3 feature behavior and carrier limits](docs/FEATURES_2.3.md) and [the retained 2.2 feature documentation](docs/FEATURES_2.2.md).

## Incoming-call design

Android binds `SCallInCallService` for the selected default phone app. Each call receives an app-local ID, its own callbacks and notification actions. A high-importance call notification includes a full-screen intent. Android decides whether to show the full-screen activity or a heads-up notification; the app does not repeatedly force activities from the background or dismiss the lock screen.

The platform remains responsible for ringtone audio (`IN_CALL_SERVICE_RINGING=false`). The UI service is exported only behind the system `BIND_INCALL_SERVICE` permission. Call controls and notification receivers are private. Revoked role/permissions and unavailable call capabilities are handled as explicit states.

**Compilation and automated checks do not prove physical-device calling reliability.** In particular, Motorola firmware, SIM/carrier behavior, Bluetooth and Android's notification settings need the tests in [DEVICE_TEST_PLAN.md](docs/DEVICE_TEST_PLAN.md). Emergency calling remains handled by the platform; never place a real emergency call just to test this app.

## Build locally

Requirements: JDK 17, Android SDK platform **37.0**, build tools **36.0.0**, and internet access for the initial Gradle dependency download.

```bash
sdkmanager "platforms;android-37.0" "build-tools;36.0.0"
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

Set the Android SDK location in `local.properties` (`sdk.dir=/absolute/path/to/android-sdk`) or use the usual Android SDK environment configuration. Do not commit `local.properties`.

On Windows use `gradlew.bat`.

To run the gesture and SMS instrumentation tests on a connected disposable emulator, use `./gradlew :app:connectedDebugAndroidTest`. CI installs the matching prebuilt app/test APKs and runs AndroidJUnitRunner directly; it records the full runner output and requires a complete successful result, including a success record for each test.

The project pins AGP 9.1.1, Gradle 9.3.1, the built-in Kotlin 2.2.10 toolchain and Compose compiler 2.2.10. See [Android compatibility notes](docs/ANDROID_COMPATIBILITY.md) for the official documentation and the SDK 37.0 package distinction.

## Development layout

- `app/src/main/java/com/scaller/premium/telecom/`: Telecom lifecycle, call identity, notifications and controls.
- `app/src/main/java/com/scaller/premium/ui/`: Compose design system and screens.
- `MainActivity.kt`: app navigation, setup and dial intents.
- `CallActivity.kt`: incoming and ongoing call presentation.
- `.github/workflows/android.yml`: build, tests, lint, signature verification and APK artifact.
- `docs/`: compatibility rationale, device tests and verified build status.

## License

The existing repository's Apache License 2.0 is preserved in [LICENSE](LICENSE).
