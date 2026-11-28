"""Boundaries for the emulator-only transport, not substitutes for Telecom tests."""

import socket
import unittest
from unittest import mock

from emulator_smoke import CheckFailure, NUMBERS, RemoteModemCall, modem_trace_ports, parse_modem_host_port, remote_call_packet


class RemoteModemTransportTest(unittest.TestCase):
    def test_passive_trace_uses_only_observed_unique_loopback_modem_ports(self):
        host = "DEBUG | started modem simulator host server at port: 42222\n"
        guest = 'INFO | "socket,port=43333,host=::1,nowait,nodelay,reconnect=10,ipv6,id=modem"\n'
        self.assertEqual(modem_trace_ports(host + guest + guest), (42222, 43333))
        for invalid in ("", guest.replace("::1", "example.com"), guest.replace("43333", "22"),
                        guest.replace("43333", "42222"), guest + guest.replace("43333", "44444")):
            with self.subTest(guest=invalid), self.assertRaises(CheckFailure):
                modem_trace_ports(host + invalid)

    def test_port_comes_only_from_unique_host_listener_log(self):
        log = (
            "DEBUG | guest modem port: 41111\n"
            "DEBUG | started modem simulator host server at port: 42222\n"
        )
        self.assertEqual(parse_modem_host_port(log), 42222)
        self.assertEqual(parse_modem_host_port(log + log), 42222)
        for invalid in ("", "guest modem port: 42222", "0", "22", "65536", "-1", "localhost:42222", "NaN"):
            value = invalid if not invalid or "port:" in invalid else "started modem simulator host server at port: " + invalid
            with self.subTest(value=value), self.assertRaises(CheckFailure):
                parse_modem_host_port(value)
        with self.assertRaises(CheckFailure):
            parse_modem_host_port(log + "DEBUG | started modem simulator host server at port: 43333\n")
        for invalid in (0, 22, 65536, True, "42222"):
            with self.subTest(port=invalid), self.assertRaises(CheckFailure):
                RemoteModemCall(NUMBERS[3], invalid, lambda event: None)

    def test_packets_allow_only_synthetic_incoming_and_teardown_states(self):
        number = NUMBERS[3]
        self.assertEqual(remote_call_packet(number, 4, handshake=True), b'REM0AT+REMOTECALL=4,0,0,"15551230004",129\r')
        self.assertEqual(remote_call_packet(number, 6), b'AT+REMOTECALL=6,0,0,"15551230004",129\r')
        for number, state in (("911", 4), ("15551239999", 4), (NUMBERS[3] + "\rAT+CHLD=3", 4),
                              (NUMBERS[3], 0), (NUMBERS[3], 1), (NUMBERS[3], 5), (NUMBERS[3], True)):
            with self.subTest(number=number, state=state), self.assertRaises(CheckFailure):
                remote_call_packet(number, state)
        with self.assertRaises(CheckFailure):
            remote_call_packet(NUMBERS[3], 6, handshake=True)

    def test_ipv6_then_ipv4_loopback_session_survives_until_explicit_cleanup(self):
        ipv6, ipv4 = mock.Mock(), mock.Mock()
        ipv6.connect.side_effect = ConnectionRefusedError("IPv6 listener unavailable")
        events = []
        session = RemoteModemCall(NUMBERS[3], 42222, events.append)
        with mock.patch("emulator_smoke.socket.socket", side_effect=[ipv6, ipv4]) as factory:
            session.start()
        self.assertEqual(factory.call_args_list, [mock.call(socket.AF_INET6, socket.SOCK_STREAM), mock.call(socket.AF_INET, socket.SOCK_STREAM)])
        ipv6.connect.assert_called_once_with(("::1", 42222))
        ipv6.close.assert_called_once_with()
        ipv4.connect.assert_called_once_with(("127.0.0.1", 42222))
        ipv4.settimeout.assert_called_once_with(3.0)
        ipv4.sendall.assert_called_once_with(remote_call_packet(NUMBERS[3], 4, handshake=True))
        ipv4.close.assert_not_called()
        self.assertIs(session.connection, ipv4)
        session.cleanup()
        self.assertEqual(ipv4.sendall.call_args_list, [mock.call(remote_call_packet(NUMBERS[3], 4, handshake=True)), mock.call(remote_call_packet(NUMBERS[3], 6))])
        ipv4.close.assert_called_once_with()
        self.assertIsNone(session.connection)
        self.assertEqual([event["event"] for event in events], ["connected", "incoming_state4_sent", "cleanup_state6_sent", "socket_closed"])

    def test_partial_injection_keeps_connection_for_cleanup_and_cleanup_always_closes(self):
        connection = mock.Mock()
        connection.sendall.side_effect = [TimeoutError("partial injection"), TimeoutError("cleanup unavailable")]
        events = []
        session = RemoteModemCall(NUMBERS[3], 42222, events.append)
        with mock.patch("emulator_smoke.socket.socket", return_value=connection), self.assertRaises(CheckFailure):
            session.start()
        self.assertIs(session.connection, connection)
        connection.close.assert_not_called()
        with self.assertRaises(CheckFailure):
            session.cleanup()
        self.assertEqual(connection.sendall.call_args_list, [mock.call(remote_call_packet(NUMBERS[3], 4, handshake=True)), mock.call(remote_call_packet(NUMBERS[3], 6))])
        connection.close.assert_called_once_with()
        self.assertIsNone(session.connection)
        self.assertEqual(events[-1]["event"], "socket_closed")


if __name__ == "__main__":
    unittest.main()
