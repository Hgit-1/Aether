"""Aether's authorized Termux-side PTY client. Connects only to IPv4 loopback."""
import errno
import fcntl
import hmac
import os
import pty
import select
import signal
import socket
import struct
import sys
import termios
import time

SHELL = "/data/data/com.termux/files/usr/bin/bash"
HOME = "/data/data/com.termux/files/home"
WORKSPACE = ".aether/workspace"


def exact(sock, count):
    data = bytearray()
    while len(data) < count:
        block = sock.recv(count - len(data))
        if not block:
            raise EOFError()
        data.extend(block)
    return bytes(data)


def size_packet(payload):
    if len(payload) != 8:
        raise ValueError("invalid resize")
    cols, rows, width, height = struct.unpack("!4H", payload)
    if not (1 <= cols <= 1000 and 1 <= rows <= 1000):
        raise ValueError("invalid dimensions")
    return struct.pack("4H", rows, cols, width, height)


def start_dir(home):
    canonical_home = os.path.realpath(home)
    current = canonical_home
    for child in WORKSPACE.split("/"):
        current = os.path.join(current, child)
        try:
            os.mkdir(current, 0o700)
        except FileExistsError:
            pass
        if not os.path.isdir(current) or os.path.realpath(current) != current:
            raise ValueError("Termux workspace must not be a symlink")
    return current


def finish_child(pid):
    if not pid:
        return
    for signum in (signal.SIGHUP, signal.SIGKILL):
        try:
            if os.waitpid(pid, os.WNOHANG)[0]:
                return
            os.killpg(pid, signum)
        except (ProcessLookupError, ChildProcessError):
            return
        if signum == signal.SIGHUP:
            for _ in range(5):
                time.sleep(.02)
                try:
                    if os.waitpid(pid, os.WNOHANG)[0]:
                        return
                except ChildProcessError:
                    return
    try:
        os.waitpid(pid, 0)
    except ChildProcessError:
        pass


def bridge(port, secret, home=HOME, shell=SHELL):
    cwd = start_dir(home)
    child = None
    fd = None
    try:
        with socket.create_connection(("127.0.0.1", port), timeout=8) as peer:
            server = hmac.digest(secret, b"aether-termux-server-v1", "sha256")
            if not hmac.compare_digest(exact(peer, len(server)), server):
                raise ValueError("unauthenticated Aether terminal")
            peer.sendall(hmac.digest(secret, b"aether-termux-client-v1", "sha256"))
            # Do not spawn any shell while the requested terminal tab is still being measured.
            kind, length = struct.unpack("!BH", exact(peer, 3))
            if kind != 2 or length != 8:
                raise ValueError("Termux terminal requires size before launch")
            initial_size = size_packet(exact(peer, length))
            # Synchronize via pipe so the first prompt and commands see the real dimensions.
            start_read, start_write = os.pipe()
            child, fd = pty.fork()
            if child == 0:
                try:
                    os.close(start_write)
                    peer.close()
                    if os.read(start_read, 1) != b"1":
                        os._exit(1)
                    os.close(start_read)
                    os.chdir(cwd)
                    env = os.environ.copy()
                    env.update(HOME=home, TERM="xterm-256color", PS1=r"termux:\w\$ ")
                    # Explicitly open a shell, but do not run login/startup commands automatically.
                    os.execve(shell, [shell, "--noprofile", "--norc", "-i"], env)
                finally:
                    os._exit(1)
            os.close(start_read)
            try:
                fcntl.ioctl(fd, termios.TIOCSWINSZ, initial_size)
                os.write(start_write, b"1")
            finally:
                os.close(start_write)
            peer.settimeout(None)
            os.set_blocking(fd, False)
            pending = bytearray()
            while True:
                readable, writable, _ = select.select((peer, fd), (fd,) if pending else (), ())
                if peer in readable:
                    kind, length = struct.unpack("!BH", exact(peer, 3))
                    if kind == 1 and 0 < length <= 4096:
                        if len(pending) + length > 65_536:
                            raise ValueError("Termux terminal input queue full")
                        pending.extend(exact(peer, length))
                    elif kind == 2 and length == 8:
                        fcntl.ioctl(fd, termios.TIOCSWINSZ, size_packet(exact(peer, length)))
                    else:
                        raise ValueError("unsupported Termux terminal frame")
                if fd in writable:
                    try:
                        del pending[:os.write(fd, pending)]
                    except BlockingIOError:
                        pass
                if fd in readable:
                    try:
                        data = os.read(fd, 4096)
                    except BlockingIOError:
                        continue
                    except OSError as error:
                        if error.errno == errno.EIO:
                            break
                        raise
                    if not data:
                        break
                    # An unreading/disconnected UI does not leave a shell stuck in sendall.
                    peer.settimeout(8)
                    peer.sendall(data)
                    peer.settimeout(None)
    except (EOFError, BrokenPipeError, ConnectionResetError):
        pass
    finally:
        if fd is not None and child:
            os.close(fd)
        finish_child(child)


if __name__ == "__main__":
    try:
        port = int(sys.argv[1])
        secret = bytes.fromhex(sys.argv[2])
        if not (1 <= port <= 65535 and len(secret) == 32):
            raise ValueError("invalid local transport")
        bridge(port, secret)
    except (OSError, ValueError) as error:
        print("Aether Termux terminal: " + str(error), file=sys.stderr)
        sys.exit(72)
