/*
 * Decompiled with CFR 0.152.
 */
package dev.coremaker.paper;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.PropertyMap;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.profile.CraftPlayerProfile;

public final class SkinCache {
    private final ConcurrentHashMap<String, Entry> cache = new ConcurrentHashMap();
    private final ConcurrentHashMap<String, CompletableFuture<PropertyMap>> inFlight = new ConcurrentHashMap();

    public CompletableFuture<GameProfile> profile(UUID uUID, String string, boolean bl, long l) {
        if (!bl) {
            return CompletableFuture.completedFuture(new GameProfile(uUID, string));
        }
        String string2 = string.toLowerCase(Locale.ROOT);
        Entry entry = this.cache.get(string2);
        if (entry != null && System.currentTimeMillis() - entry.time() < l) {
            return CompletableFuture.completedFuture(new GameProfile(uUID, string, entry.properties()));
        }
        if (this.cache.size() > 2000) {
            this.cache.clear();
        }
        CompletableFuture completableFuture = this.inFlight.computeIfAbsent(string2, string3 -> Bukkit.createPlayerProfile((String)string).update().orTimeout(5L, TimeUnit.SECONDS).handle((playerProfile, throwable) -> {
            PropertyMap propertyMap = throwable == null ? ((CraftPlayerProfile)playerProfile).buildGameProfile().properties() : PropertyMap.EMPTY;
            this.cache.put(string2, new Entry(System.currentTimeMillis(), propertyMap));
            return propertyMap;
        }));
        return ((CompletableFuture)completableFuture.whenComplete((propertyMap, throwable) -> this.inFlight.remove(string2))).thenApply(propertyMap -> new GameProfile(uUID, string, propertyMap));
    }

    public void clear() {
        this.cache.clear();
    }

    private record Entry(long time, PropertyMap properties) {
    }
}

