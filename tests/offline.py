"""Keeps tests on this computer. A model, a robot or a dashboard elsewhere is never contacted, not even with a made-up
key: a test that tries gets the same error as without a network, and the terminal says where it wanted to go."""

import errno
import ipaddress
import socket
import sys

LOCAL = {None, "", "localhost", "testserver"}


def here(host):
    if isinstance(host, bytes):
        host = host.decode()
    if host in LOCAL:
        return True
    try:
        address = ipaddress.ip_address(str(host).split("%")[0])
    except ValueError:
        return False
    return address.is_loopback or address.is_unspecified


def refuse(host):
    print(f"offline: a test wanted to reach {host}", file=sys.stderr, flush=True)


def stay_here():
    """From now on, this process looks up and connects to nothing but itself."""
    look_up, connect, connect_ex = socket.getaddrinfo, socket.socket.connect, socket.socket.connect_ex

    def outside(sock, address):
        # Datagrams between two ends on this computer use its own network address.
        return sock.family != socket.AF_UNIX and sock.type == socket.SOCK_STREAM and not here(address[0])

    def getaddrinfo(host, *args, **kwargs):
        if not here(host):
            refuse(host)
            raise socket.gaierror(socket.EAI_NONAME, "Tests stay on this computer")
        return look_up(host, *args, **kwargs)

    def to(sock, address):
        if outside(sock, address):
            refuse(address[0])
            raise ConnectionRefusedError("Tests stay on this computer")
        return connect(sock, address)

    def to_ex(sock, address):
        if outside(sock, address):
            refuse(address[0])
            return errno.ECONNREFUSED
        return connect_ex(sock, address)

    socket.getaddrinfo, socket.socket.connect, socket.socket.connect_ex = getaddrinfo, to, to_ex
