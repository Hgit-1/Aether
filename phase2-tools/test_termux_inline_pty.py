#!/usr/bin/env python3
"""Host fixture for the Termux-owned helper's real interactive PTY and local protocol."""
import hmac
from pathlib import Path
import re
import secrets
import socket
import struct
import subprocess
import sys
import tempfile
import unittest

HELPER = Path(__file__).resolve().parents[1] / "app/src/main/assets/terminal/termux_inline_pty.py"


def read_exact(peer, count):
    result = b""
    while len(result) < count:
        chunk = peer.recv(count - len(result))
        if not chunk:
            break
        result += chunk
    return result


def frame(peer, kind, data):
    peer.sendall(struct.pack("!BH", kind, len(data)) + data)


def receive_until(peer, token, cap=30_000):
    result = b""
    while token not in result and len(result) < cap:
        block = peer.recv(4096)
        if not block:
            break
        result += block
    return result


class RealPtyFixture(unittest.TestCase):
    def test_interactive_shell_resizes_and_disconnects(self):
        with tempfile.TemporaryDirectory() as home, socket.socket() as listener:
            listener.bind(("127.0.0.1", 0))
            listener.listen(1)
            listener.settimeout(5)
            secret = secrets.token_bytes(32)
            code = (
                "import runpy,sys; runpy.run_path(sys.argv[1])['bridge']("
                "int(sys.argv[2]),bytes.fromhex(sys.argv[3]),sys.argv[4],'/bin/bash')"
            )
            with subprocess.Popen(
                [sys.executable, "-c", code, str(HELPER), str(listener.getsockname()[1]), secret.hex(), home],
                stdout=subprocess.PIPE, stderr=subprocess.PIPE,
            ) as process:
                try:
                    with listener.accept()[0] as peer:
                        peer.settimeout(5)
                        peer.sendall(hmac.digest(secret, b"aether-termux-server-v1", "sha256"))
                        self.assertEqual(read_exact(peer, 32), hmac.digest(secret, b"aether-termux-client-v1", "sha256"))
                        frame(peer, 2, struct.pack("!4H", 80, 25, 800, 500))
                        frame(peer, 1, b"pwd; printf 'TTY=%s SIZE=%s\\n' \"$(tty)\" \"$(stty size)\"; printf '%s%s\\n' TERMINAL_ FIRST\n")
                        report = receive_until(peer, b"TERMINAL_FIRST")
                        self.assertIn(f"{home}/.aether/workspace".encode(), report)
                        self.assertRegex(report, re.compile(rb"TTY=/dev/pts/[0-9]+ SIZE=25 80\r?\n"))
                        frame(peer, 2, struct.pack("!4H", 82, 29, 820, 580))
                        frame(peer, 1, b"printf 'SIZE=%s\\n' \"$(stty size)\"; printf '%s%s\\n' TERMINAL_ SECOND\n")
                        report = receive_until(peer, b"TERMINAL_SECOND")
                        self.assertRegex(report, re.compile(rb"SIZE=29 82\r?\n"))
                        frame(peer, 1, b"sleep 30\n")
                    self.assertEqual(process.wait(timeout=3), 0)
                finally:
                    if process.poll() is None:
                        process.kill()

    def test_workspace_rejects_symlink(self):
        import runpy
        start_dir = runpy.run_path(str(HELPER))["start_dir"]
        with tempfile.TemporaryDirectory() as home, tempfile.TemporaryDirectory() as other:
            (Path(home) / ".aether").symlink_to(other, target_is_directory=True)
            with self.assertRaises(ValueError):
                start_dir(home)

    def test_does_not_start_the_shell_for_an_unverified_listener(self):
        with tempfile.TemporaryDirectory() as home, socket.socket() as listener:
            listener.bind(("127.0.0.1", 0))
            listener.listen(1)
            listener.settimeout(5)
            code = (
                "import runpy,sys; runpy.run_path(sys.argv[1])['bridge']("
                "int(sys.argv[2]),bytes.fromhex(sys.argv[3]),sys.argv[4],'/bin/bash')"
            )
            with subprocess.Popen(
                [sys.executable, "-c", code, str(HELPER), str(listener.getsockname()[1]),
                 secrets.token_bytes(32).hex(), home],
                stdout=subprocess.PIPE, stderr=subprocess.PIPE,
            ) as process:
                try:
                    with listener.accept()[0] as peer:
                        peer.settimeout(5)
                        peer.sendall(bytes(32))
                        self.assertEqual(peer.recv(4096), b"")
                    _, stderr = process.communicate(timeout=3)
                    self.assertNotEqual(process.returncode, 0)
                    self.assertIn(b"unauthenticated Aether terminal", stderr)
                finally:
                    if process.poll() is None:
                        process.kill()


if __name__ == "__main__":
    unittest.main()
