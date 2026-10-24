# CoreMaker

CoreMaker **1.2.0** creates configurable, bodyless player entries on Paper 26.2 and synchronizes them with Velocity. Players appear in the tested Paper/Velocity player APIs, tab information and public player counts. The DIRECT bridge uses Main's existing Minecraft status port, without Redis, an extra port allocation or an online human connection.

This repository includes **all CoreMaker Java source, plugin resources, both release jars and the build scripts**. It can be downloaded onto a different computer and used to edit and rebuild CoreMaker without the original chat workspace. Java and the compatible Minecraft server distributions are external prerequisites, described below.

## Repository contents

```text
backend/src/          Paper plugin implementation
backend/resources/    plugin.yml, default config.yml and data.yml
common/src/           Shared identities, population rules and bridge protocols
velocity/src/         Velocity companion implementation
velocity/resources/   Companion metadata and default config.properties
dist/
  CoreMaker-1.2.0.jar
  CoreMaker-Velocity-1.2.0.jar
build.ps1             Windows build script
build.sh              Linux/Bash build script
.gitignore            Excludes local compiler/server/editor files
LICENSE               MIT license
README.md             This guide
```

`dist/` is intentionally committed so the repository contains usable release jars. Compiler output and dependency caches are generated under `build/` and are not committed. There are no private deployment configs, passwords, test worlds or third-party server binaries in this repository. Resource configs contain placeholders, which must be configured before enabling the direct bridge.

## Requirements and tested versions

- **Java 25 JDK**, including `java`, `javac` and `jar`.
- **Paper 26.2**, tested with build **134**, initialized once so its `libraries/` and `versions/` directories exist.
- For the companion, **Velocity-CTD 4.1.0-SNAPSHOT git-9882d4c4 b357**, initialized once so its extracted `libraries/` exist beside `velocity.jar`. The player registry adapter also supports the earlier tested Velocity 3.5.1 build 615, but the bundled final jars were compiled against the CTD distribution.
- Internet access for the build script's first download of JetBrains annotations **26.0.2**. Its SHA-256 is pinned and checked in the scripts. It is compile-only and is not bundled in the plugin jars.

The backend uses Paper internals specific to **Minecraft 26.2**. Folia and arbitrary future Minecraft/Velocity versions are not supported automatically. A changed server distribution can require changes to the adapter code. Use the matching distributions for rebuilding this version.

The JDK, initialized Paper/Velocity libraries and third-party plugins are **not stored here**. If those external files are lost, obtain matching distributions and initialize them again before building. If exact future reproduction matters, retain a separate backup of those external distributions. Limbo binaries are not required to compile CoreMaker and are not redistributed.

## Rebuild from a fresh download

Clone this repository, or download and extract its source ZIP. You do not need any CoreMaker compiler output or files from the original development machine. Use a separate local server installation, not a running production checkout, for compilation dependencies.

### Windows / PowerShell

Open PowerShell in the repository root, then run the following with your own paths:

```powershell
./build.ps1 `
  -PaperHome 'D:/CoreMaker-runtime/paper-26.2' `
  -VelocityJar 'D:/CoreMaker-runtime/velocity/velocity.jar' `
  -JavaHome 'C:/path/to/jdk-25'
```

`PaperHome` is the initialized server **directory**, containing `libraries/` and `versions/`. `VelocityJar` points to the matching proxy jar; for a thin distribution, its extracted `libraries/` must remain beside it. `JavaHome` points to the JDK root, not its `bin/` directory. It can be omitted when `JAVA_HOME` already points to the JDK.

To rebuild only the Paper plugin, omit `-VelocityJar`. To rebuild both jars after editing shared code, pass it as shown above.

### Linux / Bash

With Java 25 available on `PATH` or through `JAVA_HOME`, and `curl` and `sha256sum` installed:

```bash
bash ./build.sh /path/to/paper-26.2 /path/to/velocity/velocity.jar
```

The Linux script is provided for rebuilding; it has not been executed on the Windows development host.

Successful builds write or replace these files:

```text
dist/CoreMaker-1.2.0.jar
dist/CoreMaker-Velocity-1.2.0.jar
```

The shipped version is currently specified in both build scripts and both plugin metadata files. If changing the version, keep those four locations consistent.

## Editing the source later

The source and resource files in this repository are the editable implementation. The jars are compiled outputs; you do not need to decompile them.

| Change | Main file or directory |
|---|---|
| Bot joining, leaving, lifetime and roster | `backend/src/dev/coremaker/paper/BotService.java` |
| Commands and Paper events | `backend/src/dev/coremaker/paper/CoreMaker.java` |
| Paper player registration and bodyless mode | `backend/src/dev/coremaker/paper/PaperBot.java` |
| Admin inventory and input dialogs | `backend/src/dev/coremaker/paper/AdminMenu.java` |
| Config validation | `backend/src/dev/coremaker/paper/Settings.java` |
| Default settings and name pool | `backend/resources/config.yml`, `backend/resources/data.yml` |
| Shared direct authentication/wire format | `common/src/dev/coremaker/shared/DirectProtocol.java` |
| Main direct roster responder | `backend/src/dev/coremaker/paper/DirectStatusBridge.java` |
| Proxy synchronization and public ping | `velocity/src/dev/coremaker/velocity/CoreMakerVelocity.java` |
| Direct status polling and restart retention | `velocity/src/dev/coremaker/velocity/DirectStatusPoller.java` |
| Native Velocity player registration | `velocity/src/dev/coremaker/velocity/NativeVelocityRegistry.java` |

To continue with an assistant in a new chat, provide access to this repository or upload a fresh source ZIP and describe the change. Include your exact Paper/Velocity versions and relevant logs. The repository has the CoreMaker implementation and build instructions needed to continue; a future chat may still need access to the external JDK/server dependencies.

After changing code, rebuild, test on a separate server, then replace the appropriate deployed jar while its server is stopped. Rebuild and replace **both** jars if a shared protocol change affects both sides.

## Install and configure DIRECT mode

1. Put `dist/CoreMaker-1.2.0.jar` in the Main backend's `plugins/` directory.
2. Put `dist/CoreMaker-Velocity-1.2.0.jar` in Velocity's `plugins/` directory. Remove older CoreMaker jars before starting either process.
3. Generate configuration once, then stop both processes and edit the generated files. The companion needs valid settings before it can initialize successfully.
4. Set the same private `shared-secret` and `network-id` on Main and Velocity. The secret must be 32–256 characters and must not be the shipped placeholder. Keep the secret only in deployed configuration, outside Git.
5. Use the exact Main backend name from `velocity.toml`, including capitalization. The example below uses **Survival**. Ensure Main has `enable-status=true` in `server.properties`.

Main: `plugins/CoreMaker/config.yml` — merge these fields into the generated configuration:

```yaml
server-name: Survival
network-id: my-network
bridge:
  enabled: true
  mode: DIRECT
  shared-secret: 'REPLACE_WITH_THE_SAME_PRIVATE_RANDOM_SECRET_ON_BOTH_SIDES'
  restart-grace-seconds: 180
```

Velocity: `plugins/coremaker-velocity/config.properties` — use your own Main address:

```properties
bridge-mode=DIRECT
network-id=my-network
servers=Survival
shared-secret=REPLACE_WITH_THE_SAME_PRIVATE_RANDOM_SECRET_ON_BOTH_SIDES
direct.Survival.host=MAIN_SERVER_ADDRESS
direct.Survival.port=MAIN_MINECRAFT_PORT
poll-seconds=2
```

If the endpoint keys are omitted, the companion uses Survival's configured address in `velocity.toml`. Velocity initiates the connection to Main's existing Minecraft port. No additional port is opened, and no bot or human is transferred to Lobby. Existing Limbo authentication and routing remain in place. Optional Redis transport is retained in the source; DIRECT does not require it.

Fully restart both processes after changing bridge identity or connection settings. Velocity startup should report `CoreMaker Velocity ready (DIRECT)`. `/cm status` on Main and `coremakerproxy` in the Velocity console should report `Direct connected` once polling succeeds.

If diagnostics still say `Redis unavailable`, check that version 1.2.0 is loaded, that the **generated companion file** contains `bridge-mode=DIRECT`, and that Velocity was fully restarted. Source resource changes do not automatically overwrite an existing deployed config.

## Basic use and defaults

Backend commands require operator status or `coremaker.admin`:

```text
/coremaker                         Open the menu
/cm spawn Ninjaman                 Spawn one bot
/cm names set Ninjaman,AMIR,Astrea,Npro__,Fawaz
/cm set auto-join.enabled true     Enable automatic population
/cm list                           List bots
/cm verify                         Verify Paper registration and ping
/cm status                         Show population and bridge status
/cm kick all                       Remove bots
```

Automatic population and canned chat are disabled by default. With automatic population enabled, the plugin checks every random 10–30 seconds, adds one bot when below target, and assigns new sessions a random 30–120-minute lifetime. The target is five plus 50% of humans, rounded down, constrained by names, caps and available slots. The initial pool has five names. There is no separate minimum offline duration for a departed name. Disable auto-join before kicking all bots if they should stay off.

Default bodyless mode is `bots.list-only: true`. Ping updates every five seconds. DIRECT synchronization polls every two seconds. Main's last authenticated roster can remain in proxy counts for a 180-second restart grace, then expires if Main stays offline. The proxy cache is memory-only; restarting Velocity while Main is offline loses that cached roster until Main returns. Both hosts need clocks within two minutes and status requests must reach Main. DIRECT supports at most 128 bots per Main; the default configured bot cap is 40.

These are synthetic registered player objects, without real Minecraft client sockets or authenticated accounts. Tested player APIs include them, but plugins depending on private account records, actual network sessions or login-only caches may need integration. Compatibility with every third-party plugin is not guaranteed.

## Upload to GitHub

Upload the contents of this repository folder, including the source/resources, both jars under `dist/`, build scripts, this README, `.gitignore` and `LICENSE`. Do not upload the outer download ZIP, generated `build/` folder, runtime servers or private production configuration.

The repository keeps the editable source and released jars together. After a future change, commit both the edited source and the rebuilt jars if the repository should continue to offer current compiled downloads.

Licensed under MIT; see `LICENSE`.
