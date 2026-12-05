# Install CoreMaker 1.2.0 — direct connection

Requires Paper 26.2 and Java 25 on Main; Java 25 on Velocity. This build was tested with your Velocity-CTD 4.1.0 b357 and all four supplied Limbo plugins.

No Redis or additional port is required. Velocity requests the bot roster through Main's existing Minecraft port **79.127.235.182:12015**. Your public proxy address **15.235.215.228:5555** stays unchanged.

1. Stop Main and Velocity. Back up existing CoreMaker files. Remove old CoreMaker jars to avoid duplicate versions.
2. Upload `Main/plugins/CoreMaker-1.2.0.jar` to Main's `plugins/` and `Velocity/plugins/CoreMaker-Velocity-1.2.0.jar` to Velocity's `plugins/`.
3. The ZIP contains prepared config files at `Main/plugins/CoreMaker/config.yml` and `Velocity/plugins/coremaker-velocity/config.properties`. They already share a generated secret and point at your Main address. For an existing installation, copy the Main file's `bridge` block, `server-name` and `network-id` into your existing Main config. Copy/merge the companion config into its existing file. Keep your current `data.yml` and preferences. Fresh installs can use the prepared files directly.
4. Confirm Main's backend name in `velocity.toml`. These prepared files use your exact backend name `Survival`. If yours differs, change Main's `server-name`, companion `servers`, and `direct.Survival.host/port` key names to that exact name. Keep both secrets identical. Leave normal Velocity routing/forwarding and all Limbo settings as they are.
5. Check Main's `server.properties` has `enable-status=true`. Keep `bots.list-only: true` for bodyless players.
6. Start both processes. `/cm status` on Main should show `Direct connected` once the proxy polls it. `/coremakerproxy` on Velocity should show the same and the registered bot/API counts.
7. Use `/cm spawn Ninjaman` for a test. To fill from the configured pool, enable `/cm set auto-join.enabled true`. The five default names are Ninjaman, AMIR, Astrea, Npro__, Fawaz. On an old install, `/cm names set Ninjaman,AMIR,Astrea,Npro__,Fawaz` replaces its pool and removes managed bots outside it. `/coremaker` opens the operator menu.

Only Main and Velocity need CoreMaker. Nobody is transferred to Lobby. Default restart grace is 180 seconds. Counts expire if Main stays offline; if Velocity itself restarts while Main is offline, it cannot recover a cached roster until Main returns.

If diagnostics show `authentication failed`, check Main `bridge.enabled`, DIRECT mode on both sides, matching secret/network/backend names, synchronized host clocks and any MOTD plugin overriding status responses. If `Main unreachable` appears, check the Main endpoint, enable-status and host reachability. Changing bridge settings requires a full process restart.

These remain synthetic registered player objects, without real client sockets or authenticated accounts. Tested player APIs count them; plugins with private account/session checks may need integration. Production network connectivity was not remotely tested. Supplied server/Limbo jars are not redistributed.

Optional Redis transport is retained: choose `mode: REDIS` on Main and `bridge-mode=REDIS` on Velocity, then supply the same Redis URL and network ID. The prepared files select DIRECT.

## Fixing the reported Redis message

`Redis unavailable` means the running companion is in REDIS mode, or an older companion is loaded. In the actual Velocity `plugins/coremaker-velocity/config.properties`, set `bridge-mode=DIRECT`, `servers=Survival`, `direct.Survival.host=79.127.235.182` and `direct.Survival.port=12015`. Set Main `server-name: Survival`, `bridge.enabled: true` and `bridge.mode: DIRECT`. Keep the same private secret/network ID in both files.

Check the startup log loads `coremaker-velocity 1.2.0` and reports `CoreMaker Velocity ready (DIRECT)`. Remove old companion jars and fully restart Velocity after changing the file. Restart Survival after its identity/bridge changes. No changes to Lobby/Event or the normal `try` route are required.

Changing Main's identity from `main` to `Survival` means roster entries saved under the old home name will not automatically restore. Keep `data.yml` for names/playtime and run `/cm spawn Ninjaman` after starting, or enable `/cm set auto-join.enabled true` to refill from the name pool.
