# S Caller Premium 2.3.1 preview — icon update verification

## Outcome

**The selected image is integrated, the APK is signed, and the final workflow passed all gates.** Installed launcher and header renders on Android 8 and Android 17 show the new framed artwork with a good fit.

The tested source is [`c19f872b9be3603329dd05f0305713d887826831`](https://github.com/saurabhsahu20-svg/s-caller-2.0/commit/c19f872b9be3603329dd05f0305713d887826831), in [workflow run 46091445006](https://github.com/saurabhsahu20-svg/s-caller-2.0/actions/runs/46091445006).

## Requested icon

The owner's selected 1254 × 1254 JPEG is the launcher color artwork and app-header image. The APK's `res/drawable-nodpi-v4/s_caller_icon_foreground.jpg` is byte-identical to the upload: SHA-256 `df423e57ca45dbe9cae3e1c7921405634e1bc2350f6dd2553c6d87ad7726d0b1`. No pixel edits or image regeneration were used.

Android's foreground layout applies 19% inset on each side so the bright green/gold frame fits the adaptive mask. The header now fits the full image instead of applying 1.3× zoom. The normal and round launcher entries resolve the same color artwork; supported themed launchers use the monochrome handset-and-waves vector and system-selected color. See [ICON_DESIGN.md](ICON_DESIGN.md) for layout measurements, platform references and source identity.

## Verification

| Gate | Result |
| --- | --- |
| Application and matching instrumentation build | Passed |
| JVM tests | 80 passed; 0 failures or skips, including 34 multi-call policy cases |
| Android lint | 0 errors; 23 nonblocking warnings |
| Android 8 / API 26 feature checks | 24 passed; 24 success records; runner exit 0 |
| Android 17 / API 37 feature checks | 24 passed; 24 success records; runner exit 0 |
| Android 17 virtual-modem call checks | 12 passed; 0 failed, skipped or not exercised |
| Evidence-parser/transport checks | 13 passed |
| Original image in the APK | Exact uploaded JPEG bytes verified |
| Signed APK | Signature Schemes v2 and v3 verified |

Visual inspection of the actual installed icon and Favorites header on both Android versions confirmed that the green/gold frame and handset are visible. These icon/header captures are clear. This targeted review does not establish that the partial rendering previously observed in some intermediate call captures is resolved; physical-device visual acceptance remains separate.

The existing runtime suite also passed locked-screen incoming, Answer/End/Decline, cold-background incoming, Hold & answer, Swap, Merge and End conference. Original call IDs TC@3 and TC@4 survived holding/swapping and became children of ACTIVE conference parent 34a6fe36-66af-4bbe-b198-2df22e984726. Ending the conference removed all live call records and preserved secure keyguard. No app crash markers were found in the captured crash/live/main logs, and cleanup reported no errors. These are virtual-modem tests, not real cellular audio tests.

The unmodified summaries are retained for [API 26 features](runtime/2.3.1-api26-feature-summary.json), [API 37 features](runtime/2.3.1-api37-feature-summary.json), and [Telecom runtime](runtime/2.3.1-emulator-summary.json). [Build identity and artifact checksums](runtime/2.3.1-build-verification.json) record the exact tested and delivered files. Full screenshots, UI hierarchies and logs remain in the workflow's Android-8-compatibility-evidence and Android-17-call-smoke-evidence artifacts for their 14-day retention period.

## Delivered APK

| Field | Value |
| --- | --- |
| File | `S-Caller-Premium-2.3.1-preview.apk` |
| Package | `com.scaller.premium.preview` |
| Version / code | `2.3.1-preview` / `20301` |
| Minimum / target API | 26 / 37 |
| Size | 11280064 bytes |
| SHA-256 | `4855951e379a699306d7c76e0a91fccd3a81d582df01739a22172949205163a8` |
| Signing-certificate SHA-256 | `bb734212d7dc70253bc443a460969797cd987938287fbb14ada19d5f2471a92f` |
| CI APK SHA-256 | `018bafcd2397f6bc423225dae45e840a2dbdbbb08d200c1e8e4a3f48e1aa837b` |

The delivered file is the tested CI APK signed with the retained preview key. All 70 non-META-INF payload entries are byte-identical to the CI APK. Its package and certificate match the chat-delivered 2.1.0, 2.2.0 and 2.3.0 previews; the higher version code makes it eligible for an in-place update. A physical-phone upgrade was not separately exercised. Independently signed GitHub artifacts and older 2.0.x previews may have different certificates.

## Scope and remaining acceptance

This is a visual/icon patch. Android 8+ remains the minimum supported configuration; emulator results do not establish every manufacturer's launcher or firmware. Real Motorola, SIM/carrier, audio and physical-device visual acceptance remain separate. Call waiting and conferencing depend on platform/carrier capabilities. The feature behavior and prior complete verification remain available in [FEATURES_2.3.md](FEATURES_2.3.md) and [BUILD_2.3.0.md](BUILD_2.3.0.md).
