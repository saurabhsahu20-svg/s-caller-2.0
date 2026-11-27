"""Regression fixtures for the live Telecom state oracle; no Android dependencies."""

import unittest

from emulator_smoke import CheckFailure, TELEPHONY_SERVICE, matches_test_handle, parse_live_calls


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


def dump(current="", boundary="  mCallAudioManager:"):
    return (
        "Init Path: On mainline\nCallsManager: \n  mCalls: \n"
        + (current + "\n" if current else "")
        + boundary + "\n    Foreground call:\n" + RINGING
        + "\n  Historical Events:\n    CallTC@1 [past](MT - incoming)\n"
        + "      14:39:58.519 - SET_RINGING (successful incoming call)\n"
    )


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


if __name__ == "__main__":
    unittest.main()
