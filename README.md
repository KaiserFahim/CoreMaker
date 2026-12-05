# CoreMaker 1.2.0

CoreMaker creates **bodyless registered players** on Paper 26.2 and mirrors them into Velocity's player registry. They appear in Bukkit online/world player APIs, tab information, Velocity player APIs, `/glist`, and public server-list counts. Default `bots.list-only: true` keeps them outside the world entity manager.

Initial configurable names: **Ninjaman, AMIR, Astrea, Npro__, Fawaz**.

This independent implementation uses public UltraSpoof behavior descriptions. No UltraSpoof binaries or implementation code are included. This focused edition provides population, ping, administration and proxy synchronization rather than the entire Pro feature set.

## Direct connection for a game panel

**No Redis, database, extra port allocation or online human is required.** Velocity polls an authenticated roster over Main's existing Minecraft status port. Main must have `enable-status=true` in `server.properties` (normally enabled). Signed requests receive a signed roster; ordinary public pings keep their normal MOTD. Both hosts' clocks must be within two minutes.

The tailored ZIP includes matching configuration in `Main/plugins/CoreMaker/config.yml` and `Velocity/plugins/coremaker-velocity/config.properties`, using one generated private shared secret. Main is `79.127.235.182:12015`; Velocity is `15.235.215.228:5555`. Only Main's address belongs in the direct endpoint: Velocity initiates outbound requests to Main. No listener is added on either process.

Merge the supplied bridge settings into existing files, preserving other preferences and `data.yml`. The secret must match exactly. Do not use the example placeholder below. Your exact backend name is `Survival`, as shown in `velocity.toml`.

```yaml
# Main plugins/CoreMaker/config.yml
server-name: Survival
network-id: my-network
bridge:
  enabled: true
  mode: DIRECT
  shared-secret: 'YOUR_MATCHING_PRIVATE_SECRET_AT_LEAST_32_CHARACTERS'
  restart-grace-seconds: 180
```

```properties
# Velocity plugins/coremaker-velocity/config.properties
bridge-mode=DIRECT
network-id=my-network
servers=Survival
shared-secret=YOUR_MATCHING_PRIVATE_SECRET_AT_LEAST_32_CHARACTERS
direct.Survival.host=79.127.235.182
direct.Survival.port=12015
poll-seconds=2
```

If the backend name differs, update `server-name`, `servers` and `direct.<name>.host/port` consistently. Without explicit endpoint keys, the companion uses the backend address from `velocity.toml`. Standard Minecraft status requests must reach Paper; an existing firewall/status filtering service may need to allow them from the proxy host.

After replacing both jars and saving settings, fully restart both processes. `/cm status` and `/coremakerproxy` should report `Direct connected`. In-game bot commands stay the same.

Direct mode supports up to **128 bots per Main** to fit standard status packet limits; the default cap is 40. It publishes complete immutable rosters, without Redis leases. Use one owning Main per configured name. Player registries retain their identity collision checks. Confirmed empty/removal snapshots remove entries on the next poll. When Main is unreachable, the last authenticated roster remains for Main's signed restart grace and then expires. Expiry is checked at poll completion; timeouts can add a few seconds. Wrong-signature replies discard that backend's cache immediately. If Velocity restarts while Main is offline, it has no retained roster until Main returns.

The following installation examples describe the optional Redis transport. Use the DIRECT settings above for your game panel.

## Installation

Your network is `Velocity → Lobby → Main`, with Limbo authentication/filtering/reconnects. Install the backend only on Main and the companion on Velocity. CoreMaker performs no Lobby transfers. Existing human routing remains in place.

Use **Paper 26.2 with Java 25** on Main and Java 25 for the companion. The backend is version specific; Folia is unsupported. The companion was built and tested against your **Velocity-CTD 4.1.0-SNAPSHOT git-9882d4c4 b357**, with all four supplied Limbo jars loaded. Earlier testing also covered Velocity 3.5.1 build 615. Native registry integration can require an adapter update for future proxy versions.

See INSTALL.md for upgrade steps. Stop Main and Velocity, remove old CoreMaker jars, and install `CoreMaker-1.2.0.jar` on Main and `CoreMaker-Velocity-1.2.0.jar` on Velocity. Use the supplied DIRECT configuration for your panel, or configure optional Redis while stopped.

Main, `plugins/CoreMaker/config.yml`:

```yaml
server-name: main                 # Exact backend name from velocity.toml
network-id: my-network
bots:
  list-only: true
bridge:
  enabled: true
  mode: REDIS
  redis-url: 'redis://:PASSWORD@REDIS_HOST:6379/0'
  publish-interval-seconds: 2
  lease-seconds: 15
  restart-grace-seconds: 180
```

Velocity, `plugins/coremaker-velocity/config.properties`:

```properties
network-id=my-network
bridge-mode=REDIS
redis-url=redis://:PASSWORD@REDIS_HOST:6379/0
servers=main
poll-seconds=2
minimum-max-players=100
sample-size=12
real-count-for-ips=
max-virtual-players=1000
bot-permissions=coremaker.bot
```

Use the same Redis database and network ID. Each backend needs a unique `server-name`. Percent-encode reserved credential characters in the URI. Redis ACL users and TLS (`rediss://`, with hostname verification) are supported. Credentials stay out of menu inputs. Existing forwarding, forced hosts and Limbo settings need no changes.

Restart both processes. `/coremaker` opens the operator menu (`coremaker.admin`). Run `/cm spawn Ninjaman`, or enable automatic arrivals with `/cm set auto-join.enabled true`. The default target is five plus 50% of humans, constrained by names, limits and human slot reservations. Auto-join and simple chat start disabled. Manual backend spawning works without Redis; **proxy registration requires DIRECT or REDIS synchronization**.

On upgrades, `/cm names set Ninjaman,AMIR,Astrea,Npro__,Fawaz` replaces the pool and removes managed bots outside it. New installs already use these names. Missing configuration defaults are merged on startup. Changing `bots.list-only` requires a restart.

## Registration and restart behavior

Main registers list-only players in its global/name/UUID registries and world player list. They fire Bukkit join/quit events, advance native playtime and expose configurable `Player#getPing()`. They stay outside the world entity collection. Player-info packets show names and latency without body-spawn packets. Teleport requests for list-only bots are cancelled to keep them outside world tracking. Positions and skins provide metadata; body movement/death settings apply only to optional body mode.

The companion creates synthetic native `ConnectedPlayer` entries. Verified APIs include `ProxyServer#getPlayerCount()`, `getAllPlayers()`, name/UUID lookups, `Player#getCurrentServer()` and Main's `RegisteredServer#getPlayersConnected()`. Ping uses the registered population, counting bots once. `/coremakerproxy` checks these properties and bridge state. In-game access requires `coremaker.proxy.admin`; the console is allowed.

Only synthetic entries receive `bot-permissions`, default `coremaker.bot`. They have no network login and do not create LimboAuth accounts. Ordinary connections still enter the Limbo pipeline. Human logins take priority over matching bot names.

In REDIS mode, expiring ownership leases and full snapshots synchronize identities. A Redis failure pauses new backend bots and removes existing ones before ownership expires; identities return from the restore queue when Redis recovers. In DIRECT mode, backend bots keep running while the proxy is offline, and the proxy uses the bounded cache described above.

When Main stops, it saves its roster and releases leases. Velocity retains synthetic Main entries for the configured grace (default 180 seconds), including API and ping counts. They expire if Main stays offline. Main restores the same UUID/name/IP/port identities on startup. No backend objects exist while Main is stopped. CoreMaker does not override human fallback routing.

## Configuration and commands

`config.yml` holds settings. `data.yml` holds names, IPs, weighted locations, roster and playtime. Inventory menus and native Paper dialogs edit validated settings. Invalid edits preserve old values. Bridge identity/transport and list-only mode require restart; other settings support `/cm reload`.

Features include human slot reservations, population caps, whitelist/banned-name controls, stable network-scoped UUIDs, name-based skin caching, synthetic IPs/ports, join/quit messages and commands, weighted locations, configured or human-matched ping, bounded ping variation, timed arrivals/departures, session lifetimes and timezone-aware population windows. Optional canned chat uses the Bukkit chat pipeline. Premium name harvesting, AI addons, fake donations/votes, MySQL transport, BungeeCord and hub adoption are outside this edition.

All backend commands require `coremaker.admin`. `/cm` and `/cmaker` alias `/coremaker`.

```text
/cm                                  Open menu
/cm spawn [name] [ip]                 Spawn at weighted point/world spawn
/cm here [name] [ip]                  Use current position
/cm kick <name|all>                   Remove bots and pending joins
/cm list                             List bots and ping
/cm status                           Population, target and bridge
/cm verify                           Check Paper registration and ping
/cm names set <name1,name2,...>       Replace pool; prune old bots
/cm names add <name1,name2,...>       Add names
/cm names remove <name1,name2,...>    Remove pool names
/cm import <name1,name2,...>          Alias for adding names
/cm generate-names <1..1000>          Generate names locally
/cm generate-ips <1..1000>            Generate documentation-range IPs
/cm location add <name> [weight]     Save current position
/cm location remove <name>           Remove point
/cm location list                    List points
/cm set <path> <value>               Validate/save setting
/cm edit <path>                      Open native input dialog
/cm answer <value|cancel>            Answer menu input
/cm reload                           Reload normal settings and data
```

Examples: `/cm set ping.mode CONFIGURED`, `/cm set ping.min 35`, `/cm set ping.max 120`. Disable auto-join before `/cm kick all` to keep bots off. Manual spawning accepts names outside the pool; automatic spawning uses the pool.

## Compatibility limits

These are synthetic player objects with memory-backed connections, without real clients or authenticated accounts. The tested APIs include them. Other plugins may keep event-only caches, inspect sockets, require account records, transfer players or send login-specific packets; those paths may need integration. Registration does not simulate a complete network login. A proxy kick can be reconciled from an unchanged backend snapshot; use `/cm kick` on Main for persistent removal.

All supplied Limbo plugins loaded during testing. A normal connection entered LimboFilter and did not join Main. This is not a complete interactive LimboAuth login or production routing test. Human authentication permissions are unchanged. Visual Minecraft rendering, arbitrary third-party anticheats, production Redis TLS endpoints and future proxy builds were not tested.

## Build and tests

Use Java 25 and initialized server distributions. Maven/Gradle are unnecessary. Scripts compile against installed Paper/Velocity classes and download checksum-pinned JetBrains annotations 26.0.2 for compilation only. It is not a runtime dependency. Server distributions and supplied Limbo binaries are not bundled.

```powershell
./build.ps1 -PaperHome 'D:/paper-26.2' -VelocityJar 'D:/velocity/velocity.jar' -JavaHome 'C:/path/to/jdk-25'
./test.ps1 -PaperHome 'D:/paper-26.2' -RedisUrl 'redis://127.0.0.1:6379/15' -JavaHome 'C:/path/to/jdk-25' -BuildListOnlyProbe
```

Start Paper and the thin Velocity distribution once to populate library folders, then stop before building. `-VelocityJar` is optional for backend-only builds. Output goes to `dist/`. Linux: `bash ./build.sh /path/to/initialized-paper-26.2 /path/to/velocity.jar`, with Java 25, curl and sha256sum. The Linux script was not run on this Windows host.

`-BuildListOnlyProbe` creates a separate consumer plugin for an isolated server with the five default names and 50–90ms ping range. It checks APIs, absent world entities and advancing playtime. Older `-BuildProbe` exercises optional body mode with the original three sample names. Neither probe is in release jars. See TESTING.md.

## References

- [UltraSpoof public features and update logs](https://builtbybit.com/resources/ultraspoof-pro-powerful-growth-plugin.50116/)
- [Public UltraSpoof documentation](https://zeltuv.notion.site/new-ultraspoof)
- [Paper 26.2 status-client API](https://jd.papermc.io/paper/26.2/com/destroystokyo/paper/network/NetworkClient.html)
- [Paper requirements](https://docs.papermc.io/paper/getting-started/)
- [LimboAuth source](https://github.com/Elytrium/LimboAuth), consulted for login hooks; not redistributed here.

CoreMaker is not affiliated with UltraSpoof, Zeltuv, Mojang, Microsoft or PaperMC.
