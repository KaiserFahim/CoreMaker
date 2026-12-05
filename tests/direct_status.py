"""Independent HMAC/status consumer. Pass a local test secret file; it is never printed."""
import hashlib
import hmac
import json
import secrets
import sys
import time
from pathlib import Path
from ping import ping

host, port = sys.argv[1], int(sys.argv[2])
key = Path(sys.argv[3]).read_text().strip()
network = sys.argv[4] if len(sys.argv) > 4 else 'my-network'
backend = sys.argv[5] if len(sys.argv) > 5 else 'main'

def signed_host(secret=key, net=network, server=backend, timestamp=None):
    request_id = str(int(time.time()) if timestamp is None else timestamp) + '.' + secrets.token_hex(16)
    signature = hmac.new(secret.encode(), f'request|{net}|{server}|{request_id}'.encode(), hashlib.sha256).hexdigest()
    return f'cm2.{request_id}.{signature[:32]}.{signature[32:]}.invalid', request_id

def description(result):
    value = result.get('description', '')
    def text(v):
        if isinstance(v, str): return v
        if isinstance(v, list): return ''.join(text(x) for x in v)
        return v.get('text', '') + text(v.get('extra', []))
    return text(value)

normal = description(ping(host, port))
assert not normal.startswith('CM2|') and key not in normal
challenge, request_id = signed_host()
reply = description(ping(host, port, challenge))
parts = reply.split('|')
assert len(parts) == 5 and parts[0] == 'CM2' and parts[1] == request_id
expected = hmac.new(key.encode(), f'response|{network}|{backend}|{"|".join(parts[:4])}'.encode(), hashlib.sha256).hexdigest()
assert hmac.compare_digest(parts[4], expected)
assert key not in reply and parts[3]
for label, kwargs in [('wrong key', {'secret':key+'wrong'}), ('wrong network', {'net':'other-network'}), ('wrong backend', {'server':'lobby'}), ('expired request', {'timestamp':int(time.time())-600})]:
    challenge, _ = signed_host(**kwargs)
    result = description(ping(host, port, challenge))
    assert not result.startswith('CM2|'), label
    assert result == normal, (label, 'ordinary MOTD changed')
    print('PASS:', label, 'did not expose direct roster')
print('PASS: valid response signature and challenge binding; normal MOTD unchanged; key not transmitted')
