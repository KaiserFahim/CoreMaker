# CoreMaker changes

## 1.2.0

- Redis-free DIRECT synchronization over Main's existing Minecraft status port, without extra allocations or human connections.
- Nonce-bound HMAC-SHA256 requests/replies, bounded parsing, signed restart grace and complete roster updates.
- Native proxy APIs and public counts continue to use the existing registry adapter.
- Per-backend in-memory restart retention, expiry, reconnection and invalid-signature cleanup.
- Direct-mode diagnostics and prepared matching configuration for the supplied Main address.
- Existing enabled Redis installations retain REDIS mode when their old config has no mode key.

## 1.1.0

- Default bodyless mode: real player registry entries and tab information without world entities.
- Native Velocity player registry synchronization, including CTD 4.1.0's asynchronous registry and finalized identity locks.
- Proxy API counts, Main server association, name/UUID lookups and public ping; bounded restart retention and cleanup.
- Default names Ninjaman, AMIR, Astrea, Npro__, Fawaz; new `/cm names set` replacement command.
- Human name priority, synthetic-only permission grants and protection against synthetic Lobby transfers.
- Config default migration fix; persisted new defaults and working dialog edits after upgrades.
- Independent list-only API/entity probe and expanded protocol/compatibility checks.
