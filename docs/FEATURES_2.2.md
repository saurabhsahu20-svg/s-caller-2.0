# S Caller 2.2 feature behavior

The three reference screenshots guide this update. Contact names, numbers and photos from those screenshots are not bundled in the app or its tests. The app reads the phone's contacts only after permission is granted.

## Contacts, Favorites and search

- The four main destinations are Recents, Contacts, Keypad and Favorites. Settings is opened with the top gear.
- Contacts show their saved photo or initials, name, number and the actual count of loaded contact-number rows. Multiple numbers for one person remain separate rows.
- Stars create Favorites inside S Caller. Favoriting a contact includes its available phone-number rows; it does not rewrite the Contacts provider's global starred flag.
- The photo action opens the phone's contact editor. Save the photo there and return to S Caller to refresh it. Read-only accounts and the installed editor determine which edits are available. S Caller does not require `WRITE_CONTACTS` for this handoff.
- A nonempty search can match saved contacts and the latest 200 recent calls. Each source still requires its own permission.
- Right swipe calls through the existing default-dialer, permission and SIM-selection flow. Left swipe opens an SMS composer. Short, cancelled or reversed drags do not act. Turning the swipe preference off leaves buttons, row taps and accessibility actions available.

## WhatsApp and Telegram

Buttons open official HTTPS chat links: `https://wa.me/<international-digits>` and `https://t.me/+<international-digits>`. Android can hand the link to an associated installed client or a browser. The contact must have an account on the chosen service; Telegram's phone-number privacy settings can prevent lookup.

Numbers must include an explicit `+` country code. The app removes ordinary display formatting and normalizes decimal digits, but never guesses a country from the device language or app owner's location. A local number prompts for the international form. Malformed input, service codes, multiple recipients and URL/query injection are rejected. No message body, attachment or send instruction is supplied.

## Incoming-call options

**Flip to silence** is off by default. With it enabled and an incoming call present, holding the screen face down briefly requests Android to silence the ringtone. The call remains incoming. Sensor registration follows the ringing-call lifecycle; missing sensors or platform restrictions do not interrupt basic calling.

**Announce saved caller name** is also off by default. Only a saved contact match is eligible; network-provided caller display names and unknown numbers are not spoken. Announcement playback is tied to that exact ringing call and stops when the call is answered, rejected, removed or silenced. Silent/vibrate mode, Do Not Disturb, another ongoing call, unavailable speech support and denied audio focus can suppress an announcement. The physical phone's speech engine and speaker behavior require device testing.

This announcement option is **device-dependent and is not a verified SIM-call voice feature**. Standard Android Telecom can hold locked audio focus while a SIM call rings, which can deny the separate speech request. The app then skips speech; it does not override the denial or take over ringtone ownership. The UI states this limitation. The policy tests verify trusted-name selection and cancellation, not audible speech during a real incoming call.

## Audio, appearance and keypad

- **Audio** during an ongoing call shows outputs actually offered by Android. Android 14+ uses real call endpoints; older devices use their reported supported route mask. Selection is reflected after the platform callback. A missing Bluetooth headset is not fabricated as an available device.
- The capability card checks whether Android reports noise suppression, acoustic echo cancellation and automatic gain control support. These checks do not open a microphone or record audio. Their availability concerns app-owned microphone/VoIP sessions; this app does not activate those effects on carrier call audio.
- AMOLED emerald is the default for new installations. Existing appearance choices are retained. Midnight blue, light and system options remain available.
- One-handed keypad mode is Off, Left or Right and is saved locally. Keys remain usable with ordinary taps and accessibility.
- SIM/network preferences open the phone's own settings, with public Android settings fallbacks. The dialer does not silently change preferred SIMs, SMS defaults or mobile-data settings.

## Platform references

- [Android: modify contacts using intents](https://developer.android.com/identity/providers/contacts-provider/modify-data)
- [WhatsApp: click to chat](https://faq.whatsapp.com/5913398998672934/)
- [Telegram: phone-number deep links](https://core.telegram.org/api/links#phone-number-links)
- [Telegram FAQ: phone-number links and privacy](https://telegram.org/faq#q-how-do-t-me-links-work)
- [Android Settings actions](https://developer.android.com/reference/android/provider/Settings)
- [Android TelecomManager.silenceRinger](https://developer.android.com/reference/android/telecom/TelecomManager#silenceRinger())
- [Android TextToSpeech](https://developer.android.com/reference/android/speech/tts/TextToSpeech)
- [AOSP Telecom ringing audio-focus state](https://android.googlesource.com/platform/packages/services/Telecomm/+/refs/heads/main/src/com/android/server/telecom/CallAudioModeStateMachine.java)
- [AOSP AudioManager call-focus implementation](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/media/java/android/media/AudioManager.java)
- [Android NoiseSuppressor](https://developer.android.com/reference/android/media/audiofx/NoiseSuppressor)
- [Android AcousticEchoCanceler](https://developer.android.com/reference/android/media/audiofx/AcousticEchoCanceler)
- [Android AutomaticGainControl](https://developer.android.com/reference/android/media/audiofx/AutomaticGainControl)

Automated runtime evidence and exact build fingerprints belong in [BUILD_STATUS.md](BUILD_STATUS.md). Real Motorola firmware, carrier, dual-SIM, sensor, speech-engine and Bluetooth tests remain in the [device test plan](DEVICE_TEST_PLAN.md).
