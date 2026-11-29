# S Caller 2.8.1 — swipe actions in contact search

## Fixed behavior

Search by a name or phone number in Contacts, then swipe the matching saved-contact row right and release to call its full saved number. Swipe left and release to open an SMS composer for that same number. Typing or changing the query never starts a call or sends a message.

Search results now use the same gesture component as the normal Contacts list. The previous search-specific row supported taps and its phone button but had no horizontal swipe handling. The search hint now describes the available gestures.

The existing **Settings → Swipe to call or message** preference also applies to searched contacts. Turning it off leaves taps for contact details, the phone button, accessible actions and the More menu available. A horizontal drag with shortcuts disabled does not become a tap-to-call on release.

Rows are keyed by contact identity and the exact saved number. Replacing a result cancels its in-progress gesture, and contacts with multiple numbers keep separate actions for each number. A short, cancelled or vertical drag does not complete a swipe action.

## Existing actions

Tap a contact to open its details, or tap its phone button to call directly. The More menu retains **Edit number before call**, **Edit saved contact** and **Call history** when history exists. Both tap and swipe use the existing outgoing-call checks and saved SIM choice. Message composition opens the phone's SMS app; it does not send a message automatically.

The Settings call-setup card and full-screen incoming/outgoing contact photos from [2.8](FEATURES_2.8.md) remain available.

## Contact details, editing and deletion

Tapping a saved contact in Contacts, Favorites or search opens a contact-details sheet. It shows the photo/name and all loaded phone numbers belonging to that exact saved contact, with the selected number first. Each number has separate Call and Message buttons. **Edit contact** opens the phone's existing contact editor; returning refreshes the displayed data.

**Delete contact** requests contact-write permission only when needed, then reads a fresh deletion preview. Permission approval alone never deletes data. A separate confirmation shows the contact name, all saved numbers and linked-source scope. Cancel keeps the contact. Confirmation removes that one saved contact, and the app refreshes the list. Call history is retained.

Deleting a contact removes its saved details and constituent linked entries; a synced-account deletion may propagate to that account and other devices. This scope is stated before confirmation, following the [Contacts contract](https://developer.android.com/reference/android/provider/ContactsContract.Contacts). This is contact deletion, not just deletion of the currently displayed phone-number row.

The provider operation checks the frozen contact identity, lookup key, timestamp and linked-source versions in the same non-yielding transaction as the exact-contact deletion. A changed or unavailable contact, missing permission or a read-only source produces a review/error state. Pending deletion and confirmation are not restored after recreation. See Android's [Contacts Provider guide](https://developer.android.com/identity/providers/contacts-provider) for batch and editing-intent behavior.

## Verification scope

The [current build report](BUILD_STATUS.md) records the actual build and test results. The targeted native search tests use synthetic contacts and callback captures, including name/number filtering, exact-number actions, disabled gestures and replacing a result while dragging. Further UI and provider tests cover contact details, editor/call/message callback separation, confirmation/cancel and exact deletion of synthetic local fixtures. The actual Activity navigation test checks cancellation preserves data, successful deletion refreshes search and an unrelated contact remains unchanged. Android 8 and Android 17 emulators are used by the existing CI workflow. Physical Motorola touch/keyboard behavior and real SIM/carrier calling still require device acceptance checks.
