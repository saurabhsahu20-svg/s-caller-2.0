#!/usr/bin/env python3
"""Run the matching instrumentation APK on the disposable CI emulator.

Android's shell exit code alone does not establish that JUnit passed. Require a
complete successful runner result and one success record per executed test.
"""

from __future__ import annotations

import argparse
from datetime import datetime, timezone
import json
from pathlib import Path
import re
import subprocess


SERIAL = "emulator-5554"
PACKAGE = "com.scaller.premium.preview"
RUNNER = "com.scaller.premium.preview.test/androidx.test.runner.AndroidJUnitRunner"
PREVIEWS = (
    "feature-app-icon.png", "feature-speed-dial.png", "feature-keypad-number-actions.png", "feature-keypad-speed-dial.png",
    "feature-contact-card.png", "feature-main-favorites.png", "feature-settings.png",
    "feature-recents-clean.png", "feature-settings-call-setup.png",
    "feature-call-photo-incoming.png", "feature-call-photo-outgoing.png",
    "feature-call-photo-compact.png", "feature-call-photo-fallback.png",
    "feature-keypad-left.png", "feature-keypad-right.png",
    "feature-keypad-stable-matches.png", "feature-keypad-compact.png",
    "feature-history-delete-confirmation.png",
    "feature-history-post-cancel.png",
    "feature-history-grouped-row.png", "feature-contact-search-live.png",
    "feature-contact-search-swipe-name.png", "feature-contact-search-swipe-number.png",
    "feature-contact-details.png", "feature-contact-details-large-text.png", "feature-contact-delete-confirmation.png",
    "feature-contact-details-navigation.png", "feature-contact-delete-navigation.png",
    "feature-history-group-delete-confirmation.png", "feature-history-group-menu-failure.png",
    "feature-history-details.png", "feature-incoming-slider.png", "feature-calling-sim-picker.png",
    "feature-keypad-number-swipe-call.png", "feature-keypad-number-swipe-message.png",
    "feature-keypad-number-swipe-large-text.png", "feature-sms-data-sim-settings.png",
    "feature-call-touch-lock.png", "feature-call-near-ear-guard.png",
)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--adb", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    base = [args.adb, "-s", SERIAL]

    def shell(*command: str, check: bool = True) -> str:
        return subprocess.run(base + ["shell", *command], capture_output=True,
                              text=True, check=check, timeout=20).stdout.strip()

    if shell("getprop", "ro.kernel.qemu") != "1" or shell("am", "get-current-user") != "0":
        raise SystemExit("Instrumentation is restricted to the disposable owner-user emulator")

    summary = {
        "status": "failed",
        "started_at": datetime.now(timezone.utc).isoformat(),
        "runner": RUNNER,
        "serial": SERIAL,
        "android_sdk": shell("getprop", "ro.build.version.sdk"),
        "scope": "Typed-number and contact gestures, touch shields and guarded call callbacks, original-tone playback/default URI provider checks with restored system sounds, SMS/data SIM summaries and settings intents, contact details and confirmed deletion of owned synthetic fixtures, navigation, preferences, call-photo presentation, installed icon, history selection and exact-ID deletion, multi-call controls and intercepted external intents; no real calls or messages are sent",
    }
    output = ""
    previews_cleared = False
    try:
        # Only this guarded disposable emulator is changed. Native window/IME
        # animations are outside Compose's test clock and can outlive node checks.
        animation_scales = {}
        summary["animation_scales"] = animation_scales
        for setting in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"):
            before = shell("settings", "get", "global", setting)
            shell("settings", "put", "global", setting, "0")
            during = shell("settings", "get", "global", setting)
            animation_scales[setting] = {"before": before, "during": during}
            if float(during) != 0.0:
                raise RuntimeError("The disposable emulator did not disable " + setting)
        (args.output / "instrumentation-animation-settings.json").write_text(
            json.dumps(animation_scales, indent=2) + "\n", encoding="utf-8")
        # Provision before am instrument. Revoking/changing role permissions from
        # an instrumented test can kill its own process. This emulator is discarded
        # after CI; the following incoming-call smoke also uses this same dialer.
        sdk = int(summary["android_sdk"])
        if sdk >= 29:
            shell("cmd", "role", "add-role-holder", "--user", "0", "android.app.role.DIALER", PACKAGE)
            holders = shell("cmd", "role", "get-role-holders", "--user", "0", "android.app.role.DIALER")
            if PACKAGE not in holders.split():
                raise RuntimeError("The disposable emulator did not grant the Phone role")
        else:
            shell("telecom", "set-default-dialer", PACKAGE)
            if shell("telecom", "get-default-dialer") != PACKAGE:
                raise RuntimeError("The disposable emulator did not select the default phone app")
        for permission in ("READ_CALL_LOG", "WRITE_CALL_LOG", "READ_CONTACTS", "WRITE_CONTACTS"):
            # The dialer role may already grant these restricted permissions.
            # Redundant-grant shell errors are harmless only if state is granted.
            shell("pm", "grant", PACKAGE, "android.permission." + permission, check=False)
        package_state = shell("dumpsys", "package", PACKAGE)
        (args.output / "instrumentation-permissions.txt").write_text(package_state, encoding="utf-8")
        for permission in ("READ_CALL_LOG", "WRITE_CALL_LOG", "READ_CONTACTS", "WRITE_CONTACTS"):
            if not re.search(r"android\.permission\." + permission + r":\s*granted=true", package_state):
                raise RuntimeError("The disposable emulator did not grant " + permission)
        summary["synthetic_call_log_access"] = "default phone app with READ_CALL_LOG and WRITE_CALL_LOG"
        summary["synthetic_contact_access"] = "READ_CONTACTS and WRITE_CONTACTS; fixture tests only delete their own returned IDs"
        # Only this guarded, disposable owner-user emulator is changed. Tone
        # regressions restore the previous ringtone/notification URIs in finally.
        shell("appops", "set", PACKAGE, "WRITE_SETTINGS", "allow")
        write_settings = shell("appops", "get", PACKAGE, "WRITE_SETTINGS")
        if not re.search(r"WRITE_SETTINGS:\s*allow\b", write_settings):
            raise RuntimeError("The disposable emulator did not allow tone-setting verification")
        (args.output / "tone-settings-access.txt").write_text(write_settings, encoding="utf-8")
        summary["tone_settings_access"] = "WRITE_SETTINGS app-op granted on disposable emulator; tests restore previous sound defaults"
        shell("input", "keyevent", "KEYCODE_WAKEUP")
        shell("wm", "dismiss-keyguard")
        shell("run-as", PACKAGE, "rm", "-f", *("files/qa/" + name for name in PREVIEWS))
        previews_cleared = True
        result = subprocess.run(base + ["shell", "am", "instrument", "-w", "-r", RUNNER],
                                capture_output=True, text=True, timeout=480)
        output = result.stdout + result.stderr
        print(output, flush=True)
        success = re.search(r"(?m)^\s*OK \((\d+) tests?\)\s*$", output)
        completed = len(re.findall(r"(?m)^INSTRUMENTATION_STATUS_CODE:\s*0\s*$", output))
        bad = re.search(r"FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED|"
                        r"shortMsg=|Process crashed|INSTRUMENTATION_STATUS_CODE:\s*-\d+", output)
        tests = int(success.group(1)) if success else 0
        final = re.search(r"(?m)^INSTRUMENTATION_CODE:\s*-1\s*$", output)
        summary.update(tests=tests, passed_status_records=completed, shell_exit_code=result.returncode)
        if result.returncode != 0 or not final or bad or tests == 0 or completed != tests:
            summary["failure"] = "The runner did not report a complete successful test suite; see instrumentation log"
        else:
            summary["status"] = "passed"
    except subprocess.TimeoutExpired as error:
        chunks = [error.stdout, error.stderr]
        output = "\n".join(chunk.decode(errors="replace") if isinstance(chunk, bytes) else chunk
                           for chunk in chunks if chunk)
        summary["failure"] = "Instrumentation exceeded the eight-minute timeout"
    except (subprocess.SubprocessError, RuntimeError, ValueError) as error:
        summary["failure"] = str(error)
    finally:
        previews = []
        for name in (PREVIEWS if previews_cleared else ()):
            try:
                capture = subprocess.run(base + ["exec-out", "run-as", PACKAGE, "cat", "files/qa/" + name],
                                         capture_output=True, timeout=20)
                if capture.returncode == 0 and capture.stdout.startswith(b"\x89PNG\r\n\x1a\n"):
                    (args.output / name).write_bytes(capture.stdout)
                    previews.append(name)
            except subprocess.SubprocessError:
                pass
        summary["fresh_previews"] = previews
        summary["finished_at"] = datetime.now(timezone.utc).isoformat()
        (args.output / "swipe-instrumentation.txt").write_text(output, encoding="utf-8")
        (args.output / "swipe-instrumentation-summary.json").write_text(
            json.dumps(summary, indent=2) + "\n", encoding="utf-8")
        if summary["status"] != "passed":
            for name, command in (
                ("swipe-failure-crash.txt", ["shell", "logcat", "-b", "crash", "-d"]),
                ("swipe-failure-screen.png", ["exec-out", "screencap", "-p"]),
            ):
                try:
                    capture = subprocess.run(base + command, capture_output=True, timeout=20)
                    (args.output / name).write_bytes(capture.stdout)
                except subprocess.SubprocessError:
                    pass
        print(json.dumps(summary, indent=2), flush=True)
    return 0 if summary["status"] == "passed" else 1


if __name__ == "__main__":
    raise SystemExit(main())
