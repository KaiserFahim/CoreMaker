"""Minimal offline protocol-776 smoke client for the isolated Paper 26.2 test server.
It tests the login/configuration path and receives tab/menu/dialog packets; it does not render a game UI.
"""
import io
import socket
import struct
import sys
import time
import uuid
import zlib
from ping import varint, read_varint, receive

name = sys.argv[1] if len(sys.argv) > 1 else 'HumanObserver'
port = int(sys.argv[2]) if len(sys.argv) > 2 else 25595
guard = len(sys.argv) > 3 and sys.argv[3] == 'auth-guard'
bot_names = ('Ninjaman', 'AMIR', 'Astrea', 'Npro__', 'Fawaz')
import hashlib
bot_ids = {uuid.UUID(bytes=hashlib.md5(('CoreMaker:my-network:' + bot.lower()).encode()).digest(), version=3).bytes for bot in bot_names}
body_spawns = []
compression = False
state = 'login'
play_started = 0
packets = 0
found = set()
menu_seen = False
dialog_seen = False
submitted = False
confirmed = False

def string(value):
    data = value.encode()
    return varint(len(data)) + data

def unpack_int(data):
    value = 0
    for i, b in enumerate(data):
        value |= (b & 127) << (i * 7)
        if not b & 128:
            return value, data[i+1:]
    raise ValueError('Bad VarInt')

with socket.create_connection(('127.0.0.1', port), timeout=3) as sock:
    sock.settimeout(1)
    def send(packet_id, payload=b''):
        wire = varint(packet_id) + payload
        if compression:
            wire = b'\x00' + wire
        sock.sendall(varint(len(wire)) + wire)

    send(0, varint(776) + string('127.0.0.1') + struct.pack('>H', port) + b'\x02')
    send(0, string(name) + uuid.uuid4().bytes)
    deadline = time.monotonic() + 22
    commands = [] if guard else [(4, 'coremaker'), (8, 'coremaker edit ping.default')]
    respawn_sent = False
    while time.monotonic() < deadline:
        if play_started:
            if not respawn_sent and time.monotonic() - play_started > 2:
                send(0x0c, b'\x00')
                respawn_sent = True
            while commands and time.monotonic() - play_started > commands[0][0]:
                _, command = commands.pop(0)
                send(7, string(command))
        try:
            length = read_varint(sock)
            data = receive(sock, length)
        except socket.timeout:
            continue
        except EOFError:
            break
        if compression:
            size, data = unpack_int(data)
            if size:
                data = zlib.decompress(data)
        packet_id, payload = unpack_int(data)
        if state == 'login':
            if packet_id == 3:
                compression = True
            elif packet_id == 2:
                send(3)
                state = 'configuration'
                send(0, string('en_us') + b'\x02\x00\x01\x7f\x01\x00\x01\x00')
            elif packet_id == 0:
                raise AssertionError('Login rejected: ' + repr(payload))
        elif state == 'configuration':
            if packet_id == 14:
                send(7, b'\x00')
            elif packet_id == 4:
                send(4, payload)
            elif packet_id == 3:
                send(3)
                state = 'play'
                play_started = time.monotonic()
                send(0x2c)
                print('PASS: reached play state as ' + name, flush=True)
            elif packet_id == 2:
                raise AssertionError('Configuration rejected: ' + repr(payload[:250]))
        else:
            packets += 1
            if packet_id == 0x2c and len(payload) == 8:
                send(0x1c, payload)
            if b'Control Panel' in payload:
                menu_seen = True
            if b'minecraft:confirmation' in payload and b'paper:dialog_click_callback' in payload:
                dialog_seen = True
                marker = b'\x0b\x00\x02id\x00\x00\x00\x04'
                offset = payload.find(marker)
                if name == 'HumanObserver' and offset >= 0 and not submitted:
                    callback_id = payload[offset + len(marker):offset + len(marker) + 16]
                    nbt = b'\x0a\x0b\x00\x02id\x00\x00\x00\x04' + callback_id + b'\x08\x00\x05value\x00\x0277\x00'
                    # Paper registers newly created callback IDs on its next tick.
                    time.sleep(0.3)
                    send(0x44, string('paper:dialog_click_callback') + varint(len(nbt)) + nbt)
                    submitted = True
            if b'Setting updated.' in payload:
                confirmed = True
            if packet_id == 1:
                _, entity_fields = unpack_int(payload)
                if entity_fields[:16] in bot_ids:
                    body_spawns.append(entity_fields[:16].hex())
            for bot in bot_names:
                if bot.encode() in payload:
                    found.add(bot)
            if b'CoreMaker' in payload:
                print('UI/message packet:', hex(packet_id), payload[:170], flush=True)
    assert play_started, 'Login did not reach game'
    if guard:
        assert packets > 0 and not found, (packets, found)
        print('PASS: ordinary connection reached the Limbo login/filter pipeline; check that it did not join Main', flush=True)
        sys.exit(0)
    assert packets > 20, packets
    assert found, 'Did not receive any bot identity in player-info packets'
    assert not body_spawns, 'Bot bodies were sent to the client: ' + str(body_spawns)
    print('PASS: no bot entity-spawn packets received', flush=True)
    if name == 'HumanObserver':
        assert menu_seen and dialog_seen and submitted and confirmed, (menu_seen, dialog_seen, submitted, confirmed)
        print('PASS: received menu and native dialog; submitted value and server confirmed save', flush=True)
    print('PASS: received', packets, 'game packets; visible bot names:', sorted(found), flush=True)
