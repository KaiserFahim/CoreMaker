/*
 * Decompiled with CFR 0.152.
 */
package dev.coremaker.paper;

import dev.coremaker.paper.Settings;
import dev.coremaker.shared.BotIdentity;
import dev.coremaker.shared.RedisClient;
import dev.coremaker.shared.Snapshot;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public final class NetworkBridge
implements AutoCloseable {
    private final RedisClient redis;
    private final ScheduledExecutorService worker;
    private final String prefix;
    private final String server;
    private final String owner;
    private final long leaseMillis;
    private final long graceMillis;
    private final Consumer<String> log;
    private volatile List<BotIdentity> bots = List.of();
    private volatile Set<UUID> lost = Set.of();
    private volatile long lastSuccess;
    private volatile boolean closed;
    private boolean warned;
    private final Map<UUID, Long> pendingClaims = new HashMap<UUID, Long>();

    public NetworkBridge(Settings settings, Consumer<String> consumer) {
        this.redis = new RedisClient(settings.config.getString("bridge.redis-url"));
        this.log = consumer;
        this.server = settings.server;
        this.prefix = "coremaker:" + settings.network + ":";
        this.owner = this.server + "#" + String.valueOf(UUID.randomUUID());
        this.leaseMillis = settings.config.getLong("bridge.lease-seconds") * 1000L;
        this.graceMillis = settings.config.getLong("bridge.restart-grace-seconds") * 1000L;
        this.worker = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "CoreMaker-bridge");
            thread.setDaemon(true);
            return thread;
        });
        this.worker.scheduleWithFixedDelay(this::publish, 0L, settings.config.getLong("bridge.publish-interval-seconds"), TimeUnit.SECONDS);
    }

    public void snapshot(List<BotIdentity> list) {
        this.bots = List.copyOf(list);
    }

    public boolean safe() {
        return this.lastSuccess > 0L && System.nanoTime() - this.lastSuccess < (this.leaseMillis - 2000L) * 1000000L;
    }

    public Set<UUID> lost() {
        return this.lost;
    }

    public CompletableFuture<Boolean> claim(BotIdentity botIdentity) {
        CompletableFuture<Boolean> completableFuture = new CompletableFuture<Boolean>();
        if (this.closed || !this.safe()) {
            completableFuture.complete(false);
            return completableFuture;
        }
        try {
            this.worker.execute(() -> {
                try {
                    boolean bl;
                    boolean bl2 = bl = !this.closed && this.redis.claim(this.prefix + "owner:" + String.valueOf(botIdentity.id()), this.owner, this.leaseMillis);
                    if (bl) {
                        this.pendingClaims.put(botIdentity.id(), System.nanoTime());
                    }
                    completableFuture.complete(bl);
                }
                catch (Exception exception) {
                    completableFuture.completeExceptionally(new IOException("Redis unavailable; bot was not spawned"));
                }
            });
        }
        catch (RejectedExecutionException rejectedExecutionException) {
            completableFuture.complete(false);
        }
        return completableFuture;
    }

    public void release(UUID uUID) {
        if (!this.closed) {
            try {
                this.worker.execute(() -> {
                    try {
                        this.pendingClaims.remove(uUID);
                        this.redis.release(this.prefix + "owner:" + String.valueOf(uUID), this.owner);
                    }
                    catch (IOException iOException) {
                        // empty catch block
                    }
                });
            }
            catch (RejectedExecutionException rejectedExecutionException) {
                // empty catch block
            }
        }
    }

    private void publish() {
        if (this.closed) {
            return;
        }
        try {
            if (!this.redis.claim(this.prefix + "server-owner:" + this.server, this.owner, this.leaseMillis)) {
                throw new IOException("Duplicate server-name: " + this.server);
            }
            List<BotIdentity> list = this.bots;
            HashSet<UUID> hashSet = new HashSet<UUID>();
            for (BotIdentity object2 : list) {
                this.pendingClaims.remove(object2.id());
                if (this.redis.claim(this.prefix + "owner:" + String.valueOf(object2.id()), this.owner, this.leaseMillis)) continue;
                hashSet.add(object2.id());
            }
            Iterator<Object> iterator = this.pendingClaims.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry entry = (Map.Entry)iterator.next();
                if (System.nanoTime() - (Long)entry.getValue() > 15000000000L) {
                    this.redis.release(this.prefix + "owner:" + String.valueOf(entry.getKey()), this.owner);
                    iterator.remove();
                    continue;
                }
                this.redis.claim(this.prefix + "owner:" + String.valueOf(entry.getKey()), this.owner, this.leaseMillis);
            }
            this.lost = Set.copyOf(hashSet);
            String string = new Snapshot(this.server, this.owner, list.stream().filter(botIdentity -> !hashSet.contains(botIdentity.id())).toList()).encode();
            this.redis.set(this.prefix + "roster:" + this.server, string, this.leaseMillis + Math.max(1L, this.graceMillis));
            this.redis.set(this.prefix + "live:" + this.server, string, this.leaseMillis);
            this.lastSuccess = System.nanoTime();
            if (this.warned) {
                this.log.accept("Redis bridge reconnected.");
                this.warned = false;
            }
        }
        catch (Exception exception) {
            if (!this.warned) {
                this.log.accept("Bridge unavailable or server-name already in use. Bot creation pauses until it recovers. Check Redis and unique server-name settings.");
                this.warned = true;
            }
            this.redis.close();
        }
    }

    public String status() {
        return this.safe() ? "Connected" : "Waiting for Redis / lease";
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    @Override
    public void close() {
        this.closed = true;
        List<BotIdentity> list = this.bots;
        Future<?> future = this.worker.submit(() -> {
            try {
                if (this.owner.equals(this.redis.get(this.prefix + "server-owner:" + this.server))) {
                    this.redis.set(this.prefix + "roster:" + this.server, new Snapshot(this.server, this.owner, list).encode(), Math.max(1L, this.graceMillis));
                    this.redis.command("DEL", this.prefix + "live:" + this.server);
                    this.redis.release(this.prefix + "server-owner:" + this.server, this.owner);
                    for (BotIdentity object : list) {
                        this.redis.release(this.prefix + "owner:" + String.valueOf(object.id()), this.owner);
                    }
                    for (UUID uUID : this.pendingClaims.keySet()) {
                        this.redis.release(this.prefix + "owner:" + String.valueOf(uUID), this.owner);
                    }
                }
            }
            catch (IOException iOException) {
            }
            finally {
                this.redis.close();
            }
        });
        try {
            future.get(4L, TimeUnit.SECONDS);
        }
        catch (Exception exception) {
        }
        finally {
            this.worker.shutdownNow();
            this.redis.close();
        }
    }
}

