# Android compatibility and calling design

Research checked: 27 November 2026. This document describes the intended architecture and release gates. A successful build is **not** evidence that incoming calls have passed testing on a Motorola Edge 60 Pro.

## Selected build baseline

| Setting | Selected value | Reason |
| --- | --- | --- |
| Minimum Android version | Android 8.0 / API 26 | Uses notification channels throughout; newer APIs have runtime guards. |
| Compile SDK | 37.0 | Android's Android 17 setup documentation identifies API 37; the platform package is `platforms;android-37.0`. [1] |
| Target SDK | 37 | Opts into Android 17 behavior changes; requires device acceptance testing. [1] |
| Android Gradle plugin | 9.1.1 | Official compatibility table supports API 37 and below. [2] |
| Gradle | 9.3.1 | Required version for AGP 9.1.1. [2] |
| Build Java | JDK 17 | Documented AGP baseline. [2] |
| Kotlin / Compose compiler plugin | 2.2.10 / 2.2.10 | Matches AGP's built-in Kotlin baseline and uses matching compiler plugin versions. [2][3][4] |
| SDK Build Tools | 36.0.0 | AGP 9.1.1's documented default. Compile SDK and Build Tools have separate version numbers. [2] |

AGP 9 includes Kotlin compilation. Do not also apply `org.jetbrains.kotlin.android` to this application; the Compose compiler plugin remains necessary. [3][4] AndroidX dependency versions are pinned in `app/build.gradle.kts`.

Use the versioned compile SDK DSL, `compileSdk { version = release(37) { minorApiLevel = 0 } }`, so tooling resolves the installed `android-37.0` platform directory. AndroidX's own build adopted explicit minor-version support for this resolution. [12] Keep `targetSdk = 37`; the target remains the major Android API version.

The user's reported OS is Android 17. Confirm the actual build number in the device test record rather than inferring the OS from the phone model. The SDK package must resolve and the real build must finish before describing the output as an installable APK.

## How call visibility is implemented

The application replaces the phone **interface** while Android Telecom owns the actual carrier call. It requests the default dialer role, handles `ACTION_DIAL` with and without a `tel:` URI, and supplies incoming and ongoing interfaces through `InCallService`. The service must be exported for the system to bind, with `android.permission.BIND_INCALL_SERVICE` restricting access. `IN_CALL_SERVICE_UI` is true. `IN_CALL_SERVICE_RINGING` is false so Android remains responsible for ringing. [5]

New ringing calls publish a high-importance incoming notification. Its explicit activity PendingIntent can display the call screen when Android decides full-screen presentation is appropriate. An unlocked phone may show a heads-up call notification instead. Full-screen appearance on every unlocked call is not the acceptance criterion. [5]

Incoming CallStyle supplies Answer/Decline controls and is paired with the full-screen intent. Non-ringing calls use a standard CATEGORY_CALL notification with an End call action, return-to-call content intent and connected-call chronometer. Android 17 rejected the previous ongoing CallStyle because this system-bound InCallService is not a started foreground service or an eligible job and the ongoing notification has no full-screen intent. This was reproduced when answering a locked-screen call and corrected in version 2.0.2. [6][14]

Internal actions use explicit immutable PendingIntents and per-call identity. An action for a removed call must never operate on a later call. A notification-posting rejection is reported without crashing the call controller. The main app also provides Return to call; on Android 14 and later an ordinary ongoing notification can be dismissed individually while unlocked, unlike the CallStyle exception. Dismissing this notification does not end the call. [13]

Full-screen access is separately controllable on Android 14 and newer. The app checks `canUseFullScreenIntent()` and offers the appropriate system settings screen. It must not try to override a user's denial. [7] The notification permission and the call channel's importance are also checked; selecting a default dialer is not a substitute for verifying the effective notification settings. [8]

Android restricts background activity launches. A call notification targets the activity directly; routing a notification interaction through a broadcast receiver that then launches an activity is avoided. Where a call activity PendingIntent delegates background launch privileges on newer Android versions, it is restricted to that explicit private target. It is not a general-purpose activity-launch capability. [9]

## Privacy and lifecycle requirements

- The calling screen may appear over the lock screen, but it must not dismiss or bypass the keyguard. Navigating to the contacts or recent-call list must not expose those screens while locked.
- Contact access is optional. Without it, use the available phone number or a clear private/unknown caller label. No network caller-identification service is included.
- Contact lookups occur off the main thread; a call notification must not wait for name or photo lookup.
- Multiple calls remain separate entries. Removing one call must not clear another call's notification or close its controls.
- Speaker and other audio changes use Telecom endpoints where available; do not force AudioManager routing independently of Telecom.
- Process recreation must reconstruct state from Telecom callbacks, not persisted Call objects. A user force-stop is a distinct condition and must not be described as ordinary background operation.
- No overlay permission, accessibility-service workaround, or perpetual background service is required by this design.

These are implementation and review requirements. The device checklist verifies their runtime behavior.

## Calling boundaries

Outgoing calls from the default dialer use `TelecomManager.placeCall()`. Android selects the preloaded dialer for emergency calling; the app must not implement its own emergency-number routing table. [5] Dual-SIM selection depends on the enabled system PhoneAccounts and carrier state. Hold, call waiting, and other capabilities must follow the capabilities reported for the current call rather than merely showing enabled buttons.

This is a fresh application/package, not a binary patch of the supplied S Caller APK. Existing private app data and the old developer's signing identity are not migrated. A debug APK is a testing deliverable. Release distribution requires a retained private signing key; do not commit signing keys or secrets to a public repository.

Android 17 changes include memory constraints and changes affecting private framework reflection. This implementation should keep image decoding bounded and use public APIs; real OS testing remains necessary. [10][11]

## References

1. [Set up the Android 17 SDK](https://developer.android.com/about/versions/17/setup-sdk)
2. [Android Gradle plugin 9.1.1 compatibility](https://developer.android.com/build/releases/agp-9-1-0-release-notes)
3. [Migrate to built-in Kotlin](https://developer.android.com/build/migrate-to-built-in-kotlin)
4. [Compose compiler Gradle plugin setup](https://developer.android.com/develop/ui/compose/setup-compose-dependencies-and-compiler)
5. [InCallService API and replacing the default phone app](https://developer.android.com/reference/android/telecom/InCallService)
6. [CallStyle notifications](https://developer.android.com/develop/ui/compose/notifications/call-style)
7. [Android 14 full-screen intent changes](https://developer.android.com/about/versions/14/behavior-changes-14#secure-fsi)
8. [Notification runtime permission](https://developer.android.com/develop/ui/compose/notifications/notification-permission)
9. [Activity security and background launch opt-ins](https://developer.android.com/guide/components/activities/secure-bal)
10. [Android 17 changes affecting all apps](https://developer.android.com/about/versions/17/behavior-changes-all)
11. [Android 17 changes for targeting apps](https://developer.android.com/about/versions/17/behavior-changes-17)
12. [AndroidX source: support minor API levels in compile SDK configuration](https://android.googlesource.com/platform/frameworks/support/+/81266c100b82d4ac14da033776c3ef8890e242f3)
13. [Android 14 ongoing-notification dismissal behavior](https://developer.android.com/about/versions/14/behavior-changes-all#non-dismissable-notifications)
14. [AOSP notification eligibility enforcement](https://android.googlesource.com/platform/frameworks/base/+/main/services/core/java/com/android/server/notification/NotificationManagerService.java)
