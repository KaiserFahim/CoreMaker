# CoreMaker 1.2.0 validation

Validated in an isolated local environment through 23 October 2026. No production server was changed.

## Current 1.2.0 direct transport results

Direct tests used the supplied Velocity-CTD build with all four supplied Limbo jars, Paper 26.2 build 134 and **Redis stopped**. Main and proxy ran as separate processes on existing loopback game ports. No production endpoint was contacted or changed.

- **32 shared/protocol checks without Redis:** 17 existing shared checks plus 15 direct checks, including request authentication, network/backend isolation, wrong keys, ordinary-host rejection, response signatures, signed grace, tampering, another nonce's reply, invalid identities, example-key rejection and a worst-case 128-bot roster fitting the status text budget. Larger direct rosters are rejected explicitly.
- **36 independent Bukkit consumer checks** passed with five bodyless players, both before and after a Main restart, including the final built backend jar.
- Independent Python implementation verified signed status replies, unchanged normal MOTD, and rejection of wrong keys, wrong network/backend names and expired requests. No shared secret was transmitted in status responses.
- With zero humans online, native proxy diagnostics reported `5 virtual players, API checks 5/5, Velocity getPlayerCount=5, getAllPlayers=5, Direct connected`. `/glist all` and public ping included all five names.
- Removing Ninjaman reduced proxy APIs and `/glist` to four; spawning again restored five.
- In the 12-second test grace, Main shutdown gave public counts `2s: 5`, `5s: 5`, `9s: 5`, `16s: 0`. Native proxy APIs and `/glist` also reached zero. After Main restarted, all five identities and API entries returned automatically.
- The protocol client received all five names without bot body-spawn packets. Inventory menu and native dialog input succeeded and persisted `ping.default=77`.
- Final jars were rebuilt with a 24,000-character direct envelope budget, 128-bot capacity validation and no favicon/player sample in authenticated replies, to fit Paper's 32,767-character status codec. Normal pings remain unchanged. Shared/protocol checks and direct runtime diagnostics were repeated on the final binaries.

DIRECT's per-proxy cache is memory-only. A proxy restart during Main downtime loses retained entries until Main returns. Standard status reachability, synchronized clocks and compatible MOTD listeners are required. The release config points at the supplied production Main address, but reachability between your hosting containers has not been tested remotely. Historical Redis-mode results below remain separate from the current no-Redis run.

## Earlier 1.1.0 environment and results

- Paper 26.2 build 134; Temurin Java 25.0.4.1; Windows 11.
- User-supplied Velocity-CTD 4.1.0-SNAPSHOT git-9882d4c4 b357. Final jars compile against its extracted libraries. Earlier runtime tests also used Velocity 3.5.1 build 615.
- User-supplied LimboAPI 1.1.27-SNAPSHOT git-064398f, LimboAuth 1.1.14, LimboFilter 1.1.19 and LimboReconnect 1.1.7; all loaded in the CTD test proxy.
- Redis 8.10.2 local Windows build. Loopback ports: Main 25595, original proxy 25596, supplied proxy 25597, Redis 6395. Test authentication/forwarding configuration is isolated from production.
- Five names: Ninjaman, AMIR, Astrea, Npro__, Fawaz. Test ping range 50–90ms. Test restart grace 12 seconds; release defaults remain 25–180ms and 180 seconds.

## Passed

- **26 shared/Redis checks:** target arithmetic, caps, ping bounds, midnight windows, network-isolated/case-insensitive identities, snapshot serialization and rejection, Redis round trips, ownership renewal/contention/fencing/expiry and SCAN. Rerun after the final build.
- **36 independent Bukkit consumer checks:** each of five players resolves by name and UUID, appears in world player APIs, has no entity returned by world UUID lookup, is absent from the entity collection and exposes expected ping. The global online API contains five marked bots, and native playtime advances for each without a world body.
- Supplied proxy `/coremakerproxy`: `5 virtual players, API checks 5/5, Velocity getPlayerCount=5, getAllPlayers=5`. Each API check also verifies name/UUID identity, active state, current server, Main's connected-player collection and marker permission.
- Supplied proxy `/glist all`: Main contains the five expected names, total five. Public protocol-776 ping reports five with all five names in its sample. No duplicate count.
- Removing Ninjaman on Main changed proxy APIs, `/glist` and ping to four. Spawning Ninjaman again restored all five. CTD entries remained valid beyond its login-registry timeout.
- List-only protocol client received all five names in player-info packets and **no bot entity-spawn packets**. The operator received the inventory menu and native input dialog, submitted `ping.default=77`, received success and confirmed persistence. This packet-flow test used the original 3.5.1 proxy; native registry tests used the supplied CTD build.
- New configuration defaults persist correctly when upgrading an old config. Menu/dialog edits work after that migration.
- A regular test connection through the supplied proxy entered LimboFilter. Logs confirm it did not join Main; it was not treated as a synthetic authenticated player.
- After Main stopped, public counts were `2s: 5`, `5s: 5`, `9s: 5`, `16s: 0`, with the 12-second test grace. Subsequent CTD diagnostics and `/glist` showed zero virtual/API players.
- Graceful shutdown saved the roster. Subsequent starts restored the five stable identities. Invalid ping ranges retained the prior usable configuration.
- Final backend and companion compile successfully. Backend compilation reports a deprecated Paper quit-event constructor; the current target supports it. Release archives are checked for CRC integrity, expected jar metadata, matching configuration and excluded test/server binaries.

Earlier 1.0.0 body-mode acceptance included 16 independent consumer-plugin checks for join/quit, identity, ping, reload, playtime and death/respawn. These are historical evidence for optional body mode; the 36-check probe is the 1.1.0 list-only acceptance test.

## Limits

No visual Minecraft rendering was inspected. The smoke client checks protocol traffic and successful dialog input, not UI appearance. Signed skin rendering was not visually verified.

The normal connection test confirms entry into the Limbo pipeline; it does not exercise an entire interactive LimboAuth registration/login or production LimboReconnect flow. Synthetic registrations have no real client socket or account database record, and do not fire a complete proxy network-login sequence. Plugins that require those properties or cache only login events can behave differently. This release does not claim universal plugin compatibility.

Production routing, public deployments, arbitrary anticheats, TLS Redis services and the Linux build script were not tested. Supplied jars were used locally only and are not redistributed.

## Reproduce

Run `build.ps1`, then `test.ps1` as described in README.md. Use a separate Redis database for shared tests. `-BuildListOnlyProbe` produces `build/CoreMakerListOnlyProbe.jar`; install only in an isolated Main server with the five default names online and a 50–90ms ping range. Its result appears approximately 13 seconds after enable. The probe is excluded from release jars.

`tests/ping.py HOST PORT` uses Python's standard library. `tests/restart_grace.py 5 25597` expects Main on 25595 and a 12-second grace, waits for Main to stop, then samples retention/expiry. `tests/login_client.py HumanObserver 25596` tests isolated offline login and operator dialogs. That local account must be an operator. `tests/login_client.py HumanGuard 25597 auth-guard` checks entry into the Limbo pipeline; inspect Main logs to confirm it never joined. These are isolated offline protocol clients, not authenticated production clients.

For direct reproduction: `tests/direct_status.py HOST PORT PATH_TO_TEST_SECRET_FILE [NETWORK] [BACKEND]` checks a real Paper endpoint without printing the secret. The local test secret is not bundled.
