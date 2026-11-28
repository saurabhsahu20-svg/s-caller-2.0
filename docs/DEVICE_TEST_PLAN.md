# S Caller Premium: device acceptance checklist

**Initial status: device tests not run.** Do not mark these as passed based only on source review, unit tests, emulator screenshots, or a successful APK build.

Primary device requested: Motorola Edge 60 Pro, user-reported Android 17. Use a second ordinary phone and agreed test contacts. Do not place real emergency calls to test this application.

## 2.6 compact interface, incoming slide and calling SIM

- Open Recents with repeated incoming/outgoing/missed calls. Check one compact row per number, then tap its body for the complete timeline. The separate phone button calls; More and per-event trash open the appropriate edit/delete confirmation. Cancel and verify that nothing is deleted.
- On a small display and the phone's largest practical font setting, check names, phone targets, filter scrolling and history-sheet scrolling. Full timestamps remain readable inside history.
- Receive a call with the screen locked. Drag the central phone icon right and release to answer; on a separate call slide left to decline. A short swipe or vertical scroll must not act. Caller details must not push the pinned slider below the visible area. Repeat with a waiting caller: right should Hold & answer when supported; left should only decline that waiting caller.
- In Settings → Calling SIM, select each available SIM, restart the app and verify the saved label on Keypad. Place ordinary test calls and check the carrier/device's actual selected SIM. Test two SIMs with the same carrier name.
- Switch to Ask every time and verify an explicit choice on every ordinary call. Switch to System default and verify the phone's configured default. Disable/remove a saved SIM: the app must request another choice instead of silently using a different SIM.
- Deny/revoke SIM access and verify the separate permission explanation, then grant access and return. No permission response should place a call without the current intended request. Do not call emergency services as a test.


## Record the exact test environment

| Field | Value to record |
| --- | --- |
| App version, commit, and APK SHA-256 | |
| Device model and Android build number | |
| Android version / API level | |
| SIM providers and which slots are active | |
| Current default phone app | |
| Notification permission | |
| Incoming call channel enabled and importance | |
| Full-screen intent access | |
| Lock-screen privacy setting | |
| Battery mode, DND mode, Bluetooth device | |
| Test date and tester | |

Before a test session, keep a path back to the original Phone app in Android's Default Apps settings. End test calls and restore the intended settings after the session. A new build with a different signing key may require uninstalling the previous test package; this affects that package's local settings.

## First-use and permission checks

| ID | Action | Expected result |
| --- | --- | --- |
| S1 | Install, open, decline the default phone role. | App stays usable for setup; it does not claim to control calls. No crash or repeated prompt loop. |
| S2 | Grant the default phone role. | System confirms S Caller Premium; setup refreshes after returning. |
| S3 | Deny Contacts. | Keypad and incoming calls still work. Contacts screen explains access; unknown caller shows number. |
| S4 | Deny call-log access. | Recents shows a permission explanation, not a crash, empty fabricated history, or stale private data. |
| S5 | Deny outgoing-call permission, then press Call. | No unauthorized call. Clear recovery path. |
| S6 | Disable notifications, reduce incoming channel importance, or deny full-screen access individually. | Setup reports the actual blocking setting. App respects the setting and offers a system-settings link. |
| S7 | Switch the default phone app away, then return. | Setup reflects lost role; app no longer claims to handle incoming calls. |

## Incoming-call visibility: critical gate

Run I1-I6 with a saved contact and an unsaved number. Record observed time from ring to visible UI. Repeat the normal locked/background paths at least five times to catch intermittent failures.

| ID | Initial condition / action | Expected result |
| --- | --- | --- |
| I1 | App open; ordinary incoming call. | Correct caller and actionable incoming UI; Answer/Decline each work on their own separate test calls. |
| I2 | Another app is visible; incoming call. | A heads-up call notification or permitted call UI appears. It is not necessary to force full-screen over an unlocked app. |
| I3 | Home screen; incoming call. | Call is visible and controls operate. |
| I4 | Screen off and device locked. | With effective call notification/full-screen access enabled, incoming UI appears over the lock screen, without unlocking the phone. |
| I5 | Lock screen on; answer, then end the call. | Call controls work. Device remains locked afterward; contacts/history cannot be entered without the normal unlock. |
| I6 | Swipe app from Recents before incoming call. | Telecom can bind the service; call is visible. No requirement to keep the launcher activity open. |
| I7 | Kill an idle background process using a developer test device, then call. | System rebind reconstructs real calls; no permanently empty in-call screen. Distinguish this from force-stop. |
| I8 | Explicitly force-stop, then reopen app before call. | Setup refreshes, service works after reopening. Record OS behavior before reopening separately; do not promise force-stop survival. |
| I9 | Caller hangs up before Answer is pressed. | UI dismisses or shows ended; stale Answer action cannot answer a later call. |
| I10 | Incoming call ends, then another arrives immediately. | The second call is visible and has its own actions. No reuse of old caller/action state. |
| I11 | Let a call go unanswered, then open Recents. | Accurate system call history; any missed-call notification shown matches the actual event. |
| I12 | Ring with DND/silent mode set deliberately. | Behavior follows system policy, with no app attempt to override the user's mode. |

## Active calls and multiple calls

| ID | Action | Expected result |
| --- | --- | --- |
| C1 | Place a call from keypad, contact, and recent entry. | Correct number reaches Android Telecom; active UI displays current state. |
| C2 | Open a `tel:` link in another app. | Keypad is prefilled; it does not place a call without user action. |
| C3 | Toggle mute. | Remote tester confirms microphone state; UI reflects real mute state. |
| C4 | Open Audio, choose speaker, then an offered non-speaker output. | Sound changes to the selected output and the indicator follows Android's callback. Only available outputs are offered. |
| C5 | Connect/disconnect wired or Bluetooth audio during a call. | Call continues, actual route is reflected, unavailable routes do not cause a crash. |
| C6 | Use keypad during an IVR test call. | Digits reach the IVR; release/cancel does not leave a tone playing. |
| C7 | Hold/resume when carrier supports it. | State follows Telecom confirmation. Unsupported hold is not offered as working. |
| C8 | Accept or reject a waiting second call. | Action affects the correct call; the other call remains represented and controllable. |
| C9 | End one of two calls. | Remaining call stays visible; service notification is not removed prematurely. |
| C10 | Use each enabled SIM/account for outgoing and incoming calls. | Correct account selection/label; no fixed SIM assumption. |
| C11 | Reopen call screen from its ongoing notification, rotate, and press Back. | No duplicate call screen, state reset, or accidental hang-up. |
| C12 | Remove SIM, use airplane mode, or attempt a carrier-rejected ordinary number. | System failure is presented honestly; app remains responsive and clears ended state. |
| C13 | During an active call, receive another call and press Hold & answer. | The exact first call becomes held before the second is answered; neither caller is automatically disconnected. |
| C14 | Decline the second caller, including while a hold request is pending. | Only the waiting caller is declined. A genuinely held first call remains visible with Resume; no late callback answers another call. |
| C15 | Press Swap calls twice with an active and a held call. | The exact pair exchanges active/held states; confirm actual audio with both agreed testers. |
| C16 | Open Add call, choose a SIM/contact or type a number, and press Call. Repeat by backing out before Call. | Opening the keypad does not hold or dial. Ordinary additional placement follows confirmed Hold; backing out causes no call action. |
| C17 | Merge a carrier-supported pair, then inspect Manage participants. | Android reports an actual conference and both testers hear the conference audio. Participant rows reflect the carrier's real children. |
| C18 | Use Separate or individual End where offered. | Only the exact selected participant is affected, with current membership/capability checks. Unsupported operations are absent. |
| C19 | Use a carrier/account combination without Hold or Merge support. | The unsupported action is disabled or explained. The app never substitutes disconnect for Hold or claims a conference merely because Merge was tapped. |
| C20 | Have a caller hang up during Hold, Swap, Merge or participant changes. | Pending work times out/cancels cleanly. No stale action affects a later call, and remaining real calls stay controllable. |
| C21 | Open Call waiting & carrier settings. | A supported system calling/account/network settings page opens. The app does not activate a service or send a code. |

## Swipe to call and message

| ID | Action | Expected result |
| --- | --- | --- |
| W1 | Right-swipe a saved contact or recent call and release past the action threshold. | Green Call is revealed; the exact row's number follows the existing Phone permission and SIM-selection flow once. |
| W2 | Left-swipe the same row and release past the threshold. | Blue Message is revealed; the phone's SMS app opens with that single number selected. No message is sent automatically. |
| W3 | Make a short horizontal drag, cancel a drag, or pull back before releasing. | Row returns to its starting place without calling or opening SMS. |
| W4 | Scroll Contacts and Recents vertically through the rows. | List scrolls normally without activating either swipe action. |
| W5 | Return from SMS or finish a call, then swipe the same row again. | Row remains present and reusable, with no repeated action from the earlier swipe. |
| W6 | Use the visible Call/Message buttons and TalkBack actions. | Each action targets the correct row; swiping is optional. |
| W7 | View a private/withheld recent caller with no number. | No call/message action is available for that row. |
| W8 | Test a country prefix, a formatted saved number, and a device without an enabled SMS app. | Valid recipient is preserved; unavailable messaging produces a useful message without a crash. |
| W9 | Turn Swipe on name to call off, swipe both directions, then use ordinary buttons and TalkBack actions. | Neither swipe activates an action. Buttons, row taps and accessibility actions continue to work. |

## Screenshot feature additions in 2.2

| ID | Action | Expected result |
| --- | --- | --- |
| F1 | Star a contact with two numbers, reopen the app, then unstar it. | Both numbers appear in local Favorites and persist across reopening; removing the star removes them. Other contacts are unaffected. |
| F2 | Use the photo icon, change a writable contact's photo in Contacts, save and return. | The updated provider photo appears. Cancel and read-only-account cases remain usable. |
| F3 | Search part of a saved name and a formatted number. | Authorized contacts and recent calls appear in their result groups; no source with denied permission leaks stale data. Counts describe actual rows. |
| F4 | Use WhatsApp and Telegram with a willing test contact and full +country-code number. | The intended recipient opens where their account/privacy permits. Nothing is sent automatically. Test uninstalled clients and unavailable browser too. |
| F5 | Use a local number without +country code, then malformed/query-like input. | The app requests international form and does not guess a country. Invalid input launches no recipient. |
| F6 | Choose Left, Right and Off for one-handed keypad; reopen and rotate. | The setting persists, main and in-call keys remain reachable, Left/Right keep their physical meaning in RTL, and each tap enters one digit. |
| F7 | Choose each appearance and open the incoming/ongoing call screen. | Theme is consistent, labels and controls stay readable; older saved appearance is preserved on update. |
| F8 | Open SIM & network preferences and Permissions. | Actual system screens open; returning refreshes the real state. SIM defaults or permission grants never change merely from opening the screen. |
| F9 | Enable flip-to-silence and hold an incoming phone face down briefly. | Ringtone becomes silent while the same call remains incoming; Answer and Decline still work. Short movements do not accidentally silence. Test a phone already face down at ring onset separately. |
| F10 | Disable flip-to-silence, repeat, then answer/end while moving the phone. | Disabled behavior does not silence. No sensor action occurs after the ringing call ends or targets a later call. |
| F11 | Enable saved-name announcement; call from a saved then an unsaved contact. | When Android grants speech audio focus and a suitable offline voice is installed, only the saved name is announced once. Record whether SIM ringing blocks speech on this phone; policy tests alone do not verify audible announcement. Unsaved/private/network-only caller labels are never announced. |
| F12 | During pending/speaking announcement, answer, decline, caller-hang-up or flip-silence. | Announcement stops and never resumes for the ended/silenced call. A later caller has separate state. |
| F13 | Test announcements in silent, vibrate and DND modes, during call waiting, with no suitable offline voice or denied speech audio focus, and after Contacts permission revocation. | Suppressed/unsupported conditions do not produce caller speech or a crash; ordinary incoming controls remain usable. |
| F14 | Read the audio capability card on this exact device. | Availability reflects reported support, explains the cellular/VoIP distinction, and no microphone permission or recording starts. |

## History, keypad and icon additions in 2.3

| ID | Action | Expected result |
| --- | --- | --- |
| H1 | Use All, Incoming, Outgoing and Missed with a known history containing more than 200 entries. | Actual available counts and entries are shown; other call types remain in All. |
| H2 | Open Details for a completed call, a missed call and a zero-duration call. | Recorded fields match Android history; a derived end is explicitly approximate, and no end is invented from a missing/zero duration. |
| H3 | Inspect formatted copies, different country-code variants and separate withheld calls. | Formatting-equivalent numbers group; different country-code variants and unknown callers are not incorrectly combined. |
| H4 | Enter Select mode and swipe/tap rows and Details. | Selection works without placing calls or opening a composer; leaving selection restores ordinary actions. |
| H5 | Copy selected numbers, then open and cancel Share. | Only selected distinct visible numbers are exported. Canceling the chooser sends nothing. |
| H6 | Type a number fragment and Latin T9 letters, then tap a match. | Correct saved matches appear and fill the keypad; selecting a match does not call. |
| H7 | Use Clear, backspace, long-press 0, SMS and social shortcuts on valid/invalid input. | Input and recipient validation are consistent, no unintended message is sent, and incomplete social recipients remain unavailable. |
| H8 | Update over the chat-delivered 2.2 preview; inspect ordinary and themed launcher icons. | Package/signature allow the update; the green handset is legible under the phone's mask, and a supported themed launcher uses the monochrome shape. |

## Search, direct calling and grouped history in 2.5

Use willing test contacts and ordinary non-emergency numbers. Record actual outcomes; these are acceptance steps, not claimed passes.

| ID | Action | Expected result |
| --- | --- | --- |
| D25-1 | Type a partial number until matches appear, then repeatedly tap the same digit position. Repeat with large fonts and one-handed mode. | Each tap still enters that digit. Results do not move the keypad or select a number. Call and backspace remain reachable. |
| D25-2 | Use the green Call button, the match phone button, then a search-result phone button in separate calls. | Each calls its displayed intended number through the selected account. Tapping a keypad match's name only fills the field. |
| D25-3 | Open Name search and progressively type a saved name; use Clear, keyboard Search and Back. | Results update immediately without dialing. Keyboard Search dismisses the keyboard; Back returns predictably. More → Edit number opens the keypad without calling. |
| D25-4 | Paste an address with an unsupported letter, an overlength draft, and valid local-script decimal digits into Edit. | Invalid text remains visible and cannot be applied or silently shortened into another destination. Valid digits retain their intended meaning. |
| D25-5 | Edit while a request is resolving, cancel a SIM chooser, deny Phone permission, and deliver a newer dial link. | An older request cannot resume after the replacement/cancellation. A permission result applies only to its original request. Recreating the screen preserves edited digits without placing a call. |
| D25-6 | Tap Call twice quickly to the same willing test recipient while the network is starting the call. | One pending outgoing submission reaches the same account. A reported failure allows an explicit retry. |
| G25-1 | Make incoming, outgoing and missed events for the same number; open Recents → All → History. | One group shows correct totals and the complete timeline. Separate numbers with the same name stay separate. Valid local/+country formats share a group only when country information supports it. |
| G25-2 | Open one event's Delete action, cancel, then confirm a separate deletion. | Cancel changes nothing. Confirmation removes only that event; other events and the saved contact remain. |
| G25-3 | Open group deletion, receive a new call from that same test number while confirmation is open, then confirm. | Only the previously confirmed IDs are removed; the newly arrived call remains. |
| G25-4 | Filter Incoming and delete a group; separately use Select mode with several groups. | Filtered deletion removes only shown Incoming events. Selection counts individual records correctly and cannot place a call. |

Repeat relevant compatibility cases on each target manufacturer's Android build. Android 8 and 17 emulator results alone do not establish every intervening version or every physical phone.

## Settings and full-screen contact photos in 2.8

| ID | Action | Expected result |
| --- | --- | --- |
| P28-1 | Open Recents, then Settings and expand Finish call setup / Call setup complete. | No setup banner appears in Recents. All five calling-access actions remain available in Settings and returning refreshes their actual state. |
| P28-2 | Use a willing saved test contact with a high-resolution photo for an incoming locked-screen call, then an outgoing call. | The correct photo fills the call background; name, number, SIM label, incoming slider and active controls remain readable and usable. |
| P28-3 | Test a bright portrait, a landscape photo and a contact without a photo, including large fonts and a small display. | Photos crop predictably, controls remain reachable, and missing photos have a clear fallback. The stored photo is unchanged. |
| P28-4 | Receive a second call from a different saved contact, answer/hold, swap, and merge where the carrier supports it. | The visible photo follows the primary caller. A delayed previous image does not replace it; a conference uses a group fallback. |
| P28-5 | Change a contact photo between calls, then test a deleted/unavailable photo or denied Contacts access. | The next call uses the current available photo or a readable fallback. Image loading never blocks call actions. |

## Presentation, privacy, and robustness

- Test 200% font scale, large display size, portrait and landscape. Caller details and call controls remain accessible and do not overlap system navigation.
- With TalkBack, verify button labels and current mute/hold/speaker states. Touch targets must remain usable.
- Verify light/dark appearance where offered, high contrast, and readable status labels.
- Use a long name, international number, no contact photo, unavailable photo URI, and withheld number. There must be a readable fallback without a main-thread stall.
- From an incoming screen over the keyguard, try every navigation control. Only call controls should be accessible until normal unlock.
- Run a long ordinary call; watch for freezes, repeated alert sounds, unnecessary screen wakeups, and repeated relaunches.
- Reboot, unlock once, and make an ordinary incoming call. Verify the default role and notification configuration survive normally.
- Inspect emergency routing in code and with an approved emulator/test harness only. Do not dial a live emergency number for QA.

## Capturing a failure

Record the test ID, exact time, initial lock/background state, expected versus actual result, and app commit. A short recording from another device is helpful for a screen-off failure. If collecting Android logs, keep only the relevant time interval and redact phone numbers, contact names, and unrelated app activity before sharing.

The release gate is a successful APK build plus passed critical incoming-call tests on the actual phone. Any failed call visibility or wrong-call action test blocks a claim that this version fixes the reported issue. A failure should produce a small reproducible test case and a targeted change, followed by the affected tests again.

Platform reference: [InCallService and default dialer responsibilities](https://developer.android.com/reference/android/telecom/InCallService), [full-screen intent controls](https://developer.android.com/about/versions/14/behavior-changes-14#secure-fsi), and [notification permission behavior](https://developer.android.com/develop/ui/compose/notifications/notification-permission). The cases above are the project's acceptance procedures; they are not reported test results.
