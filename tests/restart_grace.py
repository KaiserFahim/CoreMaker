"""Run, then stop the isolated backend. Expects a 12-second restart grace."""
import time
import sys
from ping import ping

expected = int(sys.argv[1]) if len(sys.argv) > 1 else 5
proxy_port = int(sys.argv[2]) if len(sys.argv) > 2 else 25597
baseline = ping('127.0.0.1', proxy_port)['players']['online']
assert baseline == expected, (baseline, expected)
print(f'Baseline: {baseline}', flush=True)
deadline = time.monotonic() + 60
while True:
    try:
        ping('127.0.0.1', 25595)
    except (ConnectionError, OSError):
        break
    assert time.monotonic() < deadline, 'Backend was not stopped within 60 seconds'
    time.sleep(0.2)
print('Backend stopped; measuring grace', flush=True)
started = time.monotonic()
results = []
for at in (2, 5, 9, 16):
    time.sleep(max(0, at - (time.monotonic() - started)))
    count = ping('127.0.0.1', proxy_port)['players']['online']
    results.append((at, count))
    print(f'{at}s: {count}', flush=True)
assert results[0][1] == expected and results[1][1] == expected, results
assert results[-1][1] == 0, results
print('PASS: restart grace retains public bot count, then expires', flush=True)
