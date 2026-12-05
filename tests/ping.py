"""Read a Minecraft Java status response without a game account or third-party modules."""
import json
import socket
import struct
import sys

def varint(n):
    out = bytearray()
    while True:
        b = n & 127
        n >>= 7
        out.append(b | (128 if n else 0))
        if not n:
            return bytes(out)

def read_varint(sock):
    value = 0
    for i in range(5):
        b = sock.recv(1)
        if not b:
            raise EOFError("Connection closed")
        value |= (b[0] & 127) << (7 * i)
        if not b[0] & 128:
            return value
    raise ValueError("Invalid VarInt")

def receive(sock, n):
    data = bytearray()
    while len(data) < n:
        chunk = sock.recv(n - len(data))
        if not chunk:
            raise EOFError("Truncated packet")
        data.extend(chunk)
    return bytes(data)

def ping(host, port, virtual_host=None):
    with socket.create_connection((host, port), timeout=5) as sock:
        address = (virtual_host or host).encode()
        handshake = b"\x00" + varint(0) + varint(len(address)) + address + struct.pack(">H", port) + b"\x01"
        sock.sendall(varint(len(handshake)) + handshake + b"\x01\x00")
        packet_length = read_varint(sock)
        packet_id = read_varint(sock)
        if packet_id != 0 or packet_length > 2_000_000:
            raise ValueError("Invalid status response")
        return json.loads(receive(sock, read_varint(sock)))

if __name__ == "__main__":
    result = ping(sys.argv[1] if len(sys.argv) > 1 else "127.0.0.1", int(sys.argv[2]) if len(sys.argv) > 2 else 25565)
    print(json.dumps({"version": result.get("version"), "players": result.get("players")}, indent=2))
