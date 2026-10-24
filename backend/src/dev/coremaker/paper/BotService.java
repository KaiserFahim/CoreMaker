package dev.coremaker.paper;

import dev.coremaker.shared.*;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import org.bukkit.*;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.permissions.PermissionAttachment;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

public final class BotService {
    public static final class Bot {
        public BotIdentity identity;
        public PaperBot.Handle handle;
        public final long expires;
        private long deadSince;
        private PermissionAttachment permission;
        Bot(BotIdentity identity, PaperBot.Handle handle, long expires) { this.identity = identity; this.handle = handle; this.expires = expires; }
    }
    private final CoreMaker plugin;
    private final Map<UUID, Bot> bots = new LinkedHashMap<>();
    private final Map<UUID, BotIdentity> pending = new LinkedHashMap<>();
    private final Deque<BotIdentity> restore = new ArrayDeque<>();
    private final SkinCache skins = new SkinCache();
    private volatile Map<String, UUID> onlineNames = Map.of();
    private final Map<String, Long> humanReservations = new HashMap<>();
    private long ticks, nextAuto, nextRestore;
    private boolean stopping;
    public BotService(CoreMaker plugin) { this.plugin = plugin; }
    public Collection<Bot> all() { return List.copyOf(bots.values()); }
    public List<BotIdentity> identities() { return bots.values().stream().map(b -> b.identity).toList(); }
    public boolean isBot(UUID id) { return bots.containsKey(id) || pending.containsKey(id); }
    public int count() { return bots.size(); }
    public int humans() { return (int) Bukkit.getOnlinePlayers().stream().filter(p -> !isBot(p.getUniqueId())).count(); }
    public int capacity() { return Math.max(0, Math.min(plugin.settings.cap, Bukkit.getMaxPlayers() - humans() - plugin.settings.reserve)); }
    public Bot find(String name) { return bots.values().stream().filter(b -> b.identity.name().equalsIgnoreCase(name)).findFirst().orElse(null); }
    public boolean ownsName(String name) { return onlineNames.containsKey(name.toLowerCase(Locale.ROOT)); }
    public void reserveHuman(String name) { humanReservations.put(name.toLowerCase(Locale.ROOT), System.currentTimeMillis() + 30000); kick(name); }
    private boolean reserved(String name) { return humanReservations.getOrDefault(name.toLowerCase(Locale.ROOT), 0L) > System.currentTimeMillis(); }
    public void restore(List<BotIdentity> roster) {
        for (BotIdentity b : roster) if (b.home().equals(plugin.settings.server) && !restore.stream().anyMatch(x -> x.id().equals(b.id()))) restore.add(b);
    }
    public void saveRoster() {
        LinkedHashMap<UUID, BotIdentity> combined = new LinkedHashMap<>();
        for (BotIdentity b : restore) combined.put(b.id(), b);
        pending.forEach(combined::put);
        for (Bot b : bots.values()) {
            combined.put(b.identity.id(), b.identity);
            plugin.store.data.set("playtime." + b.identity.name().toLowerCase(Locale.ROOT), b.handle.player().getStatistic(Statistic.PLAY_ONE_MINUTE));
        }
        plugin.store.roster(combined.values()); plugin.saveData();
    }
    public void spawn(String requested, String ip, Location location, Consumer<String> reply) {
        String name = requested;
        if (name == null) {
            List<String> available = new ArrayList<>(plugin.store.data.getStringList("names")); Collections.shuffle(available);
            name = available.stream().filter(n -> !reserved(n) && Bukkit.getPlayerExact(n) == null && pending.values().stream().noneMatch(b -> b.name().equalsIgnoreCase(n))).findFirst().orElse(null);
            if (name == null) { reply.accept("No unused names. Add names or use /cm generate-names 20."); return; }
        }
        Settings s = plugin.settings; var r = ThreadLocalRandom.current();
        if (ip == null) { List<String> pool = plugin.store.data.getStringList("ips"); ip = pool.isEmpty() ? s.config.getString("bots.ip-prefix") + r.nextInt(1, 255) : pool.get(r.nextInt(pool.size())); }
        try { spawn(new BotIdentity(BotIdentity.uuid(s.network, name), name, s.server, ip, r.nextInt(s.portMin, s.portMax + 1), s.pingDefault), location, reply); }
        catch (IllegalArgumentException e) { reply.accept(e.getMessage()); }
    }
    private void spawn(BotIdentity b, Location location, Consumer<String> reply) {
        Settings s = plugin.settings;
        if (stopping) return;
        if (count() + pending.size() >= capacity()) { reply.accept("Bot capacity reached (human slots are reserved)."); return; }
        if (Bukkit.hasWhitelist() && !s.config.getBoolean("bots.allow-with-whitelist")) { reply.accept("Bot joins are paused while whitelist is enabled."); return; }
        if (!s.config.getBoolean("bots.allow-banned-names") && Bukkit.getBannedPlayers().stream().anyMatch(p -> b.name().equalsIgnoreCase(p.getName()))) { reply.accept("This name is banned."); return; }
        if (Bukkit.getPlayerExact(b.name()) != null || isBot(b.id())) { reply.accept("That name or UUID is already online/pending."); return; }
        if (reserved(b.name())) { reply.accept("That name is reserved for a human who is connecting."); return; }
        pending.put(b.id(), b);
        Location point = location == null ? plugin.store.location() : location.clone();
        skins.profile(b.id(), b.name(), s.config.getBoolean("bots.skins"), Math.max(1, s.config.getLong("bots.skin-cache-minutes")) * 60000)
            .thenCompose(profile -> plugin.bridge == null ? java.util.concurrent.CompletableFuture.completedFuture(Map.entry(true, profile)) : plugin.bridge.claim(b).thenApply(ok -> Map.entry(ok, profile)))
            .whenComplete((result, error) -> {
                if (!plugin.isEnabled() || stopping) return;
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (pending.remove(b.id()) == null || stopping) { if (plugin.bridge != null) plugin.bridge.release(b.id()); return; }
                    if (error != null || !result.getKey()) { reply.accept("Bot not spawned: bridge unavailable or identity already owned by another server."); return; }
                    if (count() >= capacity() || reserved(b.name()) || Bukkit.getPlayerExact(b.name()) != null || (Bukkit.hasWhitelist() && !plugin.settings.config.getBoolean("bots.allow-with-whitelist"))) { if (plugin.bridge != null) plugin.bridge.release(b.id()); reply.accept("Bot join cancelled: capacity/name/whitelist changed."); return; }
                    try {
                        // Mark during PlayerJoinEvent, before placeNewPlayer calls other plugins.
                        pending.put(b.id(), b);
                        var handle = PaperBot.spawn((CraftServer) Bukkit.getServer(), b, result.getValue(), point, plugin.settings.config.getBoolean("bots.list-only", true));
                        var bot = new Bot(b, handle, System.currentTimeMillis() + lifetimeMillis());
                        bots.put(b.id(), bot); pending.remove(b.id()); configure(bot);
                        plugin.chat.onBotJoin(bot); commands("bots.join-commands", b.name());
                        updateBridge(); saveRoster(); reply.accept("Spawned " + b.name() + " (" + b.ping() + "ms).");
                    } catch (Throwable e) {
                        pending.remove(b.id()); if (plugin.bridge != null) plugin.bridge.release(b.id());
                        plugin.getLogger().log(java.util.logging.Level.SEVERE, "Bot spawn failed: " + b.name(), e); reply.accept("Spawn failed; see the server log.");
                    }
                });
            });
    }
    private long lifetimeMillis() { return random("auto-join.lifetime-min-minutes", "auto-join.lifetime-max-minutes") * 60000L; }
    private void configure(Bot b) {
        Player p = b.handle.player();
        p.setMetadata("coremaker-bot", new FixedMetadataValue(plugin, true));
        b.permission = p.addAttachment(plugin, "coremaker.bot", true);
        p.setInvulnerable(plugin.settings.config.getBoolean("bots.invulnerable"));
        p.setCollidable(plugin.settings.config.getBoolean("bots.collision"));
        p.setGameMode(GameMode.valueOf(plugin.settings.config.getString("bots.game-mode", "SURVIVAL")));
        p.setStatistic(Statistic.PLAY_ONE_MINUTE, Math.max(0, plugin.store.data.getInt("playtime." + b.identity.name().toLowerCase(Locale.ROOT))));
        p.setSleepingIgnored(true);
    }
    public void reconfigure() { for (Bot b : bots.values()) { Player p = b.handle.player(); p.setInvulnerable(plugin.settings.config.getBoolean("bots.invulnerable")); p.setCollidable(plugin.settings.config.getBoolean("bots.collision")); p.setGameMode(GameMode.valueOf(plugin.settings.config.getString("bots.game-mode"))); } }
    public void namesChanged() {
        Set<String> pool = new HashSet<>(); for (String name : plugin.store.data.getStringList("names")) pool.add(name.toLowerCase(Locale.ROOT));
        restore.removeIf(b -> !pool.contains(b.name().toLowerCase(Locale.ROOT)));
        for (String name : new ArrayList<>(pending.values().stream().map(BotIdentity::name).toList())) if (!pool.contains(name.toLowerCase(Locale.ROOT))) kick(name);
        for (Bot bot : all()) if (!pool.contains(bot.identity.name().toLowerCase(Locale.ROOT))) kick(bot.identity.name());
        saveRoster();
    }
    public boolean kick(String name) {
        Bot b = find(name);
        if (b == null) {
            var match = pending.values().stream().filter(x -> x.name().equalsIgnoreCase(name)).findFirst();
            if (match.isEmpty()) return false;
            pending.remove(match.get().id()); restore.removeIf(x -> x.id().equals(match.get().id())); if (plugin.bridge != null) plugin.bridge.release(match.get().id()); saveRoster(); return true;
        }
        remove(b, false); restore.removeIf(x -> x.id().equals(b.identity.id())); updateBridge(); saveRoster(); return true;
    }
    private void remove(Bot b, boolean retain) {
        Player p = b.handle.player();
        plugin.store.data.set("playtime." + b.identity.name().toLowerCase(Locale.ROOT), p.getStatistic(Statistic.PLAY_ONE_MINUTE));
        if (retain) restore.addLast(b.identity);
        // Keep bot in registry until PlayerQuitEvent has run.
        try { b.handle.close((CraftServer) Bukkit.getServer()); }
        catch (Throwable e) { plugin.getLogger().warning("Bot cleanup failed for " + b.identity.name() + ": " + e.getClass().getSimpleName()); }
        finally { p.removeMetadata("coremaker-bot", plugin); if (b.permission != null) p.removeAttachment(b.permission); bots.remove(b.identity.id()); if (plugin.bridge != null && !stopping) plugin.bridge.release(b.identity.id()); }
        if (!stopping) commands("bots.quit-commands", b.identity.name());
    }
    public void kickAll() { restore.clear(); for (UUID id : List.copyOf(pending.keySet())) { pending.remove(id); if (plugin.bridge != null) plugin.bridge.release(id); } for (Bot b : List.copyOf(bots.values())) remove(b, false); updateBridge(); saveRoster(); }
    public void tick() {
        ticks++;
        if (ticks % 200 == 0) humanReservations.values().removeIf(expires -> expires < System.currentTimeMillis());
        for (Bot b : List.copyOf(bots.values())) {
            Player p = b.handle.player();
            if (!p.isOnline()) { remove(b, false); continue; }
            if (plugin.bridge != null && (!plugin.bridge.safe() || plugin.bridge.lost().contains(b.identity.id()))) { remove(b, true); continue; }
            if (p.isDead()) {
                if (b.deadSince == 0) b.deadSince = ticks;
                if (ticks - b.deadSince >= plugin.settings.config.getLong("behaviour.respawn-after-seconds") * 20) { remove(b, true); }
                continue;
            }
            b.handle.tick();
            if (plugin.settings.config.getBoolean("auto-join.enabled") && System.currentTimeMillis() >= b.expires) remove(b, false);
        }
        while (count() > capacity()) remove(bots.values().iterator().next(), false);
        if (!restore.isEmpty() && ticks >= nextRestore && count() + pending.size() < capacity() && (plugin.bridge == null || plugin.bridge.safe())) {
            nextRestore = ticks + plugin.settings.config.getInt("bots.restore-interval-ticks");
            BotIdentity b = restore.removeFirst();
            if (!isBot(b.id())) spawn(b, null, message -> { if (find(b.name()) == null && !isBot(b.id()) && !restore.contains(b) && !stopping) restore.addLast(b); });
        }
        if (ticks % 20 != 0) return;
        var c = plugin.settings.config;
        if (ticks / 20 % c.getLong("ping.update-seconds") == 0) updatePings();
        if (ticks / 20 % c.getLong("behaviour.look-interval-seconds") == 0 && c.getBoolean("behaviour.look-around")) for (Bot b : bots.values()) {
            Player p = b.handle.player(); p.setRotation(p.getYaw() + ThreadLocalRandom.current().nextFloat(-45, 45), ThreadLocalRandom.current().nextFloat(-12, 12));
        }
        if (c.getBoolean("auto-join.enabled") && ticks >= nextAuto && (plugin.bridge == null || plugin.bridge.safe())) {
            nextAuto = ticks + random("auto-join.interval-min-seconds", "auto-join.interval-max-seconds") * 20L;
            int target = Math.min(capacity(), plugin.settings.target(humans()));
            if (count() + pending.size() < target && restore.isEmpty()) spawn(null, null, null, m -> {});
            else if (count() > target) remove(bots.values().iterator().next(), false);
        }
        plugin.chat.tick(ticks / 20); updateBridge();
        if (ticks / 20 % c.getLong("bots.save-interval-seconds") == 0) saveRoster();
    }
    private void updatePings() {
        Settings s = plugin.settings; var c = s.config; var random = ThreadLocalRandom.current();
        int[] observed = Bukkit.getOnlinePlayers().stream().filter(p -> !isBot(p.getUniqueId())).mapToInt(Player::getPing).filter(p -> p >= 0 && p <= 5000).toArray();
        for (Bot b : bots.values()) {
            int desired = s.pingDefault;
            if (c.getBoolean("ping.enabled")) {
                if (c.getString("ping.mode").equals("MATCH_PLAYERS")) desired = observed.length == 0 ? s.pingDefault + random.nextInt(-8, 9) : observed[random.nextInt(observed.length)] + random.nextInt(-10, 11);
                else { int roll = random.nextInt(100); desired = b.identity.ping(); if (roll < c.getInt("ping.increase-chance")) desired += random.nextInt(1, c.getInt("ping.increase-step") + 1); else if (roll < c.getInt("ping.increase-chance") + c.getInt("ping.decrease-chance")) desired -= random.nextInt(1, c.getInt("ping.decrease-step") + 1); }
            }
            int ping = Population.ping(b.identity.ping(), desired, s.pingStep, s.pingMin, s.pingMax);
            b.identity = b.identity.withPing(ping); b.handle.ping(ping);
        }
        if (!bots.isEmpty()) {
            var packet = new ClientboundPlayerInfoUpdatePacket(EnumSet.of(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LATENCY), bots.values().stream().map(b -> b.handle.entity()).toList());
            for (Player p : Bukkit.getOnlinePlayers()) if (!isBot(p.getUniqueId())) ((CraftPlayer) p).getHandle().connection.send(packet);
        }
    }
    public void relist(Player viewer) { if (!isBot(viewer.getUniqueId()) && !bots.isEmpty()) ((CraftPlayer) viewer).getHandle().connection.send(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(bots.values().stream().map(b -> b.handle.entity()).toList())); }
    private int random(String low, String high) { var c = plugin.settings.config; return ThreadLocalRandom.current().nextInt(c.getInt(low), c.getInt(high) + 1); }
    private void commands(String path, String name) { for (String command : plugin.settings.config.getStringList(path)) Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command.replace("%player%", name)); }
    private void updateBridge() {
        Map<String, UUID> names = new HashMap<>(); for (Bot b : bots.values()) names.put(b.identity.name().toLowerCase(Locale.ROOT), b.identity.id()); onlineNames = Map.copyOf(names);
        if (plugin.bridge != null) plugin.bridge.snapshot(identities());
        if (plugin.directBridge != null) plugin.directBridge.snapshot(identities());
    }
    public void shutdown() { stopping = true; saveRoster(); updateBridge(); if (plugin.bridge != null) plugin.bridge.close(); for (Bot b : List.copyOf(bots.values())) remove(b, false); pending.clear(); }
}
