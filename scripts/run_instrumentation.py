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
    "feature-app-icon.png",
    "feature-contact-card.png", "feature-main-favorites.png", "feature-settings.png",
    "feature-keypad-left.png", "feature-keypad-right.png",
)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--adb", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    base = [args.adb, "-s", SERIAL]

    def shell(*command: str) -> str:
        return subprocess.run(base + ["shell", *command], capture_output=True,
                              text=True, check=True, timeout=20).stdout.strip()

    if shell("getprop", "ro.kernel.qemu") != "1" or shell("am", "get-current-user") != "0":
        raise SystemExit("Instrumentation is restricted to the disposable owner-user emulator")

    summary = {
        "status": "failed",
        "started_at": datetime.now(timezone.utc).isoformat(),
        "runner": RUNNER,
        "serial": SERIAL,
        "android_sdk": shell("getprop", "ro.build.version.sdk"),
        "scope": "Gestures, navigation, preferences, installed icon, history selection, multi-call control callbacks and intercepted composer/editor intents; no real calls or messages are sent",
    }
    output = ""
    previews_cleared = False
    try:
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
    except subprocess.SubprocessError as error:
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
