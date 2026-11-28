# S Caller Premium 2.6 — compact history, incoming slide and calling SIM

## Clearer Recents

Recents keeps one compact row per visible phone number. Each row shows the name/number, latest call marker and date/time, a short total, a separate phone button and More. Tap the row to open its complete history. The main list no longer repeats four social buttons, incoming/outgoing/missed totals and a large footer on every row.

Inside the history sheet, Call and Message are followed by WhatsApp/Telegram shortcuts, a compact call-type summary and the complete newest-first timeline. Each event keeps its own recorded timestamp and duration. Its trash button requests deletion of that exact record. More contains Edit number before call, saved-contact editing where a unique saved contact is identified, and Delete group. Confirmation and frozen call-log ID scopes remain mandatory. A new call that arrives after a deletion confirmation opens is not silently added to the deletion.

Call-type filters use one horizontally scrollable chip row. A filtered row opens the full number history. Deleting from the filtered main list removes only the filtered records represented there; deleting the group from its full history sheet covers the records shown in that sheet. Private/unavailable numbers remain separate and have no call/message action.

Contacts retain tap-to-call. In Recents, body taps open history; its explicit phone button calls. Right/left contact swipes keep Call/Message behavior. Search still has explicit direct-call results, and keypad matching never chooses a number on its own.

## Incoming call slider

The full incoming-call screen has a pinned control above the system navigation area. Caller details can scroll independently, so a long caller name does not push the slider out of reach.

- Start on the central phone icon, slide right past the threshold and release to answer.
- Slide left and release to decline the ringing caller.
- A waiting call labels the right side Hold & answer when Android supports that transition; the existing controller protects the active call.
- Tap, a short drag, vertical movement, a cancelled drag, returning to the centre or adding another pointer does not commit an action.
- Changing the exact call ID or operation availability cancels the old gesture. A short dispatch latch prevents duplicate submissions while Telecom updates.
- TalkBack/custom accessibility actions invoke the same guarded actions. Physical right/left directions remain consistent in RTL layouts.

Connected calls retain End call and the existing Hold, Swap, Add call, Merge and Audio controls when the device/carrier exposes them. The optional End current call fallback for an unavailable waiting-call answer still requires confirmation. Android may choose a heads-up notification when the phone is unlocked; its standard notification actions remain available. This slider is in the app's call screen.

## Persistent Calling SIM

Open Settings → Calling SIM, or tap the SIM label above the keypad. Both open the same saved preference:

| Choice | Behavior |
| --- | --- |
| System default | Pass the call to Android's normal calling-SIM selection; default for new and existing installations. |
| Ask every time | Show currently available SIM choices before each ordinary call, including on a single-SIM device. |
| A displayed SIM/carrier | Save that exact account identity and revalidate it before dispatch. |

The choice survives app/process restarts. Labels come from Android; SIM 1/SIM 2 is shown only when Android maps that exact phone account to an active subscription slot. Two accounts with the same carrier label retain their reported slot/detail in both preference and per-call choices. Missing SIM access has its own permission action; it is not presented as proof that no SIM exists.

Saved identity uses the connection-service component, opaque account ID and stable Android user serial, never the displayed list index. If the saved SIM is removed or unavailable, calling requests a new explicit choice instead of silently switching to another SIM. A missing stable identity allows a one-time choice but disables saving that account. Changing the preference cancels an older pending call; a permission result or configuration recreation cannot authorize an old number.

The platform's positive emergency-number classification bypasses app SIM preferences and uses Android routing. Unknown classification does not silently change a saved ordinary-call preference. No emergency call is made by tests. Android remains responsible for network, emergency routing and no-SIM handling.

## Verification and physical-device scope

Automated coverage includes compact row tap/call/swipe separation, full history and exact-ID deletion, incoming slider gestures and cancellation, persistent preference serialization, stale/missing accounts, actual settings-to-keypad preference restoration and selected-SIM UI callbacks. The Android 17 virtual-modem run physically swipes the installed incoming slider, then independently observes real Telecom state for answer, decline, waiting/hold, swap and conference. The outgoing gate enters an exact synthetic number on the actual keypad.

Observed results and artifact identity belong in [BUILD_STATUS.md](BUILD_STATUS.md). Implementation or test presence alone does not establish a pass. Real Motorola firmware, actual SIM/carrier routing, cellular audio, Bluetooth and physical dual-SIM behavior need device acceptance.

## Android references

- [TelecomManager](https://developer.android.com/reference/android/telecom/TelecomManager): current phone accounts and `EXTRA_PHONE_ACCOUNT_HANDLE`.
- [UserManager](https://developer.android.com/reference/android/os/UserManager#getSerialNumberForUser(android.os.UserHandle)): stable user serials.
- [TelephonyManager](https://developer.android.com/reference/android/telephony/TelephonyManager): phone-account/subscription mapping and platform emergency-number classification.
- [Compose semantics](https://developer.android.com/develop/ui/compose/accessibility/semantics): accessible custom gesture actions.
