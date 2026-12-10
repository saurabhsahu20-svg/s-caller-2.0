#!/usr/bin/env python3
"""Exercise real Telecom calls on a disposable Android emulator only.

The installed preview APK is never replaced by a test double. Incoming events use
the emulator's virtual modem; UI actions must change the live Telecom call state. This
does not place real telephone calls, and it cannot validate audio or OEM firmware.
"""

from __future__ import annotations

import argparse
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import pwd
import re
import select
import shlex
import shutil
import signal
import socket
import subprocess
import sys
import time
import traceback
import xml.etree.ElementTree as ET


PACKAGE = "com.scaller.premium.preview"
MAIN = PACKAGE + "/com.scaller.premium.MainActivity"
CALL = PACKAGE + "/com.scaller.premium.CallActivity"
NUMBERS = ("15551230001", "15551230002", "15551230003", "15551230004")
OUTGOING_NUMBER = "15551230005"
SPEED_DIAL_NUMBER = "15551230006"
SPEED_DIAL_NAME = "SpeedDialFixture"
TEST_PIN = "246810"
REMOTE_XML = "/sdcard/scaller-smoke-window.xml"
TELEPHONY_SERVICE = "com.android.phone/com.android.services.telephony.TelephonyConnectionService"
# Telecom assigns TC@ IDs to ordinary calls; a connection-service conference
# may retain a canonical UUID, as observed in the real API37 conference dump.
TELECOM_CALL_ID = r"(?:TC@[0-9]+|[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})"


class CheckFailure(RuntimeError):
    def __init__(self, message: str, category: str = "product_assertion"):
        super().__init__(message)
        self.category = category


def utc_now() -> str:
    return datetime.now(timezone.utc).isoformat()


def parse_modem_host_port(text: str) -> int:
    """Read the host REM0 listener, never the separate guest/RIL modem port."""
    values = re.findall(r"(?m)^[^\r\n]*\bstarted modem simulator host server at port:\s*([^\s]+)\s*$", text)
    if not values or len(set(values)) != 1 or not re.fullmatch(r"[0-9]{1,5}", values[0]):
        raise CheckFailure("Emulator log has no unique valid modem HOST server port; boot this emulator with -verbose", "environment")
    port = int(values[0])
    if not 1024 <= port <= 65535:
        raise CheckFailure("Emulator modem HOST port is outside the permitted unprivileged TCP range", "environment")
    return port


def modem_trace_ports(text: str) -> tuple[int, int]:
    """Only the current emulator's observed HOST and loopback guest/RIL ports."""
    host = parse_modem_host_port(text)
    guests = set(re.findall(r'\bsocket,port=([0-9]{1,5}),host=(?:::1|127\.0\.0\.1),'
                            r'nowait,nodelay,reconnect=10,(?:ipv6,)?id=modem\b', text))
    if len(guests) != 1:
        raise CheckFailure("No unique loopback modem guest port in emulator startup log", "environment")
    guest = int(guests.pop())
    if not 1024 <= guest <= 65535 or guest == host:
        raise CheckFailure("Invalid or overlapping modem trace ports", "environment")
    return host, guest


def remote_call_packet(number: str, state: int, *, handshake: bool = False) -> bytes:
    """Only create a synthetic incoming call or explicitly clear it in teardown.

    The AOSP host protocol uses five fields. State 4 creates an inbound session;
    state 6 removes it. Answer, hold, swap and merge must come from the real app.
    """
    if number not in NUMBERS or type(state) is not int or state not in (4, 6):
        raise CheckFailure("Refusing an unapproved remote modem number or state", "automation")
    if handshake and state != 4:
        raise CheckFailure("REM0 handshake is only permitted for a new incoming session", "automation")
    prefix = "REM0" if handshake else ""
    return f'{prefix}AT+REMOTECALL={state},0,0,"{number}",129\r'.encode("ascii")


class RemoteModemCall:
    """Own one host-side modem session without using its replies as a state oracle.

    qemu's host listener is IPv6 loopback first, with an IPv4 loopback fallback.
    Its console gsm-call wrapper keeps only one socket, so the second concurrent
    synthetic call needs its own REM0 client. Keep that socket until final evidence
    is collected; EOF alone does not remove a modem call, so cleanup sends state 6.
    """
    def __init__(self, number: str, port: int, report):
        remote_call_packet(number, 4)
        if type(port) is not int or not 1024 <= port <= 65535:
            raise CheckFailure("Refusing an invalid modem HOST port", "automation")
        self.number, self.port, self.report = number, port, report
        self.connection = None
        self.peer_closed = False

    def event(self, kind: str, **details):
        self.report({"at": utc_now(), "number": self.number, "event": kind, **details})

    def start(self):
        if self.connection is not None:
            raise CheckFailure("Remote modem session was already started", "automation")
        errors = []
        for family, host in ((socket.AF_INET6, "::1"), (socket.AF_INET, "127.0.0.1")):
            connection = None
            try:
                connection = socket.socket(family, socket.SOCK_STREAM)
                connection.settimeout(3.0)
                connection.connect((host, self.port))
            except OSError as error:
                errors.append(f"{host}: {error}")
                if connection is not None:
                    connection.close()
                continue
            self.connection = connection
            self.event("connected", host=host, port=self.port)
            try:
                connection.sendall(remote_call_packet(self.number, 4, handshake=True))
            except OSError as error:
                # Keep the owned socket for explicit cleanup after diagnostics.
                raise CheckFailure(f"Synthetic remote incoming injection failed: {error}", "environment") from error
            self.event("incoming_state4_sent")
            return
        raise CheckFailure("Cannot reach this emulator's modem HOST loopback listener: " + "; ".join(errors), "environment")

    def read_pending(self):
        if self.connection is None or self.peer_closed:
            return
        # Responses are diagnostics only. Limit both time and bytes, and never
        # wait for an OK: HandleRemoteCall does not acknowledge initial creation.
        for _ in range(16):
            try:
                if not select.select([self.connection], [], [], 0)[0]:
                    return
                data = self.connection.recv(4096)
            except OSError as error:
                self.event("read_error", detail=str(error))
                return
            if not data:
                self.peer_closed = True
                self.event("peer_closed")
                return
            self.event("received", data=data.decode("ascii", errors="replace"))

    def cleanup(self):
        if self.connection is None:
            return
        try:
            self.connection.sendall(remote_call_packet(self.number, 6))
            self.event("cleanup_state6_sent")
        except OSError as error:
            self.event("cleanup_send_error", detail=str(error), peer_already_closed=self.peer_closed)
            if not self.peer_closed:
                raise CheckFailure(f"Remote modem cleanup failed for {self.number}: {error}", "environment") from error
        finally:
            self.connection.close()
            self.connection = None
            self.event("socket_closed")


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
            "id": re.search(r"^\[Call id=(" + TELECOM_CALL_ID + r"),", entry),
            "state": re.search(r", state=([A-Z_]+),", entry),
            "connection_service": re.search(r", tpac=(ComponentInfo\{[^}]+\}|null),", entry),
            "handle": re.search(r", handle=([^,]+),", entry),
            "voip": re.search(r"\], voip=(true|false)$", entry),
            "children": re.search(r", childs\((\d+)\),", entry),
            "has_parent": re.search(r", has_parent\((true|false)\),", entry),
            "capabilities": re.search(r", cap=\[([^\]]*)\],", entry),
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


def visible_exact_number(tree: ET.Element, number: str) -> bool:
    """Require the whole number on an app-owned view, never a redacted suffix.

    The call screen renders the current Call.Details handle, independently of the
    keypad draft. This corroborates the full destination when dumpsys masks it.
    """
    for node in tree.iter("node"):
        if node.get("package") != PACKAGE or bounds(node) is None:
            continue
        value = node.get("text", "").strip()
        if re.fullmatch(r"\+?[0-9 ()\-.\u00a0\u202f]+", value):
            if re.sub(r"[+ ()\-.\u00a0\u202f]", "", value) == number:
                return True
    return False


def parse_proximity_power_state(text: str) -> dict[str, bool]:
    """Use current power state and live wake locks, never a historical tag match."""
    proximity = re.findall(r"(?m)^\s*mProximityPositive=(true|false)\s*$", text)
    locks = re.search(r"(?m)^Wake Locks: size=\d+\s*\n(?P<locks>(?:[ \t]+[^\n]*\n|\n)*)", text)
    if len(proximity) != 1 or locks is None:
        raise CheckFailure("No unambiguous current proximity/wake-lock power state", "automation")
    held = any(re.search(r"\bPROXIMITY_SCREEN_OFF_WAKE_LOCK\b[^\n]*'SCaller:InCallProximity'\s+ACQ=", line)
               for line in locks.group("locks").splitlines())
    return {"near": proximity[0] == "true", "app_proximity_lock_held": held}


def visible_app_text(tree: ET.Element, text: str) -> bool:
    return any(node.get("package") == PACKAGE and node.get("text") == text and bounds(node)
               for node in tree.iter("node"))


def labelled_text_field(tree: ET.Element, label: str) -> ET.Element:
    """Resolve one app field by its actual label, never an arbitrary text box."""
    fields = [node for node in tree.iter("node") if node.get("package") == PACKAGE
              and node.get("class") == "android.widget.EditText" and node.get("enabled") == "true"
              and bounds(node) and (node.get("hint") == label or any(
                  child.get("package") == PACKAGE and child.get("text") == label
                  for child in node.iter("node") if child is not node))]
    if len(fields) != 1:
        raise CheckFailure(f"No unique visible app text field labelled {label!r}", "automation")
    return fields[0]


def bounds(node: ET.Element) -> tuple[int, int, int, int] | None:
    match = re.fullmatch(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", node.get("bounds", ""))
    if not match:
        return None
    rect = tuple(int(value) for value in match.groups())
    return rect if rect[2] > rect[0] and rect[3] > rect[1] else None


SLIDER_ACTIONS = {
    "Answer": "Slide right to answer",
    "Hold & answer": "Slide right to hold and answer",
    "Decline": "Slide left to decline",
}


def incoming_slider(tree: ET.Element, action: str) -> ET.Element | None:
    """A visible, enabled physical slider and its matching available direction.

    The track deliberately has no tap action. Requiring the direction's own
    availability avoids treating a disabled waiting-answer hint as an action.
    """
    description = SLIDER_ACTIONS.get(action)
    if description is None:
        return None
    nodes = [node for node in tree.iter("node") if node.get("package") == PACKAGE
             and node.get("enabled") == "true" and bounds(node)]
    tracks = [node for node in nodes if node.get("content-desc") == "Incoming call slider"]
    directions = [node for node in nodes if node.get("content-desc") == description]
    return tracks[0] if len(tracks) == 1 and len(directions) == 1 else None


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
            # A disabled nested button must never resolve to its outer Edit card.
            if target.get("enabled") == "false":
                break
            if target.get("clickable") == "true" and target.get("enabled") == "true" and bounds(target):
                # A content description identifies the icon-button unambiguously.
                candidates.append((0 if node.get("content-desc") == label else 1, target))
                break
            target = parents.get(target)
    return min(candidates, key=lambda item: item[0])[1] if candidates else None


def main_keypad_visible(tree: ET.Element) -> bool:
    """Recognize the complete selected keypad even when its tab is not clickable."""
    parents = {child: parent for parent in tree.iter() for child in parent}
    selected_tabs = set()
    for node in tree.iter("node"):
        if node.get("package") != PACKAGE or "Keypad" not in (node.get("text"), node.get("content-desc")):
            continue
        target = node
        while target is not None and target.get("package") == PACKAGE:
            if target.get("selected") == "true" and target.get("enabled") == "true" and bounds(target):
                selected_tabs.add(target)
                break
            target = parents.get(target)
    if len(selected_tabs) != 1:
        return False
    displays = [n for n in tree.iter("node") if n.get("package") == PACKAGE
                and n.get("content-desc") == "Phone number" and bounds(n)]
    if len(displays) != 1 or control(tree, "Phone number") is None:
        return False
    keys = ("1", "2 ABC", "3 DEF", "4 GHI", "5 JKL", "6 MNO", "7 PQRS", "8 TUV",
            "9 WXYZ", "Star", "Zero, hold for plus", "Hash")
    return all(control(tree, label) is not None for label in keys)


class Harness:
    def __init__(self, serial: str, output: Path, adb: str):
        self.serial, self.output, self.adb = serial, output, adb
        self.output.mkdir(parents=True, exist_ok=True)
        self.guard_passed = False
        self.pin_set = False
        self.pin_verified = False
        self.speed_dial_fixture_owned = False
        self.call_ids = {}
        self.call_transitions = []
        self.remote_calls = {}
        self.remote_events = []
        self.logcat_process = None
        self.logcat_stream = None
        self.modem_trace_process = None
        self.modem_trace_stream = None
        self.stage = "preflight"
        self.record = {
            "started_at": utc_now(), "serial": serial, "package": PACKAGE,
            "status": "running", "tests": [], "observations": {},
            "call_state_source": "fresh dumpsys telecom CallsManager.mCalls only",
            "call_transitions": self.call_transitions,
            "remote_modem_events": self.remote_events,
            "limits": ["No physical-device or Motorola firmware test", "No real carrier call", "No call audio test"],
        }
        self.command_log = self.output / "commands.log"

    def start_optional_modem_trace(self):
        # Passive diagnostics only: no dependency installation, socket connection,
        # state command, or alternative success oracle. Never changes test gates.
        trace = {"status": "unavailable", "at": utc_now(), "packet_limit": 4096, "snaplen": 2048}
        self.record["modem_wire_trace"] = trace
        try:
            if not self.guard_passed:
                raise RuntimeError("Disposable-emulator guard has not passed")
            executable = shutil.which("tcpdump")
            if not executable:
                raise RuntimeError("tcpdump is not installed; existing diagnostics remain active")
            ports = modem_trace_ports(self.output.joinpath("emulator.log").read_text(encoding="utf-8", errors="replace"))
            prefix = []
            if os.geteuid() != 0:
                sudo = shutil.which("sudo")
                if not sudo:
                    raise RuntimeError("No noninteractive capture privilege helper is available")
                prefix = [sudo, "-n"]
            capture_filter = f"tcp and (port {ports[0]} or port {ports[1]})"
            command = prefix + [executable, "-i", "lo", "-n", "-U", "-s", "2048", "-c", "4096",
                "-Z", pwd.getpwuid(os.getuid()).pw_name,
                "-w", str(self.output.joinpath("modem-wire.pcap").resolve()), capture_filter]
            self.modem_trace_stream = self.output.joinpath("modem-wire-capture.txt").open("wb")
            self.modem_trace_process = subprocess.Popen(command, stdout=subprocess.DEVNULL,
                stderr=self.modem_trace_stream, start_new_session=True)
            trace.update(status="started", ports=list(ports), interface="lo", command=command,
                         source="this run's emulator.log", max_packet_bytes=4096 * (2048 + 16) + 24)
        except (OSError, RuntimeError, ValueError) as error:
            trace["reason"] = str(error)

    def stop_optional_modem_trace(self):
        trace = self.record.get("modem_wire_trace", {})
        try:
            process = self.modem_trace_process
            if process is not None:
                if process.poll() is None:
                    os.killpg(process.pid, signal.SIGINT)
                try:
                    process.wait(timeout=3)
                except subprocess.TimeoutExpired:
                    os.killpg(process.pid, signal.SIGKILL)
                    process.wait(timeout=3)
                trace.update(status="captured" if process.returncode == 0 else "unavailable",
                             exit_code=process.returncode, finished_at=utc_now())
        except (OSError, subprocess.SubprocessError) as error:
            trace.update(status="unavailable", stop_error=str(error))
        finally:
            if self.modem_trace_stream is not None:
                self.modem_trace_stream.close()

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

    def not_exercised(self, name: str, reason: str, evidence):
        self.record["tests"].append({"name": name, "status": "not_exercised", "reason": reason,
                                     "evidence": evidence, "at": utc_now()})
        print(f"NOT EXERCISED: {name}: {reason}", flush=True)

    def live_calls(self) -> dict[str, dict[str, str]]:
        for session in self.remote_calls.values():
            session.read_pending()
        data = self.shell("dumpsys", "telecom")
        self.output.joinpath("last-telecom.txt").write_text(data, encoding="utf-8")
        return parse_live_calls(data)

    def incoming_second_remote(self, number: str):
        if not self.guard_passed or number != NUMBERS[3] or self.remote_calls:
            raise CheckFailure("Remote injection is restricted to the second synthetic call on the guarded emulator", "automation")
        try:
            port = parse_modem_host_port(self.output.joinpath("emulator.log").read_text(encoding="utf-8", errors="replace"))
        except OSError as error:
            raise CheckFailure(f"Cannot read this emulator's startup log for its modem HOST port: {error}", "environment") from error
        self.observe("second_call_transport", {"kind": "modem_host_remote_session", "port": port,
                     "source": "this run's emulator.log", "state_oracle": "unchanged fresh Telecom mCalls assertions"})
        session = RemoteModemCall(number, port, self.remote_events.append)
        # Own the connection even if sending fails, so finish captures evidence
        # before clearing this synthetic call and closing its socket.
        self.remote_calls[number] = session
        session.start()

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

    def multi_calls(self, numbers: tuple[str, ...], allow_conference: bool = False):
        calls = self.live_calls()
        known = {self.call_ids[number] for number in numbers}
        for number in numbers:
            call = calls.get(self.call_ids[number])
            if call is not None:
                self.validate_call_identity(call, number)
            self.record_call_state(number, call["state"] if call else "REMOVED")
        for call_id in set(calls) - known:
            call = calls[call_id]
            if not (allow_conference and int(call["children"]) > 0 and call["has_parent"] == "false"
                    and call["voip"] == "false"
                    and call["connection_service"] in (TELEPHONY_SERVICE, "null")):
                raise CheckFailure(f"Unexpected call in the multi-call scenario: {call}")
        return calls

    def expect_pair(self, first: str, second: str, first_state: str, second_state: str):
        def correct_states():
            calls = self.multi_calls((first, second))
            states = [calls.get(self.call_ids[number], {}).get("state", "REMOVED") for number in (first, second)]
            return calls if states == [first_state, second_state] else None
        return self.expect(f"same two Telecom IDs in {first_state}/{second_state}", correct_states)

    def optional_control(self, label: str):
        """Inspect fresh visible controls across the app's actual scroll container.

        Only a genuinely absent/disabled control returns None. Automation errors,
        process crashes, and losing the call activity must still fail the test.
        """
        for attempt in range(4):
            if not self.is_resumed(CALL):
                raise CheckFailure(f"Call screen disappeared while inspecting {label}")
            tree, xml = self.expect("fresh multi-call hierarchy", self.dump_ui, category="automation")
            self.output.joinpath("multi-call-control-check.xml").write_text(xml)
            if control(tree, label) is not None:
                return tree, xml
            scrolls = [bounds(node) for node in tree.iter("node") if node.get("package") == PACKAGE
                       and node.get("scrollable") == "true" and bounds(node)]
            if not scrolls or attempt == 3:
                return None
            left, top, right, bottom = max(scrolls, key=lambda rect: (rect[2]-rect[0])*(rect[3]-rect[1]))
            x = (left + right) // 2
            self.shell("input", "swipe", str(x), str(top + (bottom-top)*4//5), str(x), str(top + (bottom-top)//3), "300")
            time.sleep(0.5)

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
            return (tree, xml) if all(
                (incoming_slider(tree, label) if label in SLIDER_ACTIONS else control(tree, label)) is not None
                for label in labels) else None
        return self.expect(f"visible, enabled app controls {labels}", probe, timeout=timeout)

    def slide_incoming(self, action: str, timeout=45):
        if action not in SLIDER_ACTIONS:
            raise CheckFailure("Unrecognized incoming slider action", "automation")
        tree, xml = self.wait_controls(action, timeout=timeout)
        target = incoming_slider(tree, action)
        rect = bounds(target)
        left, top, right, bottom = rect
        x = (left + right) // 2
        y = (top + bottom) // 2
        end_x = left + (right-left) * (5 if action == "Decline" else 95) // 100
        self.output.joinpath(f"{self.stage}-before-slide-{action.lower().replace(' ', '-')}.xml").write_text(xml)
        self.observe(f"{self.stage}_incoming_slide_{action.lower().replace(' ', '-')}", {"action": action, "bounds": list(rect),
                     "start": [x, y], "end": [end_x, y], "duration_ms": 500})
        self.shell("input", "swipe", str(x), str(y), str(end_x), str(y), "500")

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

    def tap_main(self, label: str, *, scroll: bool = False):
        """Use a fresh main-screen control; never type through a shell call intent."""
        if not self.is_resumed(MAIN):
            raise CheckFailure(f"Main screen lost visibility before tapping {label}")
        for attempt in range(4 if scroll else 1):
            tree, xml = self.expect("fresh main hierarchy", self.dump_ui, category="automation")
            target = control(tree, label)
            if target is not None:
                rect = bounds(target)
                self.output.joinpath(f"{self.stage}-before-{label.strip().lower().replace(' ', '-')}.xml").write_text(xml)
                self.shell("input", "tap", str((rect[0] + rect[2]) // 2), str((rect[1] + rect[3]) // 2))
                return
            scrolls = [bounds(node) for node in tree.iter("node") if node.get("package") == PACKAGE
                       and node.get("scrollable") == "true" and bounds(node)]
            if not scroll or not scrolls or attempt == 3:
                break
            left, top, right, bottom = max(scrolls, key=lambda r: (r[2]-r[0])*(r[3]-r[1]))
            x = (left + right) // 2
            self.shell("input", "swipe", str(x), str(top + (bottom-top)*4//5), str(x), str(top + (bottom-top)//3), "300")
        raise CheckFailure(f"No visible enabled '{label}' control on the main screen")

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
        self.start_optional_modem_trace()
        self.observe("device", {name: self.shell("getprop", name).strip() for name in (
            "ro.build.version.release", "ro.build.version.sdk", "ro.build.fingerprint", "ro.product.model")})
        self.shell("logcat", "-b", "main", "-b", "system", "-b", "crash", "-b", "radio", "-c")
        # Stream from the start: a late snapshot alone can lose launch/call events
        # when a fresh system image fills its ring buffers with background noise.
        self.logcat_stream = self.output.joinpath("live-logcat.txt").open("wb")
        self.logcat_process = subprocess.Popen(
            [self.adb, "-s", self.serial, "logcat", "-b", "main", "-b", "system", "-b", "crash", "-b", "radio", "-v", "threadtime"],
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
        # Exercise real outgoing placement while the freshly prepared emulator is
        # unlocked. Existing secure-keyguard scenarios below keep their own gates.
        self.run_outgoing_call_case()
        self.run_speed_dial_call_case()
        self.stage = "preflight"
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

    def require_outgoing_emulator(self):
        if not self.guard_passed or self.serial != "emulator-5554":
            raise CheckFailure("Outgoing fixture requires the guarded disposable emulator", "environment")
        if (self.shell("getprop", "ro.kernel.qemu").strip() != "1"
                or self.shell("am", "get-current-user").strip() != "0"):
            raise CheckFailure("Outgoing fixture is restricted to emulator owner user 0", "environment")

    def run_outgoing_call_case(self):
        self.require_outgoing_emulator()
        self.stage = "outgoing-keypad"
        self.expect("empty Telecom call list before keypad dialing", lambda: not self.live_calls(), category="environment")
        self.observe("outgoing_fixture", {
            "number": OUTGOING_NUMBER,
            "entry": "observed main keypad keys followed by the green Call button",
            "injection": "none; the virtual modem handles the app's normal outgoing request",
            "identity": "fresh cellular Telecom call plus full Call.Details number on CallActivity",
        })
        self.empty_main_keypad()
        key_labels = {"0": "Zero, hold for plus", "1": "1", "2": "2 ABC", "3": "3 DEF",
                      "4": "4 GHI", "5": "5 JKL", "6": "6 MNO", "7": "7 PQRS", "8": "8 TUV", "9": "9 WXYZ"}
        for index, digit in enumerate(OUTGOING_NUMBER):
            self.tap_main(key_labels[digit])
            if index == 0:
                def first_digit():
                    tree, xml = self.dump_ui()
                    card = control(tree, "Phone number")
                    return xml if card is not None and visible_app_text(card, "1") else None
                xml = self.expect("first 1 visible in the dialed-number display", first_digit)
                self.output.joinpath("outgoing-first-digit.xml").write_text(xml)
        tree, xml = self.expect("fresh entered-number hierarchy", self.dump_ui, category="automation")
        if not visible_exact_number(tree, OUTGOING_NUMBER):
            raise CheckFailure("Keypad did not retain the exact synthetic number entered through its keys")
        self.checkpoint("01a-keypad-before-outgoing", xml)
        if self.live_calls():
            raise CheckFailure("Number entry created a call before the green Call button was tapped")
        self.tap_main("Call")
        self.verify_outgoing_call(OUTGOING_NUMBER, "Keypad Call", "outgoing", "01b-outgoing-call", "01c-outgoing-ended")
        self.passed("keypad_call_places_exact_outgoing_virtual_call_and_ends_it")

    def verify_outgoing_call(self, number: str, entry: str, prefix: str, live_checkpoint: str, ended_checkpoint: str):
        if number not in (OUTGOING_NUMBER, SPEED_DIAL_NUMBER):
            raise CheckFailure("Refusing an unapproved outgoing fixture number", "automation")
        first_call_id = None
        changed_call_id = False
        def fresh_outgoing_call():
            nonlocal first_call_id, changed_call_id
            calls = self.live_calls()
            if not calls:
                return None
            if len(calls) != 1:
                changed_call_id = True
                raise CheckFailure(f"{entry} created an unexpected number of Telecom calls")
            call = next(iter(calls.values()))
            if first_call_id is None:
                first_call_id = call["id"]
            if call["id"] != first_call_id:
                changed_call_id = True
            if changed_call_id:
                raise CheckFailure(f"The first {entry} Telecom call was replaced or accompanied by another call")
            if call["id"] in self.call_ids.values():
                raise CheckFailure(f"{entry} did not create a fresh Telecom call ID")
            if call["state"] not in ("DIALING", "ACTIVE"):
                return None
            self.validate_call_identity(call, number)
            return call

        call = self.expect(f"{entry} creating a fresh cellular DIALING or ACTIVE call", fresh_outgoing_call)
        self.call_ids[number] = call["id"]
        self.record_call_state(number, call["state"])
        self.output.joinpath(f"{prefix}-live-telecom.txt").write_text(self.output.joinpath("last-telecom.txt").read_text())
        tree, xml = self.wait_controls("End call")
        if not visible_exact_number(tree, number):
            raise CheckFailure("The real outgoing CallActivity did not show the exact dialed number")
        if self.call_state(number) not in ("DIALING", "ACTIVE"):
            raise CheckFailure("Outgoing Telecom call was no longer dialing/active when its number was verified")
        self.observe(f"{prefix}_call", {"call_id": call["id"], "number": number,
                     "first_observed_state": call["state"], "full_number_verified_on_call_screen": True})
        # Console list is diagnostic only: some modern modem versions retain a
        # legacy console list implementation. It cannot substitute for Telecom.
        self.output.joinpath(f"{prefix}-modem-list.txt").write_text(self.emu("gsm", "list", check=False))
        self.checkpoint(live_checkpoint, xml)
        if number == OUTGOING_NUMBER and self.call_state(number) == "ACTIVE":
            self.check_in_call_one(number, prefix)
        self.tap("End call")
        self.expect("End call removing the exact outgoing Telecom call", lambda: self.call_state(number) == "REMOVED")
        self.expect("outgoing call screen closing", lambda: not self.is_resumed(CALL))
        self.checkpoint(ended_checkpoint)

    def check_in_call_one(self, number: str, prefix: str):
        self.wait_controls("Keypad")
        self.tap("Keypad")
        self.wait_controls("Close keypad", "1")
        self.tap("1")
        self.tap("1")
        def displayed_digits():
            tree, xml = self.dump_ui()
            return xml if visible_app_text(tree, "11") else None
        xml = self.expect("two physical taps produce exactly 11 in the in-call keypad", displayed_digits)
        self.output.joinpath(f"{prefix}-in-call-11.xml").write_text(xml)
        self.tap("Close keypad")
        self.wait_controls("End call")
        if self.call_state(number) != "ACTIVE":
            raise CheckFailure("In-call digit entry interrupted the current call")
        self.passed(f"{prefix}_in_call_keypad_one_tapped_twice")

    def empty_main_keypad(self):
        self.expect("main activity after outgoing call", lambda: self.is_resumed(MAIN))
        def keypad_hierarchy(allow_navigation=False):
            if not self.is_resumed(MAIN):
                return None
            tree, xml = self.dump_ui()
            if main_keypad_visible(tree) or (allow_navigation and control(tree, "Keypad") is not None):
                return tree, xml
            return None

        tree, _ = self.expect("selected keypad or enabled Keypad navigation", lambda: keypad_hierarchy(True))
        if not main_keypad_visible(tree):
            self.tap_main("Keypad")
            tree, _ = self.expect("complete selected main keypad", keypad_hierarchy)
        if control(tree, "Clear number") is not None:
            self.tap_main("Clear number")
        tree, xml = self.expect("complete empty keypad hierarchy", keypad_hierarchy)
        card = control(tree, "Phone number")
        if card is None or not visible_app_text(card, "Enter a number") or control(tree, "Clear number") is not None:
            raise CheckFailure("Expected an empty number display before using the keypad")
        return tree, xml

    def speed_dial_editor(self):
        tree, xml = self.expect("speed dial editor hierarchy", self.dump_ui, category="automation")
        if not any(node.get("package") == PACKAGE and node.get("text") == "Speed dial 2" for node in tree.iter("node")):
            raise CheckFailure("The app did not open the selected speed dial key 2")
        name = labelled_text_field(tree, "Name (optional)")
        phone = labelled_text_field(tree, "Phone number")
        return tree, xml, name, phone

    def remove_speed_dial_fixture(self):
        if not self.speed_dial_fixture_owned:
            return
        self.require_outgoing_emulator()
        if not self.is_resumed(MAIN):
            self.shell("am", "start", "-W", "-n", MAIN)
        tree, _ = self.expect("fixture cleanup hierarchy", self.dump_ui, category="automation")
        if control(tree, "Close speed dial") is not None:
            self.tap_main("Close speed dial")
        self.empty_main_keypad()
        self.tap_main("Manage speed dial")
        self.tap_main("Speed dial key 2")
        tree, _, name, phone = self.speed_dial_editor()
        if not name.get("text", "") and not phone.get("text", "") and control(tree, "Remove") is None:
            self.speed_dial_fixture_owned = False
            return
        if name.get("text") != SPEED_DIAL_NAME or phone.get("text") != SPEED_DIAL_NUMBER:
            raise CheckFailure("Refusing to remove a speed dial assignment that is not this test's fixture", "environment")
        self.tap_main("Remove", scroll=True)
        self.tap_main("Speed dial key 2")
        tree, xml, name, phone = self.speed_dial_editor()
        if name.get("text", "") or phone.get("text", "") or control(tree, "Remove") is not None:
            raise CheckFailure("Removing the speed dial fixture did not clear key 2")
        self.output.joinpath("speed-dial-slot-removed.xml").write_text(xml)
        self.speed_dial_fixture_owned = False
        self.tap_main("Close speed dial")

    def run_speed_dial_call_case(self):
        self.require_outgoing_emulator()
        self.stage = "outgoing-speed-dial"
        if self.live_calls():
            raise CheckFailure("Speed dial fixture requires an empty current Telecom call list", "environment")
        self.empty_main_keypad()
        self.tap_main("Manage speed dial")
        self.tap_main("Speed dial key 2")
        tree, xml, name, phone = self.speed_dial_editor()
        if name.get("text", "") or phone.get("text", "") or control(tree, "Remove") is not None:
            raise CheckFailure("Refusing to overwrite a preexisting speed dial key 2 assignment", "environment")
        for label, value in (("Name (optional)", SPEED_DIAL_NAME), ("Phone number", SPEED_DIAL_NUMBER)):
            tree, _ = self.expect("speed dial field hierarchy", self.dump_ui, category="automation")
            rect = bounds(labelled_text_field(tree, label))
            self.shell("input", "tap", str((rect[0]+rect[2])//2), str((rect[1]+rect[3])//2))
            def focused_field():
                current, _ = self.dump_ui()
                field = labelled_text_field(current, label)
                return field.get("focused") == "true" and field.get("text", "") == ""
            self.expect(f"focus on empty {label} field before typing", focused_field)
            def entered(expected):
                current, field_xml = self.dump_ui()
                field = labelled_text_field(current, label)
                self.output.joinpath("speed-dial-input.xml").write_text(field_xml)
                return field_xml if field.get("text", "") == expected else None
            if label == "Phone number":
                self.shell("input", "keyevent", "KEYCODE_" + value[0])
                self.expect("first phone digit retained", lambda: entered(value[0]))
                self.shell("input", "text", value[1:])
            else:
                self.shell("input", "text", value)
            self.expect(f"complete {label} retained exactly", lambda: entered(value))
            if self.live_calls():
                raise CheckFailure("Editing a speed dial assignment unexpectedly created a call")
        tree, xml, name, phone = self.speed_dial_editor()
        if name.get("text") != SPEED_DIAL_NAME or phone.get("text") != SPEED_DIAL_NUMBER:
            raise CheckFailure("Speed dial editor did not retain the exact synthetic assignment")
        self.speed_dial_fixture_owned = True
        self.tap_main("Save", scroll=True)
        if self.live_calls():
            raise CheckFailure("Saving a speed dial assignment unexpectedly created a call")
        def saved_row():
            current, row_xml = self.dump_ui()
            row = control(current, "Speed dial key 2")
            return row_xml if row is not None and visible_app_text(row, SPEED_DIAL_NAME) and visible_app_text(row, SPEED_DIAL_NUMBER) else None
        row_xml = self.expect("saved slot displays the exact name and number", saved_row)
        self.output.joinpath("speed-dial-saved-row.xml").write_text(row_xml)
        self.tap_main("Close speed dial")
        self.shell("am", "force-stop", PACKAGE)
        self.shell("am", "start", "-W", "-n", MAIN)
        self.empty_main_keypad()
        self.tap_main("Manage speed dial")
        self.tap_main("Speed dial key 2")
        tree, xml, name, phone = self.speed_dial_editor()
        if name.get("text") != SPEED_DIAL_NAME or phone.get("text") != SPEED_DIAL_NUMBER:
            raise CheckFailure("Speed dial key 2 did not persist the exact synthetic assignment")
        self.passed("speed_dial_name_and_number_persist_after_process_restart")
        self.checkpoint("01d-speed-dial-assigned", xml)
        self.tap_main("Close speed dial")
        tree, xml = self.empty_main_keypad()
        key = control(tree, "2 ABC")
        if key is None or key.get("long-clickable") != "true":
            raise CheckFailure("Keypad key 2 did not expose its physical long-press target")
        if self.live_calls():
            raise CheckFailure("Assigning speed dial created a call before the physical long press")
        rect = bounds(key)
        x, y = (rect[0]+rect[2])//2, (rect[1]+rect[3])//2
        self.observe("speed_dial_fixture", {"slot": 2, "number": SPEED_DIAL_NUMBER,
                     "assignment": "actual manager UI; no call during edit/Save", "keypad_empty": True,
                     "key_bounds": list(rect), "long_press_ms": 1000, "injection": "none"})
        self.output.joinpath("speed-dial-before-long-press.xml").write_text(xml)
        self.shell("input", "swipe", str(x), str(y), str(x), str(y), "1000")
        self.verify_outgoing_call(SPEED_DIAL_NUMBER, "Speed dial long press", "speed-dial", "01e-speed-dial-call", "01f-speed-dial-ended")
        self.remove_speed_dial_fixture()
        if self.live_calls():
            raise CheckFailure("Speed dial fixture cleanup unexpectedly created or left a call")
        self.passed("speed_dial_long_press_places_exact_outgoing_virtual_call_and_ends_it")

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

    def run_call_touch_protection_case(self, number: str):
        """Exercise the installed app against one already-active virtual call."""
        self.require_outgoing_emulator()
        if number != NUMBERS[0] or self.call_state(number) != "ACTIVE":
            raise CheckFailure("Touch protection requires the exact active incoming fixture", "environment")
        self.stage = "active-call-touch-protection"
        self.check_in_call_one(number, "answered")
        tree, _ = self.wait_controls("End call", "Lock call controls")
        end_rect = bounds(control(tree, "End call"))
        end_point = (str((end_rect[0] + end_rect[2]) // 2), str((end_rect[1] + end_rect[3]) // 2))

        def manual_shield():
            if self.call_state(number) != "ACTIVE":
                raise CheckFailure("Protected touch changed the active call")
            tree, xml = self.dump_ui()
            if not visible_app_text(tree, "Touch lock is on") or control(tree, "Hold to unlock") is None:
                return None
            if any(control(tree, label) is not None for label in ("End call", "Mute", "Keypad", "Audio", "Hold", "Add call")):
                raise CheckFailure("Touch lock exposed underlying call controls to accessibility")
            return tree, xml

        self.tap("Lock call controls")
        tree, xml = self.expect("manual touch shield with hidden call controls", manual_shield)
        self.checkpoint("04a-manual-call-touch-lock", xml)
        # These are the actual End-button coordinates measured before locking.
        # A regression allowing click-through would disconnect the same live call.
        self.shell("input", "tap", *end_point)
        tree, _ = self.expect("same active call and shield after the covered End-button tap", manual_shield)
        unlock = bounds(control(tree, "Hold to unlock"))
        unlock_point = (str((unlock[0] + unlock[2]) // 2), str((unlock[1] + unlock[3]) // 2))
        self.shell("input", "tap", *unlock_point)
        tree, _ = self.expect("short unlock tap must leave the manual shield on", manual_shield)
        unlock = bounds(control(tree, "Hold to unlock"))
        unlock_point = (str((unlock[0] + unlock[2]) // 2), str((unlock[1] + unlock[3]) // 2))
        self.shell("input", "swipe", *unlock_point, *unlock_point, "1300")
        tree, xml = self.wait_controls("End call", "Lock call controls")
        if visible_app_text(tree, "Touch lock is on") or self.call_state(number) != "ACTIVE":
            raise CheckFailure("Deliberate unlock did not restore controls for the same active call")
        self.observe("manual_call_touch_lock", {"number": number, "telecom_call_id": self.call_ids[number],
                     "covered_end_point": list(end_point), "short_unlock_tap_kept_locked": True,
                     "physical_unlock_hold_ms": 1300, "underlying_accessibility_actions_hidden": True})
        self.passed("manual_touch_lock_blocks_covered_end_button_and_requires_hold_to_unlock")

        # Select a real available earpiece through the app's Audio dialog. Do not
        # fake a route or infer earpiece behavior from the emulator's default speaker.
        self.tap("Audio")
        def audio_dialog():
            tree, xml = self.dump_ui()
            return (tree, xml) if visible_app_text(tree, "Call audio") and control(tree, "Done") is not None else None
        tree, xml = self.expect("available call audio outputs", audio_dialog)
        self.output.joinpath("touch-protection-audio-outputs.xml").write_text(xml)
        earpiece = next((label for label in ("Earpiece", "Phone earpiece") if control(tree, label) is not None), None)
        if earpiece is None:
            if control(tree, "Speaker") is None:
                raise CheckFailure("The active call exposes neither an earpiece nor the emulator speaker output")
            self.tap("Done")
            self.wait_controls("End call")
            self.not_exercised("earpiece_proximity_blocks_touches_and_recovers_when_far",
                               "This virtual device exposes no earpiece route; no route is fabricated",
                               "touch-protection-audio-outputs.xml")
            return
        self.tap(earpiece)

        def proximity(expected_near: bool):
            power = self.shell("dumpsys", "power")
            state = parse_proximity_power_state(power)
            return (state, power) if state["near"] == expected_near and state["app_proximity_lock_held"] else None

        self.emu("sensor", "set", "proximity", "5")
        self.expect("earpiece proximity lock held while the phone is away", lambda: proximity(False))
        tree, _ = self.wait_controls("End call")
        end_rect = bounds(control(tree, "End call"))
        end_point = (str((end_rect[0] + end_rect[2]) // 2), str((end_rect[1] + end_rect[3]) // 2))
        try:
            self.emu("sensor", "set", "proximity", "0")
            near, power = self.expect("actual near proximity with the app screen-off wake lock", lambda: proximity(True))
            self.output.joinpath("04b-near-ear-power.txt").write_text(power)
            self.output.joinpath("04b-near-ear-display.txt").write_text(self.shell("dumpsys", "display"))
            self.shell("input", "tap", *end_point)
            if self.call_state(number) != "ACTIVE":
                raise CheckFailure("A touch near the face changed the same active call")
            self.expect("near-ear protection remains after the covered End-button tap", lambda: proximity(True))
        finally:
            # Sensor restoration also runs if an assertion fails, before final
            # screenshots and the existing virtual-call/keyguard cleanup.
            self.emu("sensor", "set", "proximity", "5")
        far, power = self.expect("actual far proximity while keeping earpiece protection armed", lambda: proximity(False))
        self.output.joinpath("04c-far-ear-power.txt").write_text(power)
        tree, xml = self.wait_controls("End call", "Lock call controls")
        if self.call_state(number) != "ACTIVE" or visible_app_text(tree, "Near-ear protection"):
            raise CheckFailure("Moving away failed to restore controls for the same active call")
        self.checkpoint("04c-far-ear-call-controls", xml)
        self.observe("earpiece_touch_protection", {"number": number, "telecom_call_id": self.call_ids[number],
                     "selected_route_label": earpiece, "near": near, "far": far,
                     "covered_end_point": list(end_point), "same_call_stayed_active": True})
        self.passed("earpiece_proximity_blocks_touches_and_recovers_when_far")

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
        self.slide_incoming("Answer")
        self.expect("Answer making the same Telecom call ACTIVE", lambda: self.call_state(NUMBERS[0]) == "ACTIVE")
        self.assert_ongoing_notification(answer_pid)
        self.checkpoint("04-answered-call")
        self.passed("answer_button_connects_virtual_call")
        self.passed("answered_call_keeps_app_alive_and_posts_ongoing_notification")
        self.run_call_touch_protection_case(NUMBERS[0])
        self.stage = "locked-answer"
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
        self.slide_incoming("Decline")
        self.expect("Decline removing the same Telecom incoming call", lambda: self.call_state(NUMBERS[1]) == "REMOVED")
        self.expect("call screen closing after rejection", lambda: not self.is_resumed(CALL))
        self.wait_secure_locked("after_decline_keyguard")
        self.checkpoint("08-declined-call")
        self.passed("decline_button_rejects_virtual_call_and_preserves_keyguard")
        self.run_multi_call_case()
        crash_log = self.shell("logcat", "-b", "crash", "-d", check=False)
        self.output.joinpath("crash-buffer.txt").write_text(crash_log)
        if re.search(r"Process:\s*" + re.escape(PACKAGE) + r"(?:,|\s|$)", crash_log):
            raise CheckFailure("The app emitted an Android crash during the emulator scenarios")

    def run_multi_call_case(self):
        self.stage = "multi-call"
        first, second = NUMBERS[2:]
        self.sleep_locked("09-before-multi-call")
        self.incoming(first, "10-multi-first-incoming")
        self.slide_incoming("Answer")
        self.expect("first multi-call session ACTIVE", lambda: self.call_state(first) == "ACTIVE")
        self.checkpoint("11-multi-first-active")
        self.incoming_second_remote(second)

        def new_waiting_call():
            calls = self.live_calls()
            original = calls.get(self.call_ids[first])
            if original is None:
                raise CheckFailure("Original active call disappeared on second incoming event")
            self.validate_call_identity(original, first)
            if len(calls) == 1:
                return None
            if len(calls) != 2 or original["state"] != "ACTIVE":
                raise CheckFailure("Second incoming event did not preserve the original active call")
            added = next(call for call_id, call in calls.items() if call_id != self.call_ids[first])
            self.validate_call_identity(added, second)
            if added["id"] in self.call_ids.values():
                raise CheckFailure("Second multi-call event did not receive a fresh Telecom ID")
            return added if added["state"] == "RINGING" else None

        waiting = self.expect("second synthetic incoming call alongside the first ACTIVE call", new_waiting_call, category="environment")
        self.call_ids[second] = waiting["id"]
        self.record_call_state(second, "RINGING")
        tree, xml = self.wait_controls("Decline")
        numbers = [re.sub(r"\D", "", node.get("text", "")) for node in tree.iter("node") if node.get("package") == PACKAGE]
        if second not in numbers:
            raise CheckFailure("Waiting-call UI did not display the exact second synthetic number")
        pair = self.expect_pair(first, second, "ACTIVE", "RINGING")
        self.checkpoint("12-multi-waiting", xml)
        self.passed("second_incoming_visible_while_first_call_stays_active")

        # Telephony intentionally removes current HOLD when a waiting call adds
        # a second top-level connection. A supported native hold-and-answer can
        # still be offered by the app. Exercise the actual enabled action, then
        # demand the same independent Telecom ON_HOLD/ACTIVE proof below.
        action_tree, action_xml = self.wait_controls("Decline")
        self.output.joinpath("12-waiting-actions.xml").write_text(action_xml)
        if incoming_slider(action_tree, "Hold & answer") is None:
            if "hld" in pair[self.call_ids[first]]["capabilities"].split():
                raise CheckFailure("Current call advertised HOLD but the app exposed no enabled Hold & answer control")
            reason = "No enabled Hold & answer control was exposed, and the active call did not advertise current HOLD; no unsafe answer was attempted."
            self.not_exercised("answer_waiting_preserves_first_call", reason, pair)
            self.not_exercised("swap_two_live_calls", "Hold-and-answer prerequisite was unavailable.", pair)
            self.not_exercised("merge_two_calls_into_conference", "Hold-and-answer prerequisite was unavailable.", pair)
            self.slide_incoming("Decline")
            self.expect_pair(first, second, "ACTIVE", "REMOVED")
            self.tap("End call")
            self.expect("original call removed after unsupported waiting cleanup", lambda: self.call_state(first) == "REMOVED")
        else:
            self.slide_incoming("Hold & answer")
            pair = self.expect_pair(first, second, "ON_HOLD", "ACTIVE")
            self.checkpoint("13-multi-answered")
            self.passed("answer_waiting_preserves_first_call")
            # The active call may expose SUPPORT_HOLD rather than current HOLD
            # for an atomic same-account swap. Inspect the actual enabled app
            # action, then require both independent Telecom state transitions.
            if self.optional_control("Swap calls") is not None:
                self.tap("Swap calls")
                pair = self.expect_pair(first, second, "ACTIVE", "ON_HOLD")
                self.checkpoint("14-multi-swapped")
                self.passed("swap_two_live_calls")
            else:
                pair = self.multi_calls((first, second))
                if all("hld" in call["capabilities"].split() for call in pair.values()):
                    raise CheckFailure("Both calls advertised HOLD but the app exposed no enabled Swap calls control")
                self.not_exercised("swap_two_live_calls", "No enabled Swap calls control was exposed for the current call capabilities.", pair)

            merge = self.optional_control("Merge calls")
            merged = False
            if merge is None:
                pair = self.multi_calls((first, second))
                if any("mrg_cnf" in call["capabilities"] for call in pair.values()):
                    raise CheckFailure("Telecom advertised merge capability but the app exposed no enabled Merge calls control")
                self.not_exercised("merge_two_calls_into_conference",
                    "No enabled Merge calls control was exposed. The system dump omits the pair conferenceableCalls relation, so merge remains unverified, not proven unsupported.", pair)
            else:
                self.checkpoint("15-before-merge", merge[1])
                self.tap("Merge calls")
                def conference_formed():
                    calls = self.multi_calls((first, second), allow_conference=True)
                    child_ids = {self.call_ids[first], self.call_ids[second]}
                    parents = [call for call_id, call in calls.items() if call_id not in child_ids]
                    if len(calls) != 3 or len(parents) != 1:
                        return None
                    parent = parents[0]
                    valid = (parent["state"] == "ACTIVE" and parent["children"] == "2"
                             and all(calls[child]["has_parent"] == "true" and calls[child]["state"] == "ACTIVE" for child in child_ids))
                    return calls if valid else None
                conference = self.expect("new ACTIVE conference parent with both original live call IDs as children", conference_formed)
                self.observe("multi_call_conference", conference)
                self.checkpoint("16-conference")
                self.passed("merge_two_calls_into_conference")
                merged = True

            if merged:
                self.tap("End conference")
                self.expect("all conference calls removed by End conference", lambda: not self.multi_calls((first, second), allow_conference=True))
            else:
                self.tap("End call")
                def one_remaining():
                    calls = self.multi_calls((first, second))
                    return calls if len(calls) == 1 and next(iter(calls.values()))["state"] in ("ACTIVE", "ON_HOLD") else None
                self.expect("ending one call preserves the other call", one_remaining)
                self.tap("End call")
                self.expect("remaining multi-call session removed", lambda: not self.multi_calls((first, second)))
        self.expect("call screen closes after multi-call session", lambda: not self.is_resumed(CALL))
        self.wait_secure_locked("after_multi_call_keyguard")
        self.checkpoint("17-multi-complete")
        self.passed("multi_call_session_ends_and_preserves_keyguard")

    def finish(self):
        if self.guard_passed:
            self.checkpoint("99-final")
            for suffix, args in (
                ("logcat.txt", ("logcat", "-d", "-v", "threadtime")),
                ("radio-logcat.txt", ("logcat", "-b", "radio", "-d", "-v", "threadtime")),
                ("telecom.txt", ("dumpsys", "telecom")),
                ("notifications.txt", ("dumpsys", "notification", "--noredact")),
                ("package-final.txt", ("dumpsys", "package", PACKAGE)),
            ):
                try:
                    self.output.joinpath(suffix).write_text(self.shell(*args, check=False), encoding="utf-8")
                except CheckFailure as error:
                    self.output.joinpath(suffix + ".error").write_text(str(error))
            cleanup_errors = []
            for session in self.remote_calls.values():
                session.read_pending()
                try:
                    session.cleanup()
                except CheckFailure as error:
                    cleanup_errors.append(str(error))
            for number in (*NUMBERS, OUTGOING_NUMBER, SPEED_DIAL_NUMBER):
                if number in self.remote_calls:
                    continue
                try:
                    self.emu("gsm", "cancel", number, check=False)
                except CheckFailure as error:
                    cleanup_errors.append(str(error))
            if self.speed_dial_fixture_owned:
                try:
                    self.remove_speed_dial_fixture()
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
        self.stop_optional_modem_trace()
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
