"""Regression fixtures for the live Telecom state oracle; no Android dependencies."""

from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest import mock
import xml.etree.ElementTree as ET

from emulator_smoke import (CheckFailure, Harness, OUTGOING_NUMBER, PACKAGE, TELEPHONY_SERVICE,
                            matches_test_handle, parse_live_calls, visible_exact_number, incoming_slider,
                            labelled_text_field, main_keypad_visible, parse_proximity_power_state, control)


# Actual CallsManager.mCalls line from API 37 run 46017194627. The same call is
# duplicated later in audio diagnostics and history; those are not live state.
RINGING = (
    "    [Call id=TC@1, state=RINGING, "
    "tpac=ComponentInfo{com.android.phone/com.android.services.telephony.TelephonyConnectionService}, "
    "1, UserHandle{0}, "
    "cmgr=ComponentInfo{com.android.phone/com.android.services.telephony.TelephonyConnectionService}, "
    "1, UserHandle{0}, handle=tel:*********01, vidst=A, childs(0), has_parent(false), "
    "cap=[ sup_hld mutsep_cnfdis_cnf !v2a spd_aud], prop=[]], voip=false"
)

# Actual new conference parent from API37 run46049690448. Its children retain
# their original TC@3/TC@4 IDs; only the connection-service parent uses a UUID.
CONFERENCE_ID = "4935c21a-e14e-4932-9e68-3aab9b823658"
CONFERENCE_PARENT = (
    "    [Call id=4935c21a-e14e-4932-9e68-3aab9b823658, state=ACTIVE, "
    "tpac=ComponentInfo{com.android.phone/com.android.services.telephony.TelephonyConnectionService}, "
    "1, UserHandle{0}, cmgr=null, handle=null, vidst=A, childs(2), has_parent(false), "
    "cap=[ hld sup_hld mut mng_cnf], prop=[]], voip=false"
)


def dump(current="", boundary="  mCallAudioManager:"):
    return (
        "Init Path: On mainline\nCallsManager: \n  mCalls: \n"
        + (current + "\n" if current else "")
        + boundary + "\n    Foreground call:\n" + RINGING
        + "\n  Historical Events:\n    CallTC@1 [past](MT - incoming)\n"
        + "      14:39:58.519 - SET_RINGING (successful incoming call)\n"
    )


class IncomingSliderOracleTest(unittest.TestCase):
    def fixture(self, *, track_enabled="true", direction_enabled="true", label="Slide right to hold and answer", package=PACKAGE):
        return ET.fromstring(f'<hierarchy><node package="{package}" enabled="{track_enabled}" '
                             'content-desc="Incoming call slider" bounds="[28,400][382,488]" clickable="false"/>'
                             f'<node package="{package}" enabled="{direction_enabled}" '
                             f'content-desc="{label}" bounds="[220,490][382,540]"/></hierarchy>')

    def test_enabled_track_and_exact_waiting_direction_are_available_without_a_tap_action(self):
        node = incoming_slider(self.fixture(), "Hold & answer")
        self.assertIsNotNone(node)
        self.assertEqual(node.get("clickable"), "false")
        self.assertIsNone(incoming_slider(self.fixture(), "Answer"))

    def test_disabled_busy_or_foreign_direction_is_not_actionable(self):
        for values in ({"track_enabled": "false"}, {"direction_enabled": "false"}, {"package": "another.app"}):
            self.assertIsNone(incoming_slider(self.fixture(**values), "Hold & answer"))

    def test_duplicate_tracks_fail_closed_instead_of_guessing(self):
        tree = self.fixture()
        tree.append(ET.fromstring(f'<node package="{PACKAGE}" enabled="true" '
                                 'content-desc="Incoming call slider" bounds="[28,700][382,788]"/>'))
        self.assertIsNone(incoming_slider(tree, "Hold & answer"))


class LiveTelecomParserTest(unittest.TestCase):
    def test_actual_current_ringing_call(self):
        calls = parse_live_calls(dump(RINGING))
        self.assertEqual(set(calls), {"TC@1"})
        self.assertEqual(calls["TC@1"]["state"], "RINGING")
        self.assertEqual(calls["TC@1"]["connection_service"], TELEPHONY_SERVICE)
        self.assertEqual(calls["TC@1"]["handle"], "tel:*********01")
        self.assertEqual(calls["TC@1"]["voip"], "false")

    def test_current_active_wins_over_audio_and_history_ringing(self):
        calls = parse_live_calls(dump(RINGING.replace("state=RINGING", "state=ACTIVE")))
        self.assertEqual(calls["TC@1"]["state"], "ACTIVE")

    def test_empty_current_list_ignores_historical_ringing_and_audio_copy(self):
        self.assertEqual(parse_live_calls(dump()), {})

    def test_optional_pending_sibling_ends_live_list(self):
        calls = parse_live_calls(dump(RINGING, "  mPendingCall:TC@2"))
        self.assertEqual(set(calls), {"TC@1"})

    def test_two_live_ids_keep_active_and_on_hold_states_separate(self):
        active = RINGING.replace("state=RINGING", "state=ACTIVE").replace("cap=[ sup_hld", "cap=[ hld sup_hld")
        held = RINGING.replace("TC@1", "TC@2").replace("state=RINGING", "state=ON_HOLD").replace("*********01", "*********02")
        calls = parse_live_calls(dump(active + "\n" + held))
        self.assertEqual({key: call["state"] for key, call in calls.items()}, {"TC@1": "ACTIVE", "TC@2": "ON_HOLD"})
        self.assertIn("hld", calls["TC@1"]["capabilities"].split())
        self.assertNotIn("hld", calls["TC@2"]["capabilities"].split())

    def test_conference_metadata_does_not_turn_two_active_calls_into_a_parent(self):
        # Project the AOSP Call.toString topology fields onto the recorded line;
        # this fixture does not claim a successful emulator conference occurred.
        child = RINGING.replace("state=RINGING", "state=ACTIVE").replace("has_parent(false)", "has_parent(true)")
        other = child.replace("TC@1", "TC@2").replace("*********01", "*********02")
        parent = RINGING.replace("TC@1", "TC@3").replace("state=RINGING", "state=ACTIVE")
        parent = parent.replace("childs(0)", "childs(2)").replace("handle=tel:*********01", "handle=null")
        parent = parent.replace("tpac=ComponentInfo{" + TELEPHONY_SERVICE + "}", "tpac=null")
        calls = parse_live_calls(dump(child + "\n" + other + "\n" + parent))
        self.assertEqual(calls["TC@3"]["children"], "2")
        self.assertEqual(calls["TC@3"]["has_parent"], "false")
        self.assertEqual(calls["TC@3"]["connection_service"], "null")
        for key in ("TC@1", "TC@2"):
            self.assertEqual(calls[key]["children"], "0")
            self.assertEqual(calls[key]["has_parent"], "true")

    def test_actual_uuid_conference_parent_preserves_original_child_ids(self):
        children = [RINGING.replace("TC@1", f"TC@{i}").replace("state=RINGING", "state=ACTIVE")
                    .replace("*********01", f"*********0{i}").replace("has_parent(false)", "has_parent(true)")
                    for i in (3, 4)]
        calls = parse_live_calls(dump("\n".join([CONFERENCE_PARENT, *children])))
        self.assertEqual(set(calls), {CONFERENCE_ID, "TC@3", "TC@4"})
        self.assertEqual(calls[CONFERENCE_ID]["state"], "ACTIVE")
        self.assertEqual(calls[CONFERENCE_ID]["children"], "2")
        self.assertEqual(calls[CONFERENCE_ID]["has_parent"], "false")
        self.assertEqual(calls[CONFERENCE_ID]["connection_service"], TELEPHONY_SERVICE)
        for child_id in ("TC@3", "TC@4"):
            self.assertEqual(calls[child_id]["state"], "ACTIVE")
            self.assertEqual(calls[child_id]["has_parent"], "true")

    def test_missing_malformed_or_truncated_sections_fail_closed(self):
        fixtures = (
            "", "Error dumping service telecom", RINGING,
            "Historical Events:\n  mCalls:\n" + RINGING,
            "CallsManager:\n  Historical Events:\n" + RINGING,
            "CallsManager:\n  mCalls:\n",
            "CallsManager:\n  mCalls:\n" + RINGING,
            dump("    not a Call record"),
            dump(RINGING.replace("state=RINGING,", "")),
            dump(RINGING.replace("childs(0),", "")),
            dump(RINGING.replace("has_parent(false),", "")),
            dump(RINGING.replace("cap=[ sup_hld mutsep_cnfdis_cnf !v2a spd_aud],", "")),
            dump(RINGING + "\n" + RINGING),
            dump(CONFERENCE_PARENT.replace(CONFERENCE_ID, CONFERENCE_ID[:-1])),
            dump(CONFERENCE_PARENT.replace(CONFERENCE_ID, CONFERENCE_ID.replace("4935", "ZZZZ"))),
            dump(CONFERENCE_PARENT.replace(CONFERENCE_ID, "unrecognized-call-id")),
            dump(CONFERENCE_PARENT + "\n" + CONFERENCE_PARENT),
            dump(boundary="Historical Events:"),
            dump() + "CallsManager:\n  mCalls:\n  mCallAudioManager:\n",
        )
        for fixture in fixtures:
            with self.subTest(fixture=fixture), self.assertRaises(CheckFailure) as caught:
                parse_live_calls(fixture)
            self.assertEqual(caught.exception.category, "automation")

    def test_masked_handle_is_only_expected_caller_corroboration(self):
        self.assertTrue(matches_test_handle("tel:*********01", "15551230001"))
        self.assertTrue(matches_test_handle("tel:+15551230001", "15551230001"))
        for handle in ("tel:*********02", "tel:***01", "tel:**********1", "tel:***********", "tel:25551230001", "null"):
            with self.subTest(handle=handle):
                self.assertFalse(matches_test_handle(handle, "15551230001"))


class ProximityPowerOracleTest(unittest.TestCase):
    def test_live_proximity_lock_and_current_near_state_are_both_required(self):
        power = (
            "POWER MANAGER\n  mProximityPositive=true\n\nWake Locks: size=2\n"
            "  PARTIAL_WAKE_LOCK 'AudioMix' ACQ=-1s (uid=1041)\n"
            "  PROXIMITY_SCREEN_OFF_WAKE_LOCK 'SCaller:InCallProximity' ACQ=-2s (uid=10093)\n\n"
            "Suspend Blockers: size=1\n  PowerManagerService.Display: ref count=1\n"
        )
        self.assertEqual({"near": True, "app_proximity_lock_held": True}, parse_proximity_power_state(power))
        self.assertEqual({"near": False, "app_proximity_lock_held": True},
                         parse_proximity_power_state(power.replace("mProximityPositive=true", "mProximityPositive=false")))
        self.assertFalse(parse_proximity_power_state(power.replace("'SCaller:InCallProximity'", "'OtherApp:Proximity'"))["app_proximity_lock_held"])

    def test_missing_ambiguous_and_historical_power_evidence_cannot_establish_protection(self):
        absent = "  mProximityPositive=false\nWake Locks: size=0\n\nSuspend Blockers: size=0\n"
        historical = absent + "History:\n  PROXIMITY_SCREEN_OFF_WAKE_LOCK 'SCaller:InCallProximity' ACQ=-2s\n"
        self.assertEqual({"near": False, "app_proximity_lock_held": False}, parse_proximity_power_state(historical))
        for invalid in ("", absent.replace("Wake Locks: size=0", "History:"),
                        absent + "  mProximityPositive=true\n", absent.replace("false", "unknown")):
            with self.subTest(invalid=invalid), self.assertRaises(CheckFailure):
                parse_proximity_power_state(invalid)

    def test_active_call_touch_case_never_runs_on_unguarded_or_physical_devices(self):
        with TemporaryDirectory() as temporary:
            for serial, guarded in (("emulator-5554", False), ("physical-device", True), ("emulator-5556", True)):
                with self.subTest(serial=serial, guarded=guarded):
                    harness = Harness(serial, Path(temporary), "adb")
                    harness.guard_passed = guarded
                    with mock.patch.object(harness, "shell") as shell, self.assertRaises(CheckFailure):
                        harness.run_call_touch_protection_case("15551230001")
                    shell.assert_not_called()


class OutgoingFixtureBoundaryTest(unittest.TestCase):
    def test_full_visible_destination_is_required_in_addition_to_masked_telecom_handle(self):
        def screen(value, package=PACKAGE, rectangle="[20,60][400,120]"):
            tree = ET.Element("hierarchy")
            ET.SubElement(tree, "node", {"package": package, "text": value, "bounds": rectangle})
            return tree

        for value in (OUTGOING_NUMBER, "+1 (555) 123-0005", "+1\u00a0555\u202f1230005"):
            self.assertTrue(visible_exact_number(screen(value), OUTGOING_NUMBER))
        # A same-length, same-suffix wrong number would match redacted dumpsys;
        # the independent real Call.Details view must reject it.
        for value in ("25551230005", "*********05", "05", "Call " + OUTGOING_NUMBER,
                      OUTGOING_NUMBER + "9", "Dialed " + OUTGOING_NUMBER + " earlier"):
            with self.subTest(value=value):
                self.assertFalse(visible_exact_number(screen(value), OUTGOING_NUMBER))
        self.assertFalse(visible_exact_number(screen(OUTGOING_NUMBER, "com.android.systemui"), OUTGOING_NUMBER))
        self.assertFalse(visible_exact_number(screen(OUTGOING_NUMBER, rectangle="[0,0][0,0]"), OUTGOING_NUMBER))

    def test_outgoing_flow_never_runs_before_disposable_emulator_guard(self):
        with TemporaryDirectory() as temporary:
            for serial, guarded in (("emulator-5554", False), ("physical-device", True), ("emulator-5556", True)):
                with self.subTest(serial=serial, guarded=guarded):
                    harness = Harness(serial, Path(temporary), "adb")
                    harness.guard_passed = guarded
                    with mock.patch.object(harness, "shell") as shell, self.assertRaises(CheckFailure):
                        harness.run_outgoing_call_case()
                    shell.assert_not_called()

    def test_outgoing_flow_rechecks_qemu_and_owner_before_any_keypad_action(self):
        with TemporaryDirectory() as temporary:
            for replies in (("0",), ("1", "10")):
                with self.subTest(replies=replies):
                    harness = Harness("emulator-5554", Path(temporary), "adb")
                    harness.guard_passed = True
                    with mock.patch.object(harness, "shell", side_effect=replies) as shell, \
                            mock.patch.object(harness, "tap_main") as tap, self.assertRaises(CheckFailure):
                        harness.run_outgoing_call_case()
                    tap.assert_not_called()
                    self.assertEqual(shell.call_args_list[0], mock.call("getprop", "ro.kernel.qemu"))
                    self.assertTrue(all(call.args[:2] in (("getprop", "ro.kernel.qemu"), ("am", "get-current-user"))
                                        for call in shell.call_args_list))


class SpeedDialFixtureBoundaryTest(unittest.TestCase):
    def selected_keypad_fixture(self, number=""):
        # API37 run46165271961: the selected nav item's grandchild is its label,
        # while the selected ancestor is enabled but deliberately not clickable.
        tree = ET.Element("hierarchy")
        tab = ET.SubElement(tree, "node", {"package": PACKAGE, "selected": "true", "enabled": "true",
            "clickable": "false", "bounds": "[551,2127][805,2337]"})
        label_parent = ET.SubElement(tab, "node", {"package": PACKAGE, "clickable": "false"})
        ET.SubElement(label_parent, "node", {"package": PACKAGE, "text": "Keypad", "clickable": "false"})
        phone = ET.SubElement(tree, "node", {"package": PACKAGE, "clickable": "true",
            "enabled": "true", "bounds": "[42,327][1038,504]"})
        ET.SubElement(phone, "node", {"package": PACKAGE, "content-desc": "Phone number",
            "bounds": "[42,327][1038,504]"})
        ET.SubElement(phone, "node", {"package": PACKAGE, "text": number or "Enter a number",
            "bounds": "[240,350][850,400]"})
        labels = ("1", "2 ABC", "3 DEF", "4 GHI", "5 JKL", "6 MNO", "7 PQRS", "8 TUV",
                  "9 WXYZ", "Star", "Zero, hold for plus", "Hash")
        for label in (*labels, *(("Clear number",) if number else ())):
            button = ET.SubElement(tree, "node", {"package": PACKAGE, "enabled": "true",
                "clickable": "true", "bounds": "[380,944][696,1141]"})
            ET.SubElement(button, "node", {"package": PACKAGE, "content-desc": label, "clickable": "false"})
        return tree

    def test_already_selected_nonclickable_keypad_is_used_and_number_still_cleared(self):
        filled = self.selected_keypad_fixture(OUTGOING_NUMBER)
        empty = self.selected_keypad_fixture()
        self.assertTrue(main_keypad_visible(filled))
        with TemporaryDirectory() as temporary:
            harness = Harness("emulator-5554", Path(temporary), "adb")
            with mock.patch.object(harness, "is_resumed", return_value=True), \
                    mock.patch.object(harness, "dump_ui", side_effect=((filled, "filled"), (empty, "empty"))), \
                    mock.patch.object(harness, "tap_main") as tap:
                self.assertIs(harness.empty_main_keypad()[0], empty)
            tap.assert_called_once_with("Clear number")

    def test_selected_tab_alone_or_incomplete_or_ambiguous_keypad_is_not_ready(self):
        for defect in ("unselected", "foreign_tab", "missing_key", "duplicate_phone"):
            tree = self.selected_keypad_fixture()
            if defect == "unselected":
                tree[0].set("selected", "false")
            elif defect == "foreign_tab":
                tree[0].set("package", "another.app")
            elif defect == "missing_key":
                tree.remove(tree[-1])
            else:
                tree.append(ET.fromstring(ET.tostring(tree[1])))
            with self.subTest(defect=defect):
                self.assertFalse(main_keypad_visible(tree))

    def test_disabled_nested_clear_never_resolves_to_clickable_edit_card(self):
        tree = self.selected_keypad_fixture()
        disabled = ET.SubElement(tree[1], "node", {"package": PACKAGE, "clickable": "true",
            "enabled": "false", "bounds": "[54,343][180,469]"})
        ET.SubElement(disabled, "node", {"package": PACKAGE, "content-desc": "Clear number",
            "enabled": "true", "bounds": "[85,374][148,437]"})
        self.assertIsNone(control(tree, "Clear number"))
        self.assertIsNotNone(control(tree, "1"))

    def test_physical_speed_dial_rechecks_disposable_emulator_before_ui_input(self):
        with TemporaryDirectory() as temporary:
            cases = (("physical-device", True, ()), ("emulator-5554", False, ()),
                     ("emulator-5554", True, ("0",)), ("emulator-5554", True, ("1", "10")))
            for serial, guarded, replies in cases:
                with self.subTest(serial=serial, guarded=guarded, replies=replies):
                    harness = Harness(serial, Path(temporary), "adb")
                    harness.guard_passed = guarded
                    with mock.patch.object(harness, "shell", side_effect=replies), \
                            mock.patch.object(harness, "tap_main") as tap, \
                            mock.patch.object(harness, "live_calls") as calls, self.assertRaises(CheckFailure):
                        harness.run_speed_dial_call_case()
                    tap.assert_not_called()
                    calls.assert_not_called()

    def test_labelled_field_excludes_other_apps_and_rejects_ambiguous_targets(self):
        tree = ET.Element("hierarchy")
        def field(label, package=PACKAGE):
            node = ET.SubElement(tree, "node", {"package": package, "class": "android.widget.EditText",
                "enabled": "true", "bounds": "[20,60][400,120]", "text": ""})
            ET.SubElement(node, "node", {"package": package, "text": label})
            return node
        field("Name (optional)")
        field("Phone number", "com.android.inputmethod.latin")
        expected = field("Phone number")
        self.assertIs(labelled_text_field(tree, "Phone number"), expected)
        field("Phone number")
        with self.assertRaises(CheckFailure):
            labelled_text_field(tree, "Phone number")
        with self.assertRaises(CheckFailure):
            labelled_text_field(tree, "Missing field")

    def test_fixture_cleanup_never_removes_an_unrelated_assignment(self):
        with TemporaryDirectory() as temporary:
            harness = Harness("emulator-5554", Path(temporary), "adb")
            harness.speed_dial_fixture_owned = True
            tree = ET.Element("hierarchy")
            name = ET.Element("node", {"text": "Someone else"})
            phone = ET.Element("node", {"text": "15551239999"})
            with mock.patch.object(harness, "require_outgoing_emulator"), \
                    mock.patch.object(harness, "is_resumed", return_value=True), \
                    mock.patch.object(harness, "dump_ui", return_value=(tree, "<hierarchy/>")), \
                    mock.patch.object(harness, "empty_main_keypad"), \
                    mock.patch.object(harness, "speed_dial_editor", return_value=(tree, "", name, phone)), \
                    mock.patch.object(harness, "tap_main") as tap, self.assertRaises(CheckFailure):
                harness.remove_speed_dial_fixture()
            self.assertNotIn(mock.call("Remove", scroll=True), tap.call_args_list)
            self.assertTrue(harness.speed_dial_fixture_owned)


if __name__ == "__main__":
    unittest.main()
