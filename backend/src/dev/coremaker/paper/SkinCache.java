package dev.coremaker.paper;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.PropertyMap;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.profile.CraftPlayerProfile;
import java.util.*;
import java.util.concurrent.*;

public final class SkinCache {
    private record Entry(long time, PropertyMap properties) {}
    private final ConcurrentHashMap<String, Entry> cache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, CompletableFuture<PropertyMap>> inFlight = new ConcurrentHashMap<>();
    public CompletableFuture<GameProfile> profile(UUID id, String name, boolean enabled, long ttlMillis) {
        if (!enabled) return CompletableFuture.completedFuture(new GameProfile(id, name));
        String key = name.toLowerCase(Locale.ROOT);
        Entry cached = cache.get(key);
        if (cached != null && System.currentTimeMillis() - cached.time() < ttlMillis) return CompletableFuture.completedFuture(new GameProfile(id, name, cached.properties()));
        // Evict expired data and bound cache size; no Bukkit/world operations on HTTP threads.
        if (cache.size() > 2000) cache.clear();
        var future = inFlight.computeIfAbsent(key, ignored -> Bukkit.createPlayerProfile(name).update().orTimeout(5, TimeUnit.SECONDS)
            .handle((profile, error) -> {
                PropertyMap props = error == null ? ((CraftPlayerProfile) profile).buildGameProfile().properties() : PropertyMap.EMPTY;
                cache.put(key, new Entry(System.currentTimeMillis(), props)); return props;
            }));
        return future.whenComplete((value, error) -> inFlight.remove(key)).thenApply(props -> new GameProfile(id, name, props));
    }
    public void clear() { cache.clear(); }
}
