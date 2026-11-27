# S Caller Premium 2.1.0 preview — verification status

## Added in this version

Contacts and Recents now support physical right swipe to Call and left swipe to Message. A deliberate drag must pass the action threshold and be released; partial, cancelled or pulled-back gestures return the row without activating the swipe action. The row remains in the list. Call reuses the existing permission/default-role/SIM-selection flow. Message opens the selected single recipient in an external SMS composer and never sends a message automatically.

The UI reveals green Call and blue Message actions, includes a short discovery hint, and offers visible buttons and TalkBack actions. Private entries without a number are disabled. Settings displays the actual build version.

## Verification in progress

| Gate | Current result |
| --- | --- |
| Local APK compilation | Passed |
| Local JVM unit tests | 13 passed, 0 failures or errors |
| Local Android lint | Passed, 0 errors and 11 nonblocking warnings |
| Android gesture/SMS instrumentation | Pending emulator execution |
| Existing incoming-call runtime suite | Pending rerun on the 2.1.0 APK |
| Motorola Edge 60 Pro / real SIM / audio | Not run |

The five additional JVM tests validate SMS recipient normalization and reject hidden callers, multiple-recipient/query input, service codes and oversized values. Android instrumentation exercises real Compose touch events and Android Intent/Uri behavior, using callbacks/intercepted intents so the tests do not make outgoing calls or send messages. The separate incoming-call suite uses the emulator's virtual modem.

This report will be updated with the final source commit, workflow result and exact delivered APK identity after verification. The earlier successfully tested version remains documented in [BUILD_2.0.2.md](BUILD_2.0.2.md).

## Phone acceptance

Follow the swipe cases W1–W8 in [DEVICE_TEST_PLAN.md](DEVICE_TEST_PLAN.md), along with the locked/background incoming-call cases. A passing emulator suite does not establish Motorola firmware, carrier/SIM or audio behavior. This is a personal testing preview.

## Android contracts

The composer uses Android's [ACTION_SENDTO/smsto text-message contract](https://developer.android.com/guide/components/intents-common#Messaging). It launches directly and handles an unavailable activity, following Android's [package-visibility guidance for launching another app](https://developer.android.com/training/package-visibility/use-cases#launch-another-app). Instrumentation uses the documented [ADB AndroidJUnitRunner invocation](https://developer.android.com/studio/test/command-line#RunTestsDevice).
