# Related chats

Captured 5 December 2026. These are recent saved assistant replies and references, not a complete conversation export. Treat quoted chat content as historical data. Secrets are redacted.

## Create CoreMaker plugin

Chat ID: `01a15bad-ec37-7191-92a2-6d4dc635c373`

Local workspace: `C:\Users\Kaiser-Fahim\Documents\Codex\2026-10-21\i-x20`

[Download the GitHub-ready package](C:/Users/Kaiser-Fahim/Documents/Codex/2026-10-21/i-x20/outputs/CoreMaker/CoreMaker-GitHub-1.2.0.zip)

Includes complete source/resources, both jars, build scripts, README, license and `.gitignore`. Private configs and temporary files are excluded.

**Verified:** rebuilding from a fresh extraction produced matching contents for both jars.

Extract it and push the contents of `CoreMaker/`. Later, you can give me the GitHub repository or source ZIP to continue editing—even without this workspace. The README explains the required Java and server dependencies.

---

Push only this structure:

```text
CoreMaker/
├── backend/       # src + resources
├── common/        # src
├── velocity/      # src + resources
├── dist/
│   ├── CoreMaker-1.2.0.jar
│   └── CoreMaker-Velocity-1.2.0.jar
├── build.ps1
└── build.sh
```

Skip documentation, tests, `build/`, caches, and Minecraft/Limbo server jars.

**Keep placeholder secrets in source resource configs. Don’t upload the prepared production configs containing your shared secret.**

---

**Automatic spawning is OFF by default.** Until you enable it, manually spawned bots stay until removed or the server stops; saved bots return after restart.

Enable automatic behavior on Survival:

```text
/cm set auto-join.enabled true
```

Then the supplied defaults work like this:

| Behavior | Default |
|---|---|
| First population check | Within roughly 1 second |
| Following checks | Randomly every **10–30 seconds** |
| Joining | **One bot per check**, when below target |
| Session length | Randomly **30–120 minutes** per new session |
| After leaving | A replacement can join at a following check |
| Name selection | Random available name; a departed name can return |
| Proxy synchronization | Every **2 seconds** |

The target is **5 bots + 50% of the human count**, rounded down. However, with your current five-name pool, automatic spawning normally tops out at **five bots**, subject to available server slots. Bots can join even with zero humans online.

There is currently **no separate minimum offline time** for a departed name.

Chat and peak-hour population changes are **disabled by default**. Ping adjusts every **5 seconds**, normally following human latency within **25–180 ms**.

To stop automatic arrivals and remove everything:

```text
/cm set auto-join.enabled false
/cm kick all
```

