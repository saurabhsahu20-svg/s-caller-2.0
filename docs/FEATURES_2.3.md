# S Caller Premium 2.3: multiple calls, history and icon

This update implements the owner's request for waiting calls, Hold/Swap/Merge, fuller history and the reference-inspired green phone icon. No private contact names, numbers or photos from the supplied screenshots are bundled with the application.

## Waiting calls and holding

When a second incoming call arrives during an active call, the call screen represents both real calls. For exactly two live top-level calls—one ACTIVE and one RINGING—on the same fully identified phone account, **Hold & answer** accepts Android's current HOLD capability or SUPPORT_HOLD capability, provided Android does not warn that answering would drop the first call. This accounts for [AOSP's hold tracker removing standalone HOLD when a second top-level call arrives](https://android.googlesource.com/platform/packages/services/Telephony/+/refs/heads/main/src/com/android/services/telephony/HoldTracker.java): the controller answers the exact waiting caller once and lets Android coordinate native hold-and-answer. The SUPPORT_HOLD allowance never applies with a third live top-level call, including an already-held call. Different or unknown accounts still require current HOLD; the controller requests Hold on the exact active call and waits for its observed HOLDING state before answering. Completion requires the selected caller to become ACTIVE and the protected call to be HOLDING or to have ended. Callbacks that already report the native combined result do not trigger another Answer. The app never substitutes an automatic disconnect.

If the carrier cannot hold the first call, the incoming screen explains the limitation. Decline remains available. An explicit **End current call** action asks for confirmation and disconnects only that selected call; answering the waiting caller remains a separate action.

Call-operation buttons are temporarily disabled while an operation waits for platform confirmation. Operations have an eight-second bound and stop when their exact call identities, memberships or session become invalid. If preparation is canceled after the first call has already become held, the actual held state remains visible; **Resume** or **Swap** is offered only when current call states and capabilities allow it. The app does not automatically resume into an unrelated or newly arriving call.

## Swap and additional calls

**Swap calls** targets one exact active/held pair and asks Telecom to resume the held call once. Android coordinates the switch; the application waits for the real states to exchange. For exactly two calls on the same fully identified phone account, each side must advertise HOLD or SUPPORT_HOLD: AOSP's hold tracker can omit standalone HOLD on both calls while two top-level calls exist. A third live top-level call prevents the swap. Cross-account swapping requires current HOLD on both calls.

**Add call** opens the main keypad without placing a call or holding anything merely from opening that screen. Selecting a number and pressing Call keeps the existing default-phone, permission and SIM-choice flow. For ordinary additional calls, the controller rechecks current capacity and waits for confirmed Hold before placement. Android-reported emergency numbers and unavailable emergency classification remain on native Telecom routing, with pending ordinary operations canceled first. There is no hardcoded emergency-number list.

## Merge and conference participants

**Merge calls** is enabled only for a pair currently advertised as conferenceable by Android. The controller invokes `Call.conference` in the direction the platform actually advertised. Existing conference-level Merge/Swap actions use their separate reported capabilities. The UI shows a conference only when the platform reports a conference or actual conference children; requesting Merge never fabricates a successful conference state.

**Manage participants** lists actual reported children. **Separate** and individual **End** actions require both the parent's management capability and the child's corresponding capability, plus current parent membership. A carrier that does not expose individual children is described as such. **End conference** acts on the conference parent.

Call waiting must be enabled and supported by the SIM/carrier. Cross-SIM calls, conferences, maximum participants, holding, splitting and audio behavior can differ by carrier and device. **Settings → Call waiting & carrier settings** opens the phone's public calling settings, with phone-account/network settings fallbacks. It does not send service codes or change a subscription silently.

## Complete available call history

Recents queries the history currently exposed by Android after permission is granted; the former 200-row application cap is removed. Queries run on IO and check cancellation while reading. Lazy lists render the results. Android/provider retention and deletion still determine which historical records exist.

- All, Incoming, Outgoing and Missed show counts from the available records. Other provider call types remain in All.
- Details show the selected call's saved details or number, recorded timestamp and duration, and matching available records.
- **Approximate end time** is derived from the recorded timestamp plus duration. Android's call log does not provide an exact answered/ended timestamp pair; zero/invalid durations do not produce an invented end.
- Number grouping normalizes display formatting and decimal digits but preserves every digit and the leading `+`. Country-code variants stay separate. Private/withheld or invalid numbers are never merged into one person's history.
- Select mode disables calling and swiping. Copy or Share exports distinct available numbers only after the user chooses that action. Sharing opens Android's chooser; nothing is sent automatically. No call-log deletion or write permission was added.

## Keypad and visual update

The keypad matches typed digits against saved numbers and Latin ABC/T9 name letters. A result fills the number without placing a call. Clear, backspace, Message, WhatsApp and Telegram shortcuts are available with input checks. The selected calling account is visible and changeable; the system can still choose the appropriate account for special/emergency routing. One-handed mode is retained.

The launcher and main header use the new emerald-glass phone-and-signal icon. API-26 adaptive icon resources support different launcher masks; API-33 resources add a dedicated monochrome layer for supported themed launchers. See [ICON_DESIGN.md](ICON_DESIGN.md) for the asset and generation prompt.

## Android compatibility and verification limits

The application minimum remains Android 8.0 / API 26, with target API 37. Newer APIs are guarded, including API-30 conference active-child inspection and API-33 monochrome icons. The workflow builds one APK and schedules feature instrumentation on Android 8 and Android 17; the full virtual-modem call suite runs on Android 17. A workflow definition is not evidence that its checks passed. Actual results belong in [BUILD_STATUS.md](BUILD_STATUS.md).

Support for Android 8+ does not establish testing on every manufacturer's firmware or every carrier. Real SIM calling, conference audio, dual-SIM behavior, Bluetooth, sensors and saved-name speech require device acceptance. The existing caller-name speech limitation from [FEATURES_2.2.md](FEATURES_2.2.md) remains: Android can deny separate speech audio focus during SIM ringing.

## Primary platform references

- [Call operations and conference relationships](https://developer.android.com/reference/android/telecom/Call)
- [Call capabilities and properties](https://developer.android.com/reference/android/telecom/Call.Details)
- [InCallService and add-call availability](https://developer.android.com/reference/android/telecom/InCallService)
- [Telecom call placement and calling-settings actions](https://developer.android.com/reference/android/telecom/TelecomManager)
- [Platform emergency-number classification](https://developer.android.com/reference/android/telephony/TelephonyManager#isEmergencyNumber(java.lang.String))
- [Android call-log fields](https://developer.android.com/reference/android/provider/CallLog.Calls)
- [Adaptive icon design](https://developer.android.com/develop/ui/compose/system/icon_design_adaptive)

Physical acceptance procedures are in [DEVICE_TEST_PLAN.md](DEVICE_TEST_PLAN.md).
