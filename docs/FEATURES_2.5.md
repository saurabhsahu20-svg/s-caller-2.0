# S Caller Premium 2.5 — search, calling and grouped history

## Search and call

Open **Search names or phone numbers** from Recents, Contacts or Favorites, or **Name search** beside the keypad's SIM selector. Results update while typing a name or phone number. Name matching ignores case and supports multiple words; numeric matching ignores display formatting and recognizes decimal digits from other scripts. The phone's keyboard stays below the results.

Tap a saved result or its phone button to call that exact number. The result's More menu offers **Edit number before call**, **Edit saved contact**, and **Call history** when matching history exists. Typing, clearing a search or pressing the keyboard's Search action does not place a call.

The numeric keypad retains number and Latin T9 matching. Its reserved preview shows the first match and a separate phone button on taller screens. Tapping the name fills the keypad; tapping the phone button calls that result. The match-count button opens all matches. Compact windows use the same fixed-height summary and explicit picker. Changing matches never moves the digit keys or automatically selects a recipient.

## Outgoing request handling

The green **Call** button submits the displayed address through Android Telecom after current Phone-role and calling-permission checks. With multiple accounts, the SIM chooser retains the number that opened it and rechecks the selected account before submission.

Changing a number, opening another screen, changing a search or receiving a newer dial intent invalidates an older unsubmitted request. A late permission result cannot authorize a different request. Editable digits survive Activity recreation; executable requests do not. Unsupported characters in pasted or imported addresses are rejected rather than stripped into another number. Valid formatting, decimal digits, service-code syntax and post-dial pauses/waits are preserved for Telecom to interpret.

A separate three-second guard suppresses repeat submissions for the same normalized number and overlapping SIM account while Android has not reported a new call. A failure releases only its own request; an already-existing call does not release the guard. A different number remains available. This guard complements the existing capability-aware Hold/Add call flow.

## One Recents card per number

The **All** view combines a number's incoming, outgoing, missed and other recorded calls in one card, ordered by its newest event. Each card displays a total and call-type counts. **History** opens the complete timeline for that number. Call-type filters still show only the matching events; the caption distinguishes groups from individual calls.

Grouping uses the complete phone number. Where Android can validate a number against the call's recorded country or the SIM country, local and international formats share a canonical key. Names and number suffixes never establish identity. Private, withheld and invalid numbers stay as individual records. Separate numbers belonging to the same named contact remain separate groups.

The canonical form is used only for grouping and comparison. The original stored address remains visible and is used for an explicit Call/Edit action. Android supplies the country on each call-log row and its phone-number formatter may return no canonical form for an invalid or unrecognized number; those entries retain their exact validated raw key. See [CallLog.Calls.COUNTRY_ISO](https://developer.android.com/reference/android/provider/CallLog.Calls#COUNTRY_ISO) and [PhoneNumberUtils.formatNumberToE164](https://developer.android.com/reference/android/telephony/PhoneNumberUtils#formatNumberToE164(java.lang.String,%20java.lang.String)).

## Edit and delete

| Action | Result |
| --- | --- |
| Group More → Edit number before call | Opens the original number in the keypad without placing a call or modifying history. |
| Group More → Delete group | Opens confirmation for that card's displayed record IDs. A call-type filter limits this scope. |
| History → delete icon beside one event | Opens confirmation for only that event. |
| History → Delete group | Opens confirmation for all currently loaded events in that number's timeline. |
| Select → group checkboxes → Delete | Opens confirmation for the selected displayed record IDs. |
| Edit saved contact | Opens the system Contacts editor when a single saved contact is identified. |

Deletion still requires the default Phone role, call-log access, write permission and explicit confirmation. The confirmed ID list is frozen: a new call arriving while the dialog is open is not added to it. Cancel does not change history. Saved contacts remain separate from call-log deletion. Editing a number does not rewrite the historical caller, timestamp or duration.

## Verification scope

Focused regression checks cover live search, exact callback recipients, stationary keys, pasted-input validation, grouping, normalization, individual/group deletion and late-arriving records. The Android 17 virtual-modem gate now types a synthetic number through the real keypad, taps Call, verifies a fresh cellular Telecom call and the complete number on the call screen, then ends that exact call. The existing locked-screen incoming, background-process and two-call gates remain required.

Actual outcomes, source identity and APK signing details belong in [BUILD_STATUS.md](BUILD_STATUS.md). These checks do not establish physical Motorola, carrier or Bluetooth behavior. No physical phone call or message is sent by the automated fixtures.
