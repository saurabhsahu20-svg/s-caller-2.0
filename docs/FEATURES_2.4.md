# S Caller Premium 2.4 — keypad and call history

## Stable number entry

The reported defect was caused by inserting a contact-results list between the number field and digit keys. Its changing height moved a different target underneath the next finger tap and could push Call below the navigation bar.

The keypad now uses the bounded space above navigation. The number field, SIM/match controls and Call/backspace row have stable positions. Contact results never enter the digit layout. Tap **Matches** to open a separate picker containing a snapshot of the matching contacts. Only choosing a row fills the number; it does not place a call. The current number and contact permission must still match the picker before it stays open.

Normal entry uses the app's number keys. **Edit** opens a separate text editor for cursor placement, selection and pasting. **Use number** applies the draft; Cancel discards it. This keeps the system keyboard from resizing the live keypad. The clear button and long-press backspace clear the number. Long-press zero enters plus.

The left/right hand preference remains physical, including in RTL layouts. In compact windows or with large fonts, Message/WhatsApp/Telegram move into the **three-dot More button** so Call and backspace remain visible. Very short windows scroll only the digit grid. Contact matching, SIM selection and external-app shortcuts keep their existing behavior.

## Edit and delete call entries

In **Recents**, open **More** on a call card:

- **Edit number before call** puts its available number in Keypad and clears any pending call/SIM choice. Change the number and explicitly tap Call to dial. It does not rewrite the original call's timestamp, duration or saved contact.
- **Delete this call** asks for confirmation and removes that one call-log entry from the phone's shared history.

The details sheet also offers these actions. **Edit saved contact** opens the phone's Contacts editor only when exactly one saved contact ID matches the number. A shared number belonging to several contacts does not silently choose an arbitrary editor target.

Opening call details, a deletion confirmation or the keypad for editing releases the search field's focus and hides its keyboard. Returning from a dialog can then keep the call row in view instead of scrolling back to the focused search field.

For multiple entries, use **Select**, choose the rows, then **Delete selected calls**. A private/withheld-number entry can be deleted even though its number cannot be copied, edited or called. Copy and Share still use only available numbers.

### Deletion scope and access

Deletion requires S Caller to remain the default Phone app and have `WRITE_CALL_LOG`. This is optional access, separate from call readiness. Granting permission only opens a confirmation; it never starts a deletion. Android documents call-log write permission as dangerous and hard restricted, so some installers or devices can continue to deny it. The app reports denial and leaves history intact.

The confirmation freezes a deduplicated set of positive call-log IDs. No query by number, contact or current filter is used for deletion. A newer call for the same person is outside that confirmation. The writer uses parameterized ID batches, checks current role and permission before each batch, and stops if either changes. Counts report confirmed provider results; an uncertain provider response is reported as interrupted rather than claiming all rows were removed. The list refreshes after the operation. Repeated confirmation taps are disabled while deletion is running.

Deleting history does not delete a saved contact. It removes the selected records from the shared Android call-log provider, so other phone apps also stop showing those records. There is no app undo for deleted call history.

## Call recording: actual support

**This version does not implement SIM call recording or a no-beep recorder.** Settings → Call recording explains this and provides **Phone call settings**. The shortcut opens a public general calling/settings destination; it does not promise a recording-specific screen or detection of OEM recording support.

Android's protected voice uplink/downlink capture requires a privileged preinstalled app with `CAPTURE_AUDIO_OUTPUT`. Selecting S Caller as the default Phone app and granting ordinary microphone permission does not make this APK privileged. Microphone-only capture is not a reliable recording of both call participants. This update does not request `RECORD_AUDIO`, use an accessibility recorder or present a recording switch that cannot work.

Motorola's published Edge 60 Pro guide says recording depends on carrier/country and the announcement cannot be turned off. That guide is for its Android 15 documentation; it is not proof of the owner's Android 17 firmware behavior. Recording controls, availability and announcements remain controlled by the phone's installed system/Phone app.

Official references:

- [Android: sharing audio input during voice calls](https://developer.android.com/media/platform/sharing-audio-input#voice_call_ordinary_app)
- [Android: MediaRecorder audio sources](https://developer.android.com/reference/android/media/MediaRecorder.AudioSource)
- [Android: WRITE_CALL_LOG permission](https://developer.android.com/reference/android/Manifest.permission#WRITE_CALL_LOG)
- [Motorola Edge 60 Pro: during a call](https://help.motorola.com/hc/7164/15/global/en-gb/CGjcb1208142143.html)
- [Google Phone: record calls](https://support.google.com/phoneapp/answer/9803950?hl=en)

## Verification and device acceptance

Focused regressions exercise unchanged digit/Call bounds as matches appear, repeated taps at the same physical coordinate, explicit snapshot selection, large-font compact layouts, exact-ID provider deletion, cancellation and permission loss, and action routing without accidental calls. Provider and app-flow tests use only synthetic records in disposable emulators and clean their own returned IDs.

Actual pass/fail results, APK identity and remaining device limits belong in [BUILD_STATUS.md](BUILD_STATUS.md). Android 8/API 26 and Android 17/API 37 emulator results do not establish every manufacturer's behavior or a real Motorola/carrier test.

On the Motorola handset, check typing and backspace with suggestions, Call visibility above navigation, your chosen font/display size and one-hand mode. Test deletion with an unneeded call entry and verify another entry for the same number remains. Check that Edit number merely fills the keypad. Keep the existing physical incoming-call, call-waiting and audio acceptance checks in [DEVICE_TEST_PLAN.md](DEVICE_TEST_PLAN.md).
