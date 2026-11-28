# Outgoing, incoming and multiple-call checks on an Android emulator

These checks exercise the installed APK through Android Telecom and the emulator's virtual modem. They address the gap left by compilation and pure policy tests: whether keypad dialing reaches the intended virtual number, incoming calls produce visible controls, and those controls change the actual platform calls.

**This file is a test plan, not a pass report.** The workflow run, `qa-results/summary.json`, screenshots and diagnostic records establish what happened. Physical Motorola Edge 60 Pro acceptance remains separate in [DEVICE_TEST_PLAN.md](DEVICE_TEST_PLAN.md).

## Baseline

| Item | Configuration |
| --- | --- |
| System | Android 17 / API 37.0, Google APIs, x86_64 |
| SDK package | `system-images;android-37.0;google_apis;x86_64` |
| Repository version checked | Revision 8, `x86_64-37.0_r08.zip`, 2,143,899,425 bytes, checked 27 November 2026 [1] |
| Minimum emulator version | 37.2.11, required by this system-image package's metadata [1] |
| Runner | GitHub-hosted Linux VM with KVM; not an unprivileged container [2][3] |
| Rendering | `-gpu swiftshader`, with `-no-window -noaudio -no-snapshot -no-boot-anim` [4][5] |
| APK | The CI-built `com.scaller.premium.preview` package |
| Device selector | A specific `emulator-…` ADB serial; the harness also checks the emulator system property |

The runner must have usable KVM, and `emulator -accel-check` should succeed before boot. Android documents x86_64 images for x86_64 hardware acceleration. `swiftshader_indirect` is deprecated; this setup uses the current `swiftshader` mode. [4]

## Provisioning boundaries

The harness operates only on the disposable emulator. It selects S Caller Premium as the default Phone app, grants the runtime permissions used by these cases, and enables full-screen notification access for the test. This establishes the expected precondition; it does not prove that a real user's setup is correct.

Before setting the test PIN, the outgoing case opens the visible keypad, types the fixed synthetic number `15551230005`, verifies the full field and an empty live call list, and taps Call. It does not inject DIALING or ACTIVE. Android and the virtual modem process the app's normal outgoing request. The harness requires one fresh cellular Telecom call ID in DIALING or ACTIVE, corroborates its complete number on the actual call screen, taps End call, and requires that ID to disappear and the screen to close. No real carrier or physical device is used.

The speed-dial case also runs before PIN setup. It opens the actual manager, refuses to overwrite an assigned key 2, enters the synthetic name `SpeedDialFixture` and number `15551230006`, saves, and reopens the editor to verify persistence. Live Telecom checks establish that editing and saving did not place a call. After independently verifying the keypad is empty, the harness holds the observed physical key 2 for one second. The same outgoing-call oracle requires exactly one fresh call and its complete intended destination, then the real End call control must remove it. The case removes only its own key-2 assignment through the manager and verifies that the editor is empty; a finalizer also attempts this scoped cleanup after a failure.

The seven original regression checks and the first call of the concurrent-call case use the emulator's `gsm call` console command with fictional test numbers. The modern console wrapper maintains a single inbound monitor socket, so the second concurrent incoming call uses a separate connection to the modern modem's HOST endpoint. API 37 stays on its normal modern modem backend; `-verbose` exposes the ephemeral HOST port in this run's emulator log. The harness accepts only one unambiguous unprivileged port and connects to literal IPv6 loopback, with literal IPv4 loopback as a connection fallback. The guest/RIL modem port is never used. [6][10][11][12]

The additional session sends the host's four-byte `REM0` selector followed by the documented five-field incoming command for the exact whitelisted synthetic number. It injects only INCOMING state 4, retains the socket through diagnostic capture, and sends state 6 for explicit teardown before closing. It cannot inject ACTIVE or HELD. Modem replies are retained as diagnostics; they do not establish an application pass. [10][13]

Android routes all these virtual events through its normal telephony framework. Fresh `dumpsys telecom` **CallsManager → mCalls** records provide the independent call-state evidence, with each synthetic call bound to its unique system call ID. Historical event logs are excluded from live-state assertions. The emulator does not provide real call audio. [6]

On emulator 37.3.10, `gsm list` returned an empty legacy list while Android Telecom had a live ringing call and the app's full-screen UI was visible. The console implementation dispatches `gsm call` through its current modem wrapper but reads `gsm list` through the legacy modem API. Therefore an empty `gsm list` is retained only as diagnostic data and cannot establish that a call is absent. [9]

Do not use an outbound Telecom call to a real number, call an emergency number, connect a real phone to the harness, manually launch the private call activity to satisfy a visibility assertion, or inject fake `CallController` state.

## Required assertions

| Case | Evidence needed for a pass |
| --- | --- |
| Install and launch | APK is installed, the normal launcher activity opens, and no application crash blocks setup. |
| Role and permission preconditions | The system reports S Caller Premium as the default dialer; the needed effective permissions and full-screen access are recorded. |
| Keypad outgoing call | Physical keypad taps retain the exact synthetic number without placing a call. The green Call button creates exactly one fresh cellular Telecom call with that destination; the complete number also appears on the live call screen. End call removes that exact ID. |
| Speed-dial outgoing call | Assignment through the actual manager places no call. A physical long press on key 2 from an empty keypad creates exactly one fresh cellular call to `15551230006`, verified on the actual call screen. End call removes that exact ID; only the test's own slot is removed afterward. |
| Incoming call with screen asleep | The device is put to sleep first; a virtual incoming call causes the actual S Caller `CallActivity` to become visible without the test launching it. Answer and Decline are usable UI controls. |
| Answer and end | Tapping the app's Answer control changes the same system call ID to ACTIVE in Telecom's current live calls; tapping End call must remove it from that collection. A screen-only label change is insufficient. |
| Answer-transition regression | The app PID remains unchanged and NotificationManager's active notification list contains the exact user/package/UID key for ongoing call notification 1003. Save that notification record; catching a posting exception alone is insufficient. |
| Cold background process | With no active call, put the app in the background and kill that background process. Verify that it is absent before generating the next incoming call. The system must recreate it and present the call. A force-stop is a different condition. |
| Decline | Tapping the app's Decline control removes that exact system call ID from Telecom's live call records. |
| Second incoming call | The first exact call ID remains ACTIVE while a fresh second ID is RINGING; the app displays the second synthetic number and usable incoming controls. |
| Hold and answer | The app's Hold & answer control must produce first ON_HOLD and second ACTIVE without replacing either call ID. |
| Swap | If the actual enabled Swap control is available, tapping it must exchange ACTIVE and ON_HOLD for the same two IDs. |
| Merge | If the actual enabled Merge control is available, tapping it must produce a new ACTIVE platform conference parent with both original calls as ACTIVE children. Two independent ACTIVE calls are insufficient. |
| End multiple calls | End conference removes the parent and children; without a merge, ending one call must preserve the other before ending it separately. The call screen must close and the secure keyguard remain locked. |

Unavailable hold/swap/merge capabilities are recorded as `not_exercised`, never passed. An enabled action that fails to produce its required actual state fails the suite. The initial second-call injection must itself reach Telecom; a console success response or connected host socket cannot satisfy that prerequisite.

After the unlocked outgoing case, the harness installs and verifies a nonempty PIN, then requires user 0's live TrustManager `deviceLocked=true` and window-policy `showing=true` before, during, and after each locked incoming/multiple-call case. Android 17 omits the older window-policy `secure` dump field. After End or Decline, the harness retries fresh diagnostics for up to 20 seconds because a busy framework can briefly return an empty TrustManager dump. Missing data never satisfies the assertion, and the retry does not send any lock, unlock or screen command. PIN verification is never performed during a call. A screen-off observation by itself is insufficient proof of a secure lock. [7][8]

Record an unlocked heads-up-notification case separately if it is exercised; a posted notification alone does not prove that a banner was visually shown.

## Evidence and failure handling

The harness uses bounded waits and writes a JSON outcome, screenshots, UI hierarchies, relevant activity/notification/Telecom state, and logs to `qa-results/`. Capture the failure state before cleanup. A test setup failure, emulator boot failure or ADB timeout must fail or remain explicitly unverified; none can be recorded as an application pass.

Keep virtual modem calls, owned remote sockets and any test lock credential cleanup in a finalizer. Retain emulator image/build identifiers, modem configuration and radio diagnostics with the result. Screenshots contain only the disposable emulator and synthetic test data. A separate Android 8 / API 26 job runs the same feature instrumentation against the minimum supported version; it does not run this virtual-modem call suite.

These tests do not establish carrier connectivity, emergency behavior, microphone or speaker audio quality, Bluetooth interoperability, real dual-SIM behavior, Motorola firmware behavior, or full device compatibility. They complement the physical-phone checklist.

## Primary references

1. [Google's Android emulator image repository metadata](https://dl.google.com/android/repository/sys-img/google_apis/sys-img2-4.xml)
2. [GitHub-hosted runner specifications and Android acceleration](https://docs.github.com/en/actions/reference/runners/github-hosted-runners)
3. [GitHub's KVM configuration guidance](https://github.blog/changelog/2024-04-02-github-actions-hardware-accelerated-android-virtualization-now-available/)
4. [Android emulator hardware and graphics acceleration](https://developer.android.com/studio/run/emulator-acceleration)
5. [Android emulator command-line startup](https://developer.android.com/studio/run/emulator-commandline)
6. [Android emulator console and telephony emulation](https://developer.android.com/studio/run/emulator-console)
7. [AOSP lock-settings credential verification](https://android.googlesource.com/platform/frameworks/base/+/master/services/core/java/com/android/server/locksettings/LockSettingsShellCommand.java)
8. [AOSP TrustManager locked-state computation and diagnostics](https://android.googlesource.com/platform/frameworks/base/+/master/services/core/java/com/android/server/trust/TrustManagerService.java)
9. [Android emulator console modem dispatch](https://android.googlesource.com/platform/external/qemu/+/emu-master-dev/android/android-emu/android/console.cpp)
10. [Modern modem host listener, REM0 sessions and console socket ownership](https://android.googlesource.com/platform/external/qemu/+/emu-master-dev/android/third_party/modem-simulator/modem_main.cpp)
11. [Emulator verbose command-line option](https://android.googlesource.com/platform/external/qemu/+/emu-master-dev/android/emu/cmdline/src/android/cmdline-option.cpp) and [debug logging configuration](https://android.googlesource.com/platform/external/qemu/+/emu-master-dev/android/emu/base/logging/src/android/base/logging/LogConfiguration.cpp)
12. [Emulator modem loopback listener implementation](https://android.googlesource.com/platform/external/qemu/+/emu-master-dev/android/third_party/modem-simulator/common/libs/fs/shared_fd.cpp)
13. [Virtual modem remote incoming/hangup and native call operations](https://android.googlesource.com/device/google/cuttlefish/+/refs/heads/master/host/commands/modem_simulator/call_service.cpp)

## 2.6 regression coverage

The compact history fixtures physically distinguish row taps, explicit phone taps and swipes. Existing provider-backed deletion tests retain frozen exact-ID scopes. SIM tests cover persisted SYSTEM/ASK/SAVED choices, missing permissions/accounts, exact selection between same-carrier accounts and actual MainActivity settings/keypad recreation. No emergency call is placed; pure policy checks cover the platform classification result.

Incoming-call feature instrumentation checks physical left/right release, short/cancelled/vertical/off-thumb/reversed/multi-pointer gestures, duplicate dispatch, changed call ID and operation availability, accessible actions and RTL direction. The live Android 17 smoke obtains the pinned slider's current UI bounds and performs real `input swipe` gestures for Answer, Decline and Hold & answer, followed by independent Telecom-state assertions. These thirteen runtime gates remain required.

## 2.7 speed-dial runtime gate

The existing thirteen gates are preserved. `speed_dial_long_press_places_exact_outgoing_virtual_call_and_ends_it` adds one required gate, for **fourteen total**. The scenario uses the actual manager, physical long press, real outgoing Telecom call and actual End call action; it never substitutes a call intent, injected modem state, direct preference write or callback counter. Evidence includes assignment and empty-keypad hierarchies, the exact key bounds and hold duration, the fresh call ID/full destination, End-call removal, and the cleared fixture slot. Missing setup, an unavailable long-press action, a wrong destination or a duplicate call fails the gate rather than counting as unexercised.
