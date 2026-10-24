package dev.coremaker.paper;

import dev.coremaker.shared.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** All Redis I/O runs on one worker; the server thread sees immutable snapshots. */
public final class NetworkBridge implements AutoCloseable {
    private final RedisClient redis;
    private final ScheduledExecutorService worker;
    private final String prefix, server, owner;
    private final long leaseMillis, graceMillis;
    private final Consumer<String> log;
    private volatile List<BotIdentity> bots = List.of();
    private volatile Set<UUID> lost = Set.of();
    private volatile long lastSuccess;
    private volatile boolean closed;
    private boolean warned;
    private final Map<UUID, Long> pendingClaims = new HashMap<>();
    public NetworkBridge(Settings s, Consumer<String> log) {
        redis = new RedisClient(s.config.getString("bridge.redis-url")); this.log = log;
        server = s.server; prefix = "coremaker:" + s.network + ":"; owner = server + "#" + UUID.randomUUID();
        leaseMillis = s.config.getLong("bridge.lease-seconds") * 1000; graceMillis = s.config.getLong("bridge.restart-grace-seconds") * 1000;
        worker = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "CoreMaker-bridge"); t.setDaemon(true); return t; });
        worker.scheduleWithFixedDelay(this::publish, 0, s.config.getLong("bridge.publish-interval-seconds"), TimeUnit.SECONDS);
    }
    public void snapshot(List<BotIdentity> bots) { this.bots = List.copyOf(bots); }
    public boolean safe() { return lastSuccess > 0 && System.nanoTime() - lastSuccess < (leaseMillis - 2000) * 1_000_000; }
    public Set<UUID> lost() { return lost; }
    public CompletableFuture<Boolean> claim(BotIdentity b) {
        var result = new CompletableFuture<Boolean>();
        if (closed || !safe()) { result.complete(false); return result; }
        try { worker.execute(() -> {
            try { boolean ok = !closed && redis.claim(prefix + "owner:" + b.id(), owner, leaseMillis); if (ok) pendingClaims.put(b.id(), System.nanoTime()); result.complete(ok); }
            catch (Exception e) { result.completeExceptionally(new IOException("Redis unavailable; bot was not spawned")); }
        }); } catch (RejectedExecutionException e) { result.complete(false); }
        return result;
    }
    public void release(UUID id) {
        if (!closed) try { worker.execute(() -> { try { pendingClaims.remove(id); redis.release(prefix + "owner:" + id, owner); } catch (IOException ignored) {} }); } catch (RejectedExecutionException ignored) {}
    }
    private void publish() {
        if (closed) return;
        try {
            if (!redis.claim(prefix + "server-owner:" + server, owner, leaseMillis)) throw new IOException("Duplicate server-name: " + server);
            List<BotIdentity> active = bots; Set<UUID> lostNow = new HashSet<>();
            for (BotIdentity b : active) {
                pendingClaims.remove(b.id());
                if (!redis.claim(prefix + "owner:" + b.id(), owner, leaseMillis)) lostNow.add(b.id());
            }
            // Cover skin lookup/spawn scheduling without exposing not-yet-online bots.
            var it = pendingClaims.entrySet().iterator();
            while (it.hasNext()) { var entry = it.next(); if (System.nanoTime() - entry.getValue() > 15_000_000_000L) { redis.release(prefix + "owner:" + entry.getKey(), owner); it.remove(); } else redis.claim(prefix + "owner:" + entry.getKey(), owner, leaseMillis); }
            lost = Set.copyOf(lostNow);
            String payload = new Snapshot(server, owner, active.stream().filter(b -> !lostNow.contains(b.id())).toList()).encode();
            redis.set(prefix + "roster:" + server, payload, leaseMillis + Math.max(1, graceMillis));
            redis.set(prefix + "live:" + server, payload, leaseMillis);
            lastSuccess = System.nanoTime();
            if (warned) { log.accept("Redis bridge reconnected."); warned = false; }
        } catch (Exception e) { if (!warned) { log.accept("Bridge unavailable or server-name already in use. Bot creation pauses until it recovers. Check Redis and unique server-name settings."); warned = true; } redis.close(); }
    }
    public String status() { return safe() ? "Connected" : "Waiting for Redis / lease"; }
    @Override public void close() {
        closed = true;
        var finalBots = bots;
        Future<?> finish = worker.submit(() -> {
            try {
                if (owner.equals(redis.get(prefix + "server-owner:" + server))) {
                    redis.set(prefix + "roster:" + server, new Snapshot(server, owner, finalBots).encode(), Math.max(1, graceMillis));
                    redis.command("DEL", prefix + "live:" + server);
                    redis.release(prefix + "server-owner:" + server, owner);
                    for (BotIdentity b : finalBots) redis.release(prefix + "owner:" + b.id(), owner);
                    for (UUID id : pendingClaims.keySet()) redis.release(prefix + "owner:" + id, owner);
                }
            } catch (IOException ignored) {} finally { redis.close(); }
        });
        try { finish.get(4, TimeUnit.SECONDS); } catch (Exception ignored) {} finally { worker.shutdownNow(); redis.close(); }
    }
}
