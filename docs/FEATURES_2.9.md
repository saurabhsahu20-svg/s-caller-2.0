# S Caller 2.9 — incoming visibility, touch protection, SIM settings and original tones

This document describes the implemented 2.9.0 source behavior. Build, emulator and delivered-APK results belong in [BUILD_STATUS.md](BUILD_STATUS.md); source presence alone is not a passing runtime result. The [verified 2.8.1 report](BUILD_2.8.1.md) is preserved separately.

## Incoming calls while the phone is locked

Open **Settings → Finish call setup / Call setup complete**. The existing actions remain **Default phone app**, **Call notifications**, **Incoming call alerts**, **Full-screen incoming calls**, and **Calling permission**. The high-priority call notification with its full-screen intent remains the normal way into the call screen.

For each newly ringing call, the Telecom-bound service may schedule one supplemental presentation attempt after 750 ms. It does so only when S Caller is the default Phone app, notifications are enabled, the incoming channel has high importance, Android allows full-screen intents, the interruption filter permits all interruptions, the phone is locked or its screen is off, and the call screen is not already visible. All conditions and the same call's ringing state are checked again when the delayed task executes. Answering or ending that call cancels its pending attempt; service teardown clears outstanding tasks.

The incoming Activity prepares its screen-on attribute before resume and updates it as the primary call's ringing state changes. Its window can appear above the keyguard without dismissing it. This is a single fallback, with no launch loop. Android's notification path alone handles Do Not Disturb/contact exceptions; the supplemental attempt does not run under a restricted interruption filter. Firmware and notification settings can still suppress full-screen presentation, so the call notification remains available.

## Protection against accidental touches during calls

With actual audio routed to the **Phone earpiece**, active, dialing and connecting calls enable proximity protection. A nearby face causes an opaque in-app shield to block controls while the platform proximity wake lock can switch the screen off. Moving the phone away restores controls. The app rejects a touch sequence interrupted by proximity, including its later finger-up event, so moving away cannot complete an old press. Dialog controls and DTMF callbacks also recheck protection before acting; protection closes open call-control dialogs and stops DTMF.

Automatic near-ear protection is not enabled for Speaker, Bluetooth, wired headsets, a call awaiting SIM selection, or a held-only call. It stops when no eligible earpiece call remains and is released when the service closes. It depends on the phone exposing a working proximity sensor and supported screen-off behavior.

The **Lock call controls** icon is available during eligible outgoing, active and held calls. Tap it to shield controls while the call continues. **Hold to unlock** requires a one-second hold; an ordinary tap does not unlock. The shield hides underlying controls from accessibility traversal. Manual locking is unavailable while an incoming/waiting call needs an answer and clears when locking becomes ineligible. The lock belongs to the current call, rather than becoming a preference for later calls. It protects this app's call window without changing the phone's keyguard or drawing over other apps.

## Swipe the typed number on Keypad

Swipe the displayed number card physically right and release to call the draft, or left and release to open its SMS composer when it is an eligible recipient. It never substitutes a suggested contact for the typed number. Calls use the existing permission and calling-SIM checks; composing a message does not send one.

Tap the card or **Edit** to edit the full draft; **Clear** has its own action. **Settings → Swipe to call or message** controls these gestures together with existing list/search gestures. Buttons remain available when swiping is off. Short, cancelled and vertical drags do not call. Changing, clearing or externally replacing the draft discards an unfinished swipe.

Ordinary numeric destinations, including short numeric addresses accepted by normal call validation, can use the rightward gesture. Message readiness is checked independently. Service codes and sequences containing `*`, `#`, `,` or `;` use the explicit Call button. The display shows an appropriate hint for empty, invalid, call-only or non-swipeable drafts.

## Calls, SMS and mobile data SIM settings

Under **Settings → SIM PREFERENCES**, the calling-SIM selector retains **System default**, **Ask every time** and an exact saved calling account. The new **SMS & mobile data** card shows **SMS SIM** and **Mobile data SIM** separately using Android's reported default subscription ID for each purpose. Available carrier/display names and slots identify those defaults; list order never silently substitutes a different SIM.

Tap either row's **Choose in phone settings** action to open the phone's public network/SIM settings. S Caller does not change system SMS/data defaults directly. Available destinations depend on the phone; the action falls back through other public Android settings screens if necessary. Returning refreshes the displayed defaults. A Messages app may additionally offer a per-message SIM choice.

When phone-state access is missing, **Show SMS and data SIM names** requests it. Both settings actions remain usable without this access. A failed or denied query does not claim that the phone has no SIM. An unmatched selected default asks the user to review phone settings. The data row describes the configured default, rather than monitoring transient automatic data switching.

## Five original ringtones and five short message tones

Open **Settings → SOUNDS → Ringtones & message tones**. Choose **Ringtones · 5** or **Message tones · 5**, preview a sound, then explicitly select it. Compositions are generated locally without downloads, recordings or third-party music.

| Ringtone | Length | Message tone | Length |
| --- | ---: | --- | ---: |
| Emerald Orbit | 8.4 s | Mint Drop | 1.05 s |
| Aurora Keys | 9.2 s | Glass Note | 1.30 s |
| Neon Cascade | 8.0 s | Orbit Ping | 1.50 s |
| Lunar Bell | 9.6 s | Soft Spark | 1.35 s |
| Velvet Pulse | 8.8 s | Twin Pearl | 1.55 s |

**Preview** needs no system-settings write access and uses media volume. Only one preview is active. Choosing another, stopping it, dismissing the sheet, pausing/leaving the Activity, starting a call, losing audio focus or completing playback releases it. Returning does not restart audio. Preview and Set are disabled during calls, and a bounded timeout prevents a stuck preview from continuing indefinitely.

To set a sound, choose **Allow sound changes**, enable Android's **Modify system settings** access for S Caller, return, then tap **Set ringtone** or **Set notification**. Granting access alone never applies a sound. The app validates the generated source before the change and reads the actual Android default afterward; failed or denied changes produce a visible result. **Phone sound settings** opens system sound controls.

**Set ringtone** changes the phone's default ringtone. **Set notification** changes its default notification sound, which can affect apps that use that default. It does not edit another application's notification channels or guarantee that every SMS app changes its sound. On the message tab, **Messaging app sound settings** opens the actual default SMS app's notification settings, with an app-details fallback. Missing default apps or unavailable destinations produce an explanation instead of a false success.

Android Telecom still owns SIM-call ringing. The selected ringtone follows ringtone volume, silent mode, Do Not Disturb and applicable system/contact/SIM overrides. Preview volume does not change these settings.

The ten stable, versioned tone URIs use a fixed public, read-only audio provider. It accepts only known catalog paths and metadata; callers cannot select arbitrary file paths, change compositions or write through it. Generated files use device-protected storage and the provider is direct-boot aware so the source can be available before first unlock. It contains original public audio only.

## Preserved features and acceptance checks

The 2.8.1 contact-search swipes, contact details/Edit/Delete, full-screen caller photos, grouped history, speed dial, fixed keypad, calling-SIM selection and multi-call controls remain. Call recording remains removed.

The source includes JVM checks for protection policy, gesture readiness, tone composition and SIM summaries, plus instrumentation for shielding, typed-number gestures, settings, tone decoding/provider access and explicit sound selection. Sound-setting instrumentation is restricted to a disposable emulator and restores previous defaults. See [the build report](BUILD_STATUS.md) for checks that actually ran. Motorola Edge 60 Pro proximity, locked-screen behavior, speaker/Bluetooth routing, physical dual SIMs and the installed Messages app remain device acceptance checks.

Implementation: [incoming/proximity service](../app/src/main/java/com/scaller/premium/telecom/SCallInCallService.kt), [call Activity](../app/src/main/java/com/scaller/premium/CallActivity.kt), [touch shield](../app/src/main/java/com/scaller/premium/ui/CallTouchShield.kt), [typed-number card](../app/src/main/java/com/scaller/premium/ui/DialerNumberCard.kt), [SIM defaults](../app/src/main/java/com/scaller/premium/data/NetworkSimDefaults.kt), [tone catalog](../app/src/main/java/com/scaller/premium/audio/ToneCatalog.kt), [tone provider](../app/src/main/java/com/scaller/premium/audio/ToneProvider.kt), [sound selection/preview](../app/src/main/java/com/scaller/premium/audio/ToneActions.kt) and [tone settings](../app/src/main/java/com/scaller/premium/ui/ToneSettings.kt).
