#!/usr/bin/env python3
"""Exercise real Telecom incoming calls on a disposable Android emulator only.

The installed preview APK is never replaced by a test double. Incoming events use
the emulator's virtual modem; UI actions must change the live Telecom call state. This
does not place real telephone calls, and it cannot validate audio or OEM firmware.
"""

from __future__ import annotations

import argparse
from datetime import datetime, timezone
import json
from pathlib import Path
import re
import shlex
import subprocess
import sys
import time
import traceback
import xml.etree.ElementTree as ET


PACKAGE = "com.scaller.premium.preview"
MAIN = PACKAGE + "/com.scaller.premium.MainActivity"
CALL = PACKAGE + "/com.scaller.premium.CallActivity"
NUMBERS = ("15551230001", "15551230002")
TEST_PIN = "246810"
REMOTE_XML = "/sdcard/scaller-smoke-window.xml"
TELEPHONY_SERVICE = "com.android.phone/com.android.services.telephony.TelephonyConnectionService"


class CheckFailure(RuntimeError):
    def __init__(self, message: str, category: str = "product_assertion"):
        super().__init__(message)
        self.category = category


def utc_now() -> str:
    return datetime.now(timezone.utc).isoformat()


def parse_keyguard(text: str) -> dict[str, str]:
    """Only read the delegate state, not an unrelated 'showing' property."""
    match = re.search(r"(?m)^\s*KeyguardServiceDelegate[^\n]*\n", text)
    if not match:
        return {}
    block = text[match.end():]
    result = {}
    for key in ("showing", "occluded", "secure", "screenState", "interactiveState"):
        value = re.search(r"(?m)^\s*" + key + r"\s*=\s*([^\n]+)", block)
        if value:
            result[key] = value.group(1).strip()
    return result


def parse_device_locked(text: str, user_id: int = 0) -> bool | None:
    """Read exactly the selected user's TrustManager state, never another profile.

    TrustManagerService.dumpUser prints this on the user header. For the current
    full user, deviceLocked is derived from a secure credential, showing keyguard,
    and absence of trust/biometric unlock. Missing data remains unknown and fails
    the test; it is not inferred from screen state or an installed PIN alone.
    """
    header = re.compile(r'^\s*User\s+"[^\"]*"\s+\(id=' + str(user_id) + r'[,)]')
    for line in text.splitlines():
        if header.search(line):
            match = re.search(r"\bdeviceLocked=(1|0|true|false)\b", line)
            return match.group(1) in ("1", "true") if match else None
    return None


def parse_live_calls(text: str) -> dict[str, dict[str, str]]:
    """Read only the complete CallsManager.mCalls list, never historical events.

    Missing/truncated/unknown output is an automation error, not an empty list.
    AOSP prints each current Call on one indented line, followed by a sibling
    pending-call field or mCallAudioManager. Those boundaries make removal proof
    independent of duplicate call descriptions elsewhere in dumpsys telecom.
    """
    lines = text.splitlines()
    managers = [i for i, line in enumerate(lines) if line.strip() == "CallsManager:"]
    if len(managers) != 1:
        raise CheckFailure("Telecom dump has no unique CallsManager section", "automation")
    start = managers[0]
    manager_indent = len(lines[start]) - len(lines[start].lstrip(" "))
    headers = [i for i in range(start + 1, len(lines)) if lines[i].strip()]
    if not headers:
        raise CheckFailure("Telecom CallsManager dump is truncated", "automation")
    header = headers[0]
    indent = len(lines[header]) - len(lines[header].lstrip(" "))
    if lines[header].strip() != "mCalls:" or indent != manager_indent + 2:
        raise CheckFailure("Telecom dump has no current mCalls header", "automation")
    calls = {}
    for line in lines[header + 1:]:
        if not line.strip():
            continue
        depth = len(line) - len(line.lstrip(" "))
        if depth <= indent:
            boundary = re.match(r"m(?:CallAudioManager|PendingCall|PendingRedirectedOutgoingCallInfo|PendingUnredirectedOutgoingCallInfo):", line.strip())
            if depth != indent or not boundary:
                raise CheckFailure("Telecom mCalls list has an unrecognized boundary", "automation")
            return calls
        entry = line.strip()
        fields = {
            "id": re.search(r"^\[Call id=(TC@\d+),", entry),
            "state": re.search(r", state=([A-Z_]+),", entry),
            "connection_service": re.search(r", tpac=(ComponentInfo\{[^}]+\}|null),", entry),
            "handle": re.search(r", handle=([^,]+),", entry),
            "voip": re.search(r"\], voip=(true|false)$", entry),
        }
        if depth != indent + 2 or not all(fields.values()):
            raise CheckFailure("Telecom mCalls contains an unrecognized call record", "automation")
        call = {name: match.group(1) for name, match in fields.items()}
        component = call["connection_service"]
        if component.startswith("ComponentInfo{"):
            call["connection_service"] = component[len("ComponentInfo{"):-1]
        if call["id"] in calls:
            raise CheckFailure("Telecom mCalls contains a duplicate call ID", "automation")
        calls[call["id"]] = call
    raise CheckFailure("Telecom mCalls list is truncated before its boundary", "automation")


def matches_test_handle(handle: str, number: str) -> bool:
    """Corroborate the synthetic caller when Telecom masks all but its suffix."""
    if not handle.startswith("tel:"):
        return False
    value = re.sub(r"[ +()-]", "", handle[4:])
    if value == number:
        return True
    masked = re.fullmatch(r"\*+([0-9]{2,})", value)
    return bool(masked and len(value) == len(number) and number.endswith(masked.group(1)))


def bounds(node: ET.Element) -> tuple[int, int, int, int] | None:
    match = re.fullmatch(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", node.get("bounds", ""))
    if not match:
        return None
    rect = tuple(int(value) for value in match.groups())
    return rect if rect[2] > rect[0] and rect[3] > rect[1] else None


def control(tree: ET.Element, label: str) -> ET.Element | None:
    """Find the real clickable parent; the visible label may sit below its button."""
    parents = {child: parent for parent in tree.iter() for child in parent}
    candidates = []
    for node in tree.iter("node"):
        if node.get("package") != PACKAGE:
            continue
        if label not in (node.get("text", ""), node.get("content-desc", "")):
            continue
        target = node
        while target is not None and target.get("package") == PACKAGE:
            if target.get("clickable") == "true" and target.get("enabled") == "true" and bounds(target):
                # A content description identifies the icon-button unambiguously.
                candidates.append((0 if node.get("content-desc") == label else 1, target))
                break
            target = parents.get(target)
    return min(candidates, key=lambda item: item[0])[1] if candidates else None


class Harness:
    def __init__(self, serial: str, output: Path, adb: str):
        self.serial, self.output, self.adb = serial, output, adb
        self.output.mkdir(parents=True, exist_ok=True)
        self.guard_passed = False
        self.pin_set = False
        self.pin_verified = False
        self.call_ids = {}
        self.call_transitions = []
        self.logcat_process = None
        self.logcat_stream = None
        self.stage = "preflight"
        self.record = {
            "started_at": utc_now(), "serial": serial, "package": PACKAGE,
            "status": "running", "tests": [], "observations": {},
            "call_state_source": "fresh dumpsys telecom CallsManager.mCalls only",
            "call_transitions": self.call_transitions,
            "limits": ["No physical-device or Motorola firmware test", "No real carrier call", "No call audio test"],
        }
        self.command_log = self.output / "commands.log"

    def adb_command(self, *args: str, check: bool = True, timeout: int = 25, binary: bool = False):
        command = [self.adb, "-s", self.serial, *args]
        with self.command_log.open("a", encoding="utf-8") as log:
            log.write(f"{utc_now()} [{self.stage}] {json.dumps(command)}\n")
        try:
            result = subprocess.run(command, capture_output=True, timeout=timeout)
        except (subprocess.TimeoutExpired, OSError) as error:
            raise CheckFailure(f"ADB command failed: {args}: {error}", "automation") from error
        if binary:
            output = result.stdout
        else:
            output = (result.stdout + result.stderr).decode("utf-8", errors="replace")
            with self.command_log.open("a", encoding="utf-8") as log:
                log.write(f"exit={result.returncode}\n{output}\n")
        if check and result.returncode:
            raise CheckFailure(f"ADB command {args} exited {result.returncode}: {str(output)[-1800:]}", "environment")
        return output

    def shell(self, *args: str, **kwargs) -> str:
        return self.adb_command("shell", *args, **kwargs)

    def emu(self, *args: str, check: bool = True) -> str:
        result = self.adb_command("emu", *args, check=check)
        if check and re.search(r"(?m)^KO\b", result):
            raise CheckFailure(f"Virtual modem command failed: {args}: {result}", "environment")
        return result

    def expect(self, description, probe, timeout=35, category="product_assertion"):
        deadline = time.monotonic() + timeout
        last_error = None
        while time.monotonic() < deadline:
            try:
                result = probe()
                if result:
                    return result
                last_error = None
            except CheckFailure as error:
                last_error = error
            time.sleep(0.75)
        if last_error:
            raise CheckFailure(f"{description}: {last_error}", last_error.category)
        raise CheckFailure(f"Timed out waiting for {description}", category)

    def observe(self, name: str, value):
        self.record["observations"][name] = value

    def passed(self, name: str):
        self.record["tests"].append({"name": name, "status": "passed", "at": utc_now()})
        print(f"PASS: {name}", flush=True)

    def live_calls(self) -> dict[str, dict[str, str]]:
        data = self.shell("dumpsys", "telecom")
        self.output.joinpath("last-telecom.txt").write_text(data, encoding="utf-8")
        return parse_live_calls(data)

    def validate_call_identity(self, call: dict[str, str], number: str):
        if (call["connection_service"] != TELEPHONY_SERVICE or call["voip"] != "false"
                or not matches_test_handle(call["handle"], number)):
            raise CheckFailure(f"Current Telecom call does not match synthetic cellular caller {number}: {call}", "environment")

    def record_call_state(self, number: str, state: str):
        call_id = self.call_ids[number]
        previous = next((item for item in reversed(self.call_transitions) if item["call_id"] == call_id), None)
        if previous is None or previous["state"] != state:
            self.call_transitions.append({"at": utc_now(), "number": number, "call_id": call_id, "state": state})

    def call_state(self, number: str) -> str:
        if number not in self.call_ids:
            raise CheckFailure("Cannot assert state before binding a fresh Telecom call ID", "automation")
        calls = self.live_calls()
        call_id = self.call_ids[number]
        if set(calls) - {call_id}:
            raise CheckFailure(f"Unexpected additional current Telecom calls: {sorted(calls)}", "environment")
        call = calls.get(call_id)
        if call is None:
            state = "REMOVED"
        else:
            self.validate_call_identity(call, number)
            state = call["state"]
        self.record_call_state(number, state)
        return state

    def assert_ongoing_notification(self, expected_pid: str):
        # NotificationShellCmd.list reads the active mNotificationsByKey map.
        # Check the exact user/package/id/tag/uid key, not historical dump text.
        package_listing = self.shell("cmd", "package", "list", "packages", "-U", PACKAGE)
        identities = re.findall(r"(?m)^package:" + re.escape(PACKAGE) + r" uid:(\d+)\s*$", package_listing)
        if len(identities) != 1:
            raise CheckFailure("Could not establish installed app UID for notification check", "automation")
        pattern = re.compile(r"0\|" + re.escape(PACKAGE) + r"\|1003\|s_call:[0-9a-f-]{36}\|" + identities[0])

        def present():
            if not expected_pid or self.shell("pidof", PACKAGE, check=False).strip() != expected_pid:
                raise CheckFailure("App process died or restarted after answering the call")
            listing = self.shell("cmd", "notification", "list")
            self.output.joinpath("04-answered-notification-keys.txt").write_text(listing)
            keys = [line.strip() for line in listing.splitlines() if pattern.fullmatch(line.strip())]
            return keys[0] if len(keys) == 1 else None

        key = self.expect("live app process and active ongoing call notification 1003", present, timeout=20)
        # ADB shell joins arguments into a remote shell command; key separators
        # must remain literal pipes rather than becoming a shell pipeline.
        detail = self.shell("cmd", "notification", "get", shlex.quote(key))
        self.output.joinpath("04-answered-notification.txt").write_text(detail)
        self.output.joinpath("04-answered-notifications.txt").write_text(self.shell("dumpsys", "notification", "--noredact"))
        self.observe("answered_ongoing_notification", {"key": key, "pid": expected_pid, "source": "cmd notification list/get active records"})

    def keyguard(self) -> dict[str, str]:
        state = parse_keyguard(self.shell("dumpsys", "window", "policy"))
        locked = parse_device_locked(self.shell("dumpsys", "trust"), user_id=0)
        state["credentialVerified"] = "true" if self.pin_verified else "false"
        state["deviceLocked"] = "unknown" if locked is None else str(locked).lower()
        return state

    def secure_locked(self, state: dict[str, str]) -> bool:
        # Android 17 no longer includes secure= in the window-policy dump. Require
        # independent credential proof plus the live TrustManager locked state.
        # A contradictory secure=false on releases that still dump it also fails.
        return (self.pin_set and self.pin_verified and state.get("showing") == "true"
                and state.get("deviceLocked") == "true" and state.get("secure") != "false")

    def wait_secure_locked(self, observation: str):
        # A busy framework can briefly return an empty trust dump after a call.
        # Retry fresh reads; never infer lock from missing data or relock it here.
        started = time.monotonic()
        def verified():
            state = self.keyguard()
            return state if self.secure_locked(state) else None
        state = self.expect("strict secure keyguard proof after call closure", verified, timeout=20)
        self.observe(observation, {"keyguard": state, "seconds_until_verified": round(time.monotonic() - started, 2)})

    def is_resumed(self, component: str) -> bool:
        data = self.shell("dumpsys", "activity", "activities")
        for line in data.splitlines():
            if re.search(r"(?:mResumedActivity|topResumedActivity|ResumedActivity|Resumed):?\s*[:=]", line) and component in line:
                return True
        # Some Android releases spell the top-resumed field differently. A focused
        # app window is independent visible-window evidence, not a stack-history hit.
        data = self.shell("dumpsys", "window", "windows")
        return any(component in line and "mCurrentFocus=" in line for line in data.splitlines())

    def dump_ui(self) -> tuple[ET.Element, str]:
        # DumpCommand waits for accessibility idle. Delete the old XML first so an
        # active call timer causing a timeout can never reuse stale incoming nodes.
        self.shell("rm", "-f", REMOTE_XML)
        result = self.shell("uiautomator", "dump", "--compressed", REMOTE_XML, check=False, timeout=18)
        if "ERROR" in result or "Exception" in result:
            raise CheckFailure(f"UI hierarchy was not fresh: {result.strip()}", "automation")
        xml = self.shell("cat", REMOTE_XML, check=False)
        try:
            start = xml.index("<?xml") if "<?xml" in xml else xml.index("<hierarchy")
            xml = xml[start:].strip()
            tree = ET.fromstring(xml)
        except (ValueError, ET.ParseError) as error:
            raise CheckFailure("uiautomator produced no fresh valid hierarchy", "automation") from error
        return tree, xml

    def wait_controls(self, *labels: str, timeout=45) -> tuple[ET.Element, str]:
        def probe():
            if not self.is_resumed(CALL):
                return None
            tree, xml = self.dump_ui()
            return (tree, xml) if all(control(tree, label) is not None for label in labels) else None
        return self.expect(f"visible, enabled app controls {labels}", probe, timeout=timeout)

    def tap(self, label: str, timeout=45):
        # Scroll only within a fresh, observed app scroll container. Never click an
        # assumed screen coordinate or launch CallActivity to make a test pass.
        for attempt in range(4):
            tree, xml = self.expect("fresh call hierarchy", self.dump_ui, timeout=timeout, category="automation")
            target = control(tree, label)
            if target is not None:
                rect = bounds(target)
                self.output.joinpath(f"{self.stage}-before-{label.lower().replace(' ', '-')}.xml").write_text(xml)
                self.shell("input", "tap", str((rect[0] + rect[2]) // 2), str((rect[1] + rect[3]) // 2))
                return
            if not self.is_resumed(CALL):
                raise CheckFailure(f"Call screen lost visibility before tapping {label}")
            scrolls = [node for node in tree.iter("node") if node.get("package") == PACKAGE and node.get("scrollable") == "true" and bounds(node)]
            if not scrolls or attempt == 3:
                break
            left, top, right, bottom = max((bounds(node) for node in scrolls), key=lambda rect: (rect[2]-rect[0])*(rect[3]-rect[1]))
            x = (left + right) // 2
            self.shell("input", "swipe", str(x), str(top + (bottom-top)*4//5), str(x), str(top + (bottom-top)//3), "300")
            time.sleep(0.5)
        raise CheckFailure(f"No visible enabled clickable '{label}' control in the call screen")

    def checkpoint(self, name: str, xml: str | None = None):
        if not self.guard_passed:
            return
        for suffix, args in (
            ("window-policy.txt", ("shell", "dumpsys", "window", "policy")),
            ("activities.txt", ("shell", "dumpsys", "activity", "activities")),
            ("power.txt", ("shell", "dumpsys", "power")),
            ("trust.txt", ("shell", "dumpsys", "trust")),
            ("lock-settings.txt", ("shell", "dumpsys", "lock_settings")),
            ("telecom.txt", ("shell", "dumpsys", "telecom")),
            ("gsm.txt", ("emu", "gsm", "list")),
        ):
            try:
                self.output.joinpath(f"{name}-{suffix}").write_text(self.adb_command(*args, check=False), encoding="utf-8")
            except CheckFailure as error:
                self.output.joinpath(f"{name}-{suffix}.error").write_text(str(error))
        try:
            png = self.adb_command("exec-out", "screencap", "-p", binary=True)
            if not png.startswith(b"\x89PNG\r\n\x1a\n"):
                raise CheckFailure("screencap did not return PNG data", "automation")
            self.output.joinpath(f"{name}.png").write_bytes(png)
        except CheckFailure as error:
            self.output.joinpath(f"{name}-screenshot.error").write_text(str(error))
        if xml:
            self.output.joinpath(f"{name}.xml").write_text(xml, encoding="utf-8")

    def prepare(self):
        if self.serial != "emulator-5554":
            raise CheckFailure("Refusing mutations: this harness requires the disposable emulator-5554", "environment")
        if self.shell("getprop", "ro.kernel.qemu").strip() != "1":
            raise CheckFailure("Refusing mutations: ro.kernel.qemu is not 1", "environment")
        self.guard_passed = True
        if self.shell("am", "get-current-user").strip() != "0":
            raise CheckFailure("Disposable emulator must be running owner user 0", "environment")
        self.observe("device", {name: self.shell("getprop", name).strip() for name in (
            "ro.build.version.release", "ro.build.version.sdk", "ro.build.fingerprint", "ro.product.model")})
        self.shell("logcat", "-c")
        # Stream from the start: a late snapshot alone can lose launch/call events
        # when a fresh system image fills its ring buffers with background noise.
        self.logcat_stream = self.output.joinpath("live-logcat.txt").open("wb")
        self.logcat_process = subprocess.Popen(
            [self.adb, "-s", self.serial, "logcat", "-v", "threadtime"],
            stdout=self.logcat_stream, stderr=subprocess.STDOUT,
        )
        if "package:" not in self.shell("pm", "path", PACKAGE, check=False):
            raise CheckFailure("Preview APK has not been installed", "environment")
        self.shell("settings", "put", "system", "screen_off_timeout", "600000")
        self.shell("settings", "put", "secure", "lock_screen_lock_after_timeout", "0")
        self.shell("settings", "put", "secure", "lockscreen.power_button_instantly_locks", "1")
        self.shell("input", "keyevent", "KEYCODE_WAKEUP")
        self.shell("wm", "dismiss-keyguard", check=False)
        self.emu("gsm", "voice", "home")
        self.observe("virtual_modem", self.emu("gsm", "status"))
        # Keep the simulated device away from the user's face; app proximity behavior
        # should not blank the active-call UI while the test is inspecting controls.
        self.emu("sensor", "set", "proximity", "5", check=False)
        self.shell("cmd", "role", "add-role-holder", "--user", "0", "android.app.role.DIALER", PACKAGE)
        self.expect("default phone role", lambda: PACKAGE in self.shell("cmd", "role", "get-role-holders", "--user", "0", "android.app.role.DIALER").split(), category="environment")
        # The role can already grant restricted call-log permission. Capture redundant
        # grant errors, but readiness is verified below through actual package state.
        permissions = ("CALL_PHONE", "READ_PHONE_STATE", "READ_CONTACTS", "READ_CALL_LOG", "POST_NOTIFICATIONS")
        for permission in permissions:
            self.shell("pm", "grant", PACKAGE, "android.permission." + permission, check=False)
        package = self.shell("dumpsys", "package", PACKAGE)
        self.output.joinpath("package-permissions.txt").write_text(package)
        for permission in ("CALL_PHONE", "READ_PHONE_STATE", "POST_NOTIFICATIONS"):
            if not re.search(r"android\.permission\." + permission + r":\s*granted=true", package):
                raise CheckFailure(f"Required permission {permission} is not granted on emulator", "environment")
        self.shell("cmd", "appops", "set", PACKAGE, "USE_FULL_SCREEN_INTENT", "allow")
        op = self.shell("cmd", "appops", "get", PACKAGE, "USE_FULL_SCREEN_INTENT")
        if not re.search(r"USE_FULL_SCREEN_INTENT:\s*allow", op):
            raise CheckFailure("Full-screen intent app-op is not allowed on emulator", "environment")
        self.shell("am", "start", "-W", "-n", MAIN)
        self.expect("main app activity", lambda: self.is_resumed(MAIN))
        tree, xml = self.expect("main screen hierarchy", self.dump_ui, category="automation")
        texts = {node.get("text") for node in tree.iter("node") if node.get("package") == PACKAGE}
        if not {"Recents", "Contacts", "Keypad", "Favorites"}.issubset(texts):
            raise CheckFailure("Main app tabs were not visible after launch")
        if control(tree, "Settings") is None:
            raise CheckFailure("Main app did not expose the clickable Settings gear")
        if "Unable to load" in texts:
            raise CheckFailure("Main app displayed a data-loading error despite granted permissions")
        self.checkpoint("01-main", xml)
        self.passed("app_launch_and_default_dialer_setup")
        result = self.shell("locksettings", "set-pin", "--user", "0", TEST_PIN)
        if "Pin set" not in result:
            raise CheckFailure(f"Could not establish fresh emulator test PIN: {result}", "environment")
        self.pin_set = True
        # This is setup-only verification. Do not authenticate during either call.
        # AOSP rejects a nonempty --old credential when the user has no secure lock;
        # verify never calls keyguard dismissal. Fresh live locked state is checked
        # independently before, during, and after each call through dumpsys trust.
        verified = self.shell("locksettings", "verify", "--old", TEST_PIN, "--user", "0")
        self.output.joinpath("pin-credential-verification.txt").write_text(verified)
        if "Lock credential verified successfully" not in verified:
            raise CheckFailure("Emulator test PIN was not independently verified", "environment")
        self.pin_verified = True
        self.observe("credential_verification", {"user_id": 0, "verified": True, "method": "locksettings verify with nonempty test PIN during setup"})

    def sleep_locked(self, name: str):
        self.shell("input", "keyevent", "KEYCODE_SLEEP")
        def locked():
            state = self.keyguard()
            power = self.shell("dumpsys", "power")
            asleep = bool(re.search(r"\bmWakefulness=(?:Asleep|Dozing)\b", power))
            return state if self.secure_locked(state) and asleep else None
        state = self.expect("secure keyguard showing with screen asleep", locked, category="environment")
        self.observe(name, state)
        self.checkpoint(name)

    def incoming(self, number: str, name: str):
        self.expect("empty current Telecom call list before injection", lambda: not self.live_calls(), category="environment")
        started = time.monotonic()
        self.emu("gsm", "call", number)
        def fresh_ringing_call():
            calls = self.live_calls()
            if not calls:
                return None
            if len(calls) != 1:
                raise CheckFailure("Expected exactly one current synthetic Telecom call", "environment")
            call = next(iter(calls.values()))
            self.validate_call_identity(call, number)
            if call["id"] in self.call_ids.values():
                raise CheckFailure("Telecom reused a previous test call ID", "environment")
            return call if call["state"] == "RINGING" else None
        call = self.expect("fresh synthetic call RINGING in Telecom", fresh_ringing_call, category="environment")
        self.call_ids[number] = call["id"]
        self.record_call_state(number, "RINGING")
        self.expect("CallActivity becoming visible from the incoming event", lambda: self.is_resumed(CALL))
        tree, xml = self.wait_controls("Answer", "Decline")
        # The correct caller and controls must belong to this app, not the preloaded
        # dialer's UI. No direct activity launch is used for either incoming case.
        observed_numbers = [re.sub(r"\D", "", node.get("text", "")) for node in tree.iter("node") if node.get("package") == PACKAGE]
        if number not in observed_numbers:
            raise CheckFailure(f"Incoming UI did not display the expected virtual caller {number}")
        locked = self.keyguard()
        if not self.secure_locked(locked):
            raise CheckFailure("Incoming call screen unexpectedly removed the secure keyguard")
        power = self.shell("dumpsys", "power")
        if not re.search(r"\bmWakefulness=Awake\b", power):
            raise CheckFailure("Incoming call activity did not wake the emulator screen")
        if self.call_state(number) != "RINGING":
            raise CheckFailure("The bound incoming Telecom call stopped ringing before any app action")
        self.observe(name, {"number": number, "telecom_call_id": call["id"], "telecom_handle": call["handle"], "seconds_until_controls": round(time.monotonic()-started, 2), "keyguard": locked})
        self.checkpoint(name, xml)

    def run_cases(self):
        self.stage = "locked-answer"
        self.shell("input", "keyevent", "KEYCODE_HOME")
        self.sleep_locked("02-before-locked-call")
        self.incoming(NUMBERS[0], "03-locked-incoming")
        self.passed("locked_incoming_wakes_screen_and_shows_correct_controls")
        answer_pid = self.shell("pidof", PACKAGE, check=False).strip()
        self.tap("Answer")
        self.expect("Answer making the same Telecom call ACTIVE", lambda: self.call_state(NUMBERS[0]) == "ACTIVE")
        self.assert_ongoing_notification(answer_pid)
        self.checkpoint("04-answered-call")
        self.passed("answer_button_connects_virtual_call")
        self.passed("answered_call_keeps_app_alive_and_posts_ongoing_notification")
        self.tap("End call")
        self.expect("End call removing the same Telecom call", lambda: self.call_state(NUMBERS[0]) == "REMOVED")
        self.expect("call screen closing after hang-up", lambda: not self.is_resumed(CALL))
        self.wait_secure_locked("after_end_keyguard")
        self.checkpoint("05-ended-call")
        self.passed("end_call_button_disconnects_and_preserves_keyguard")

        self.stage = "cold-decline"
        self.shell("input", "keyevent", "KEYCODE_HOME")
        def process_gone():
            self.shell("am", "kill", PACKAGE)
            return not self.shell("pidof", PACKAGE, check=False).strip()
        self.expect("background process death without force-stop", process_gone, timeout=40, category="environment")
        self.observe("cold_process", {"pid_before_incoming": None, "method": "am kill; never force-stop"})
        self.sleep_locked("06-before-cold-call")
        self.incoming(NUMBERS[1], "07-cold-incoming")
        pid = self.shell("pidof", PACKAGE, check=False).strip()
        if not pid:
            raise CheckFailure("No app process exists after cold-start call presentation")
        self.observe("cold_process_pid_after_incoming", pid)
        self.passed("cold_background_incoming_restarts_app_and_shows_controls")
        self.tap("Decline")
        self.expect("Decline removing the same Telecom incoming call", lambda: self.call_state(NUMBERS[1]) == "REMOVED")
        self.expect("call screen closing after rejection", lambda: not self.is_resumed(CALL))
        self.wait_secure_locked("after_decline_keyguard")
        self.checkpoint("08-declined-call")
        self.passed("decline_button_rejects_virtual_call_and_preserves_keyguard")
        crash_log = self.shell("logcat", "-b", "crash", "-d", check=False)
        self.output.joinpath("crash-buffer.txt").write_text(crash_log)
        if re.search(r"Process:\s*" + re.escape(PACKAGE) + r"(?:,|\s|$)", crash_log):
            raise CheckFailure("The app emitted an Android crash during the emulator scenarios")

    def finish(self):
        if self.guard_passed:
            self.checkpoint("99-final")
            for suffix, args in (
                ("logcat.txt", ("logcat", "-d", "-v", "threadtime")),
                ("telecom.txt", ("dumpsys", "telecom")),
                ("notifications.txt", ("dumpsys", "notification", "--noredact")),
                ("package-final.txt", ("dumpsys", "package", PACKAGE)),
            ):
                try:
                    self.output.joinpath(suffix).write_text(self.shell(*args, check=False), encoding="utf-8")
                except CheckFailure as error:
                    self.output.joinpath(suffix + ".error").write_text(str(error))
            cleanup_errors = []
            for number in NUMBERS:
                try:
                    self.emu("gsm", "cancel", number, check=False)
                except CheckFailure as error:
                    cleanup_errors.append(str(error))
            if self.pin_set:
                try:
                    self.shell("locksettings", "clear", "--old", TEST_PIN, "--user", "0")
                except CheckFailure as error:
                    cleanup_errors.append(str(error))
            self.record["cleanup_errors"] = cleanup_errors
        if self.logcat_process is not None:
            self.logcat_process.terminate()
            try:
                self.logcat_process.wait(timeout=5)
            except subprocess.TimeoutExpired:
                self.logcat_process.kill()
                self.logcat_process.wait(timeout=5)
        if self.logcat_stream is not None:
            self.logcat_stream.close()
        self.record["finished_at"] = utc_now()
        self.output.joinpath("summary.json").write_text(json.dumps(self.record, indent=2) + "\n", encoding="utf-8")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", default="emulator-5554")
    parser.add_argument("--output", type=Path, default=Path("qa-results"))
    parser.add_argument("--adb", default="adb")
    args = parser.parse_args()
    harness = Harness(args.serial, args.output, args.adb)
    result = 1
    try:
        harness.prepare()
        harness.run_cases()
        harness.record["status"] = "passed"
        result = 0
    except CheckFailure as error:
        harness.record.update(status="failed", failure_stage=harness.stage, failure_category=error.category, failure=str(error))
        print(f"FAIL [{error.category}] {harness.stage}: {error}", file=sys.stderr, flush=True)
    except Exception as error:
        harness.record.update(status="failed", failure_stage=harness.stage, failure_category="automation", failure=str(error))
        harness.output.joinpath("harness-exception.txt").write_text(traceback.format_exc())
        print(f"FAIL [automation] {harness.stage}: {error}", file=sys.stderr, flush=True)
    finally:
        harness.finish()
    print(json.dumps(harness.record, indent=2), flush=True)
    return result


if __name__ == "__main__":
    sys.exit(main())
