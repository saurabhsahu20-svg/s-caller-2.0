# S Caller Premium 2.7 — useful dialpad tools

## Recording removed

The unavailable Call recording information card and its general settings shortcut have been removed. There is no recording control, microphone capture, recorder service or new recording permission. Call waiting and carrier settings remain available under Multiple calls.

## Speed dial

Settings → Speed dial, the empty-keypad shortcut, and Keypad → More number actions → Speed dial open the same manager. Assign keys 2–9 to an explicit contact number or a manually entered number. Picking a contact fills an editor; Save stores it. Assignment, replacement and removal do not call. Names and full numbers are stored together locally, and survive restart.

On an empty keypad, hold a configured key to call its saved number through the normal calling-permission and saved-SIM flow. An unassigned key opens its editor. A normal tap still types a digit. A hold while digits are already entered does not call a shortcut or append an unrelated digit. Holding 0 still enters +. Changing the assignment or empty-draft eligibility cancels a held target. MainActivity also verifies the stored assignment before dispatch and cancels stale pending requests.

Slots retain the selected number as a snapshot; changing a contact name or ID cannot redirect a shortcut. Contact numbers are shown separately even if their names match. Links, multiple recipients, service codes, post-dial extensions, oversized or malformed saved records are rejected. Invalid replacement input preserves the old assignment.

## Number actions

The pinned More button is available on both roomy and compact keypads. Its actions scroll within a dialog, leaving the dialpad geometry stable.

| Action | Result |
| --- | --- |
| Paste number | Reads one clipboard text item only after the tap, validates the entire address, and fills a reviewable draft. No clipboard monitoring, URI coercion or automatic call. Invalid input keeps the existing number. |
| Save to contacts | Opens Android’s add-or-edit contact picker with the single validated phone number. The user chooses a contact/account and saves in the Contacts editor. No direct Contacts write permission or guessed name replacement. Service codes/extensions are excluded. |
| Speed dial | Opens the persistent shortcut manager. |
| Last outgoing number | Fills the most recent available outgoing-call number from permitted call history. It does not dial until Call is pressed. |

Message, WhatsApp and Telegram still open their explicit composer/chat destinations without sending anything automatically. Phone-number editing, Latin T9 matching and name search remain. Matching contacts never replace the draft on their own.

## Appearance and touch feedback

Keys now use a subtle gradient, clearer borders and rounded touch areas. Assigned shortcuts show a name when space permits, or a small accent in compact layouts. Number-field hierarchy is clearer. The match panel retains a fixed reserved height; Call, backspace and More remain pinned. One-handed and larger-font layouts keep their existing behavior. The selected green launcher artwork is retained.

Settings → Haptic feedback toggles keypad tap/hold feedback, default on. It uses Android view feedback without overriding the phone’s touch-vibration setting. Hardware vibration still depends on the device and system settings.

## Verification

Focused tests cover exact-number validation, corrupt shortcut data, persistence, duplicate contact-name choice, real app assignment/rotation/removal, explicit clipboard paste, external contact-editor intents, ordinary digit taps versus shortcut holds, stale gesture/menu cancellation and fixed control bounds. Settings tests check recording removal, the haptics preference and retained carrier settings.

The virtual-modem scenario adds an actual speed-dial outgoing call to the retained incoming/waiting/hold/swap/conference checks. Test results are recorded only after execution in [BUILD_STATUS.md](BUILD_STATUS.md). Physical Motorola firmware, SIM/carrier routing, audio, Bluetooth and physical haptics remain device acceptance checks. Previous behavior is documented in [2.6](FEATURES_2.6.md).

## Platform references

- [Contacts Provider intents](https://developer.android.com/identity/providers/contacts-provider): ACTION_INSERT_OR_EDIT and explicit editor handoff.
- [Modify contacts using intents](https://developer.android.com/identity/providers/contacts-provider/modify-data): PHONE extras and user review.
- [ClipboardManager](https://developer.android.com/reference/android/content/ClipboardManager): explicit primary-clip reads.
- [Haptic APIs](https://developer.android.com/develop/ui/views/haptics/haptics-apis): view feedback and system preference behavior.
