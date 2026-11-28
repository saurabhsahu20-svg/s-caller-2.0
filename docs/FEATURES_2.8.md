# S Caller 2.8 — call setup in Settings and full-screen contact photos

## Clean Recents, complete setup in Settings

The call list no longer contains the **Finish call setup / Review incoming call alerts** banner. The Settings gear remains in the app header. Near the top of Settings, tap **Finish call setup** or **Call setup complete** to expand the same five access actions: Default phone app, Call notifications, Incoming call alerts, Full-screen incoming calls and Calling permission.

The card reflects the current access state, and its controls remain available after setup is complete. Contacts, call history, deletion access and phone/network settings stay in their own settings section. Moving the card does not grant, revoke or bypass any Android permission.

## Full-screen photo during calls

Incoming, outgoing and connected call screens use the current saved contact's photo as a full-screen background. The image fills the display using a crop; dark shading keeps the caller identity, SIM label and call controls readable. The image is decorative and never intercepts call-control gestures. The existing incoming slider and capability-aware active-call controls remain available.

The call screen uses the contact provider's full-size photo URI, where a full-size photo is available. It does not enlarge the contact-list thumbnail by design, fetch a photo from the internet or change the stored contact picture. Photo quality depends on the image supplied by the contact provider. To set or change a photo, open the saved contact in Contacts and use its existing photo-edit action.

When there is no saved photo, access is unavailable or decoding fails, the app displays the caller's readable name/number with its default portrait treatment. A conference uses the group treatment rather than assigning the conference to one participant's photo.

Loading is bounded and runs away from the UI thread. AndroidX ExifInterface reads photo orientation consistently across the supported Android versions, including compact JPEGs. The current call ID and photo URI identify the displayed result, so an older caller's delayed image cannot appear after a new caller becomes primary. Call controls do not wait for a photo to finish loading.

## Retained behavior

The original green app icon, grouped history, explicit history deletion, incoming answer/decline slider, saved calling-SIM preferences, hold/swap/merge controls, 2–9 speed dial and number tools remain. See [2.7 behavior](FEATURES_2.7.md) for the previous changes.

## Verification and physical-device scope

Executed test counts, native screenshots and virtual-modem results are recorded in [the build report](BUILD_STATUS.md). Photo tests use synthetic images and local image-stream fixtures. The automated runtime checks do not establish every manufacturer's camera/contact-provider behavior or physical SIM/carrier behavior; the new photo cases are included in [the device plan](DEVICE_TEST_PLAN.md).

Platform references: [Contacts photo URI fields](https://developer.android.com/reference/android/provider/ContactsContract.ContactsColumns#PHOTO_URI), [BitmapFactory stream decoding](https://developer.android.com/reference/android/graphics/BitmapFactory), [AndroidX ExifInterface](https://developer.android.com/jetpack/androidx/releases/exifinterface) and [Android's compatibility recommendation](https://developer.android.com/reference/android/media/ExifInterface).
