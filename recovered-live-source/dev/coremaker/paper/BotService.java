/*
 * Decompiled with CFR 0.152.
 */
package dev.coremaker.paper;

import com.mojang.authlib.GameProfile;
import dev.coremaker.paper.CoreMaker;
import dev.coremaker.paper.PaperBot;
import dev.coremaker.paper.Settings;
import dev.coremaker.paper.SkinCache;
import dev.coremaker.shared.BotIdentity;
import dev.coremaker.shared.Population;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.logging.Level;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Statistic;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.plugin.Plugin;

public final class BotService {
    private final CoreMaker plugin;
    private final Map<UUID, Bot> bots = new LinkedHashMap<UUID, Bot>();
    private final Map<UUID, BotIdentity> pending = new LinkedHashMap<UUID, BotIdentity>();
    private final Deque<BotIdentity> restore = new ArrayDeque<BotIdentity>();
    private final SkinCache skins = new SkinCache();
    private volatile Map<String, UUID> onlineNames = Map.of();
    private final Map<String, Long> humanReservations = new HashMap<String, Long>();
    private long ticks;
    private long nextAuto;
    private long nextRestore;
    private boolean stopping;

    public BotService(CoreMaker coreMaker) {
        this.plugin = coreMaker;
    }

    public Collection<Bot> all() {
        return List.copyOf(this.bots.values());
    }

    public List<BotIdentity> identities() {
        return this.bots.values().stream().map(bot -> bot.identity).toList();
    }

    public boolean isBot(UUID uUID) {
        return this.bots.containsKey(uUID) || this.pending.containsKey(uUID);
    }

    public int count() {
        return this.bots.size();
    }

    public int humans() {
        return (int)Bukkit.getOnlinePlayers().stream().filter(player -> !this.isBot(player.getUniqueId())).count();
    }

    public int capacity() {
        return Math.max(0, Math.min(this.plugin.settings.cap, Bukkit.getMaxPlayers() - this.humans() - this.plugin.settings.reserve));
    }

    public Bot find(String string) {
        return this.bots.values().stream().filter(bot -> bot.identity.name().equalsIgnoreCase(string)).findFirst().orElse(null);
    }

    public boolean ownsName(String string) {
        return this.onlineNames.containsKey(string.toLowerCase(Locale.ROOT));
    }

    public void reserveHuman(String string) {
        this.humanReservations.put(string.toLowerCase(Locale.ROOT), System.currentTimeMillis() + 30000L);
        this.kick(string);
    }

    private boolean reserved(String string) {
        return this.humanReservations.getOrDefault(string.toLowerCase(Locale.ROOT), 0L) > System.currentTimeMillis();
    }

    public void restore(List<BotIdentity> list) {
        for (BotIdentity botIdentity : list) {
            if (!botIdentity.home().equals(this.plugin.settings.server) || this.restore.stream().anyMatch(botIdentity2 -> botIdentity2.id().equals(botIdentity.id()))) continue;
            this.restore.add(botIdentity);
        }
    }

    public void saveRoster() {
        LinkedHashMap<UUID, BotIdentity> linkedHashMap = new LinkedHashMap<UUID, BotIdentity>();
        for (BotIdentity object : this.restore) {
            linkedHashMap.put(object.id(), object);
        }
        this.pending.forEach(linkedHashMap::put);
        for (Bot bot : this.bots.values()) {
            linkedHashMap.put(bot.identity.id(), bot.identity);
            this.plugin.store.data.set("playtime." + bot.identity.name().toLowerCase(Locale.ROOT), (Object)bot.handle.player().getStatistic(Statistic.PLAY_ONE_MINUTE));
        }
        this.plugin.store.roster(linkedHashMap.values());
        this.plugin.saveData();
    }

    public void spawn(String string2, String string3, Location location, Consumer<String> consumer) {
        Object object;
        String string4 = string2;
        if (string4 == null) {
            object = new ArrayList(this.plugin.store.data.getStringList("names"));
            Collections.shuffle(object);
            string4 = object.stream().filter(string -> !this.reserved((String)string) && Bukkit.getPlayerExact((String)string) == null && this.pending.values().stream().noneMatch(botIdentity -> botIdentity.name().equalsIgnoreCase((String)string))).findFirst().orElse(null);
            if (string4 == null) {
                consumer.accept("No unused names. Add names or use /cm generate-names 20.");
                return;
            }
        }
        object = this.plugin.settings;
        ThreadLocalRandom threadLocalRandom = ThreadLocalRandom.current();
        if (string3 == null) {
            List list = this.plugin.store.data.getStringList("ips");
            string3 = list.isEmpty() ? ((Settings)object).config.getString("bots.ip-prefix") + threadLocalRandom.nextInt(1, 255) : (String)list.get(threadLocalRandom.nextInt(list.size()));
        }
        try {
            this.spawn(new BotIdentity(BotIdentity.uuid(((Settings)object).network, string4), string4, ((Settings)object).server, string3, threadLocalRandom.nextInt(((Settings)object).portMin, ((Settings)object).portMax + 1), ((Settings)object).pingDefault), location, consumer);
        }
        catch (IllegalArgumentException illegalArgumentException) {
            consumer.accept(illegalArgumentException.getMessage());
        }
    }

    private void spawn(BotIdentity botIdentity, Location location, Consumer<String> consumer) {
        Settings settings = this.plugin.settings;
        if (this.stopping) {
            return;
        }
        if (this.count() + this.pending.size() >= this.capacity()) {
            consumer.accept("Bot capacity reached (human slots are reserved).");
            return;
        }
        if (Bukkit.hasWhitelist() && !settings.config.getBoolean("bots.allow-with-whitelist")) {
            consumer.accept("Bot joins are paused while whitelist is enabled.");
            return;
        }
        if (!settings.config.getBoolean("bots.allow-banned-names") && Bukkit.getBannedPlayers().stream().anyMatch(offlinePlayer -> botIdentity.name().equalsIgnoreCase(offlinePlayer.getName()))) {
            consumer.accept("This name is banned.");
            return;
        }
        if (Bukkit.getPlayerExact((String)botIdentity.name()) != null || this.isBot(botIdentity.id())) {
            consumer.accept("That name or UUID is already online/pending.");
            return;
        }
        if (this.reserved(botIdentity.name())) {
            consumer.accept("That name is reserved for a human who is connecting.");
            return;
        }
        this.pending.put(botIdentity.id(), botIdentity);
        Location location2 = location == null ? this.plugin.store.location() : location.clone();
        ((CompletableFuture)this.skins.profile(botIdentity.id(), botIdentity.name(), settings.config.getBoolean("bots.skins"), Math.max(1L, settings.config.getLong("bots.skin-cache-minutes")) * 60000L).thenCompose(gameProfile -> this.plugin.bridge == null ? CompletableFuture.completedFuture(Map.entry(true, gameProfile)) : this.plugin.bridge.claim(botIdentity).thenApply(bl -> Map.entry(bl, gameProfile)))).whenComplete((entry, throwable) -> {
            if (!this.plugin.isEnabled() || this.stopping) {
                return;
            }
            Bukkit.getScheduler().runTask((Plugin)this.plugin, () -> {
                if (this.pending.remove(botIdentity.id()) == null || this.stopping) {
                    if (this.plugin.bridge != null) {
                        this.plugin.bridge.release(botIdentity.id());
                    }
                    return;
                }
                if (throwable != null || !((Boolean)entry.getKey()).booleanValue()) {
                    consumer.accept("Bot not spawned: bridge unavailable or identity already owned by another server.");
                    return;
                }
                if (this.count() >= this.capacity() || this.reserved(botIdentity.name()) || Bukkit.getPlayerExact((String)botIdentity.name()) != null || Bukkit.hasWhitelist() && !this.plugin.settings.config.getBoolean("bots.allow-with-whitelist")) {
                    if (this.plugin.bridge != null) {
                        this.plugin.bridge.release(botIdentity.id());
                    }
                    consumer.accept("Bot join cancelled: capacity/name/whitelist changed.");
                    return;
                }
                try {
                    this.pending.put(botIdentity.id(), botIdentity);
                    PaperBot.Handle handle = PaperBot.spawn((CraftServer)Bukkit.getServer(), botIdentity, (GameProfile)entry.getValue(), location2, this.plugin.settings.config.getBoolean("bots.list-only", true));
                    Bot bot = new Bot(botIdentity, handle, System.currentTimeMillis() + this.lifetimeMillis());
                    this.bots.put(botIdentity.id(), bot);
                    this.pending.remove(botIdentity.id());
                    this.configure(bot);
                    this.plugin.chat.onBotJoin(bot);
                    this.commands("bots.join-commands", botIdentity.name());
                    this.updateBridge();
                    this.saveRoster();
                    consumer.accept("Spawned " + botIdentity.name() + " (" + botIdentity.ping() + "ms).");
                }
                catch (Throwable throwable2) {
                    this.pending.remove(botIdentity.id());
                    if (this.plugin.bridge != null) {
                        this.plugin.bridge.release(botIdentity.id());
                    }
                    this.plugin.getLogger().log(Level.SEVERE, "Bot spawn failed: " + botIdentity.name(), throwable2);
                    consumer.accept("Spawn failed; see the server log.");
                }
            });
        });
    }

    private long lifetimeMillis() {
        return (long)this.random("auto-join.lifetime-min-minutes", "auto-join.lifetime-max-minutes") * 60000L;
    }

    private void configure(Bot bot) {
        Player player = bot.handle.player();
        player.setMetadata("coremaker-bot", (MetadataValue)new FixedMetadataValue((Plugin)this.plugin, (Object)true));
        bot.permission = player.addAttachment((Plugin)this.plugin, "coremaker.bot", true);
        player.setInvulnerable(this.plugin.settings.config.getBoolean("bots.invulnerable"));
        player.setCollidable(this.plugin.settings.config.getBoolean("bots.collision"));
        player.setGameMode(GameMode.valueOf((String)this.plugin.settings.config.getString("bots.game-mode", "SURVIVAL")));
        player.setStatistic(Statistic.PLAY_ONE_MINUTE, Math.max(0, this.plugin.store.data.getInt("playtime." + bot.identity.name().toLowerCase(Locale.ROOT))));
        player.setSleepingIgnored(true);
    }

    public void reconfigure() {
        for (Bot bot : this.bots.values()) {
            Player player = bot.handle.player();
            player.setInvulnerable(this.plugin.settings.config.getBoolean("bots.invulnerable"));
            player.setCollidable(this.plugin.settings.config.getBoolean("bots.collision"));
            player.setGameMode(GameMode.valueOf((String)this.plugin.settings.config.getString("bots.game-mode")));
        }
    }

    public void namesChanged() {
        HashSet<String> hashSet = new HashSet<String>();
        for (String object : this.plugin.store.data.getStringList("names")) {
            hashSet.add(object.toLowerCase(Locale.ROOT));
        }
        this.restore.removeIf(botIdentity -> !hashSet.contains(botIdentity.name().toLowerCase(Locale.ROOT)));
        for (String string : new ArrayList<String>(this.pending.values().stream().map(BotIdentity::name).toList())) {
            if (hashSet.contains(string.toLowerCase(Locale.ROOT))) continue;
            this.kick(string);
        }
        for (Bot bot : this.all()) {
            if (hashSet.contains(bot.identity.name().toLowerCase(Locale.ROOT))) continue;
            this.kick(bot.identity.name());
        }
        this.saveRoster();
    }

    public boolean kick(String string) {
        Bot bot = this.find(string);
        if (bot == null) {
            Optional<BotIdentity> optional = this.pending.values().stream().filter(botIdentity -> botIdentity.name().equalsIgnoreCase(string)).findFirst();
            if (optional.isEmpty()) {
                return false;
            }
            this.pending.remove(optional.get().id());
            this.restore.removeIf(botIdentity -> botIdentity.id().equals(((BotIdentity)optional.get()).id()));
            if (this.plugin.bridge != null) {
                this.plugin.bridge.release(optional.get().id());
            }
            this.saveRoster();
            return true;
        }
        this.remove(bot, false);
        this.restore.removeIf(botIdentity -> botIdentity.id().equals(bot.identity.id()));
        this.updateBridge();
        this.saveRoster();
        return true;
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    private void remove(Bot bot, boolean bl) {
        Player player = bot.handle.player();
        this.plugin.store.data.set("playtime." + bot.identity.name().toLowerCase(Locale.ROOT), (Object)player.getStatistic(Statistic.PLAY_ONE_MINUTE));
        if (bl) {
            this.restore.addLast(bot.identity);
        }
        try {
            bot.handle.close((CraftServer)Bukkit.getServer());
        }
        catch (Throwable throwable) {
            this.plugin.getLogger().warning("Bot cleanup failed for " + bot.identity.name() + ": " + throwable.getClass().getSimpleName());
        }
        finally {
            player.removeMetadata("coremaker-bot", (Plugin)this.plugin);
            if (bot.permission != null) {
                player.removeAttachment(bot.permission);
            }
            this.bots.remove(bot.identity.id());
            if (this.plugin.bridge != null && !this.stopping) {
                this.plugin.bridge.release(bot.identity.id());
            }
        }
        if (!this.stopping) {
            this.commands("bots.quit-commands", bot.identity.name());
        }
    }

    public void kickAll() {
        this.restore.clear();
        for (UUID object : List.copyOf(this.pending.keySet())) {
            this.pending.remove(object);
            if (this.plugin.bridge == null) continue;
            this.plugin.bridge.release(object);
        }
        for (Bot bot : List.copyOf(this.bots.values())) {
            this.remove(bot, false);
        }
        this.updateBridge();
        this.saveRoster();
    }

    public void tick() {
        Object object;
        ++this.ticks;
        if (this.ticks % 200L == 0L) {
            this.humanReservations.values().removeIf(l -> l < System.currentTimeMillis());
        }
        for (Bot object2 : List.copyOf(this.bots.values())) {
            Player player = object2.handle.player();
            if (!player.isOnline()) {
                this.remove(object2, false);
                continue;
            }
            if (this.plugin.bridge != null && (!this.plugin.bridge.safe() || this.plugin.bridge.lost().contains(object2.identity.id()))) {
                this.remove(object2, true);
                continue;
            }
            if (player.isDead()) {
                if (object2.deadSince == 0L) {
                    object2.deadSince = this.ticks;
                }
                if (this.ticks - object2.deadSince < this.plugin.settings.config.getLong("behaviour.respawn-after-seconds") * 20L) continue;
                this.remove(object2, true);
                continue;
            }
            object2.handle.tick();
            if (!this.plugin.settings.config.getBoolean("auto-join.enabled") || System.currentTimeMillis() < object2.expires) continue;
            this.remove(object2, false);
        }
        while (this.count() > this.capacity()) {
            this.remove(this.bots.values().iterator().next(), false);
        }
        if (!this.restore.isEmpty() && this.ticks >= this.nextRestore && this.count() + this.pending.size() < this.capacity() && (this.plugin.bridge == null || this.plugin.bridge.safe())) {
            this.nextRestore = this.ticks + (long)this.plugin.settings.config.getInt("bots.restore-interval-ticks");
            object = this.restore.removeFirst();
            if (!this.isBot(((BotIdentity)object).id())) {
                this.spawn((BotIdentity)object, null, arg_0 -> this.lambda$tick$1((BotIdentity)object, arg_0));
            }
        }
        if (this.ticks % 20L != 0L) {
            return;
        }
        object = this.plugin.settings.config;
        if (this.ticks / 20L % object.getLong("ping.update-seconds") == 0L) {
            this.updatePings();
        }
        if (this.ticks / 20L % object.getLong("behaviour.look-interval-seconds") == 0L && object.getBoolean("behaviour.look-around")) {
            for (Bot bot : this.bots.values()) {
                Player player = bot.handle.player();
                player.setRotation(player.getYaw() + ThreadLocalRandom.current().nextFloat(-45.0f, 45.0f), ThreadLocalRandom.current().nextFloat(-12.0f, 12.0f));
            }
        }
        if (object.getBoolean("auto-join.enabled") && this.ticks >= this.nextAuto && (this.plugin.bridge == null || this.plugin.bridge.safe())) {
            this.nextAuto = this.ticks + (long)this.random("auto-join.interval-min-seconds", "auto-join.interval-max-seconds") * 20L;
            int n = Math.min(this.capacity(), this.plugin.settings.target(this.humans()));
            if (this.count() + this.pending.size() < n && this.restore.isEmpty()) {
                this.spawn(null, null, null, string -> {});
            } else if (this.count() > n) {
                this.remove(this.bots.values().iterator().next(), false);
            }
        }
        this.plugin.chat.tick(this.ticks / 20L);
        this.updateBridge();
        if (this.ticks / 20L % object.getLong("bots.save-interval-seconds") == 0L) {
            this.saveRoster();
        }
    }

    private void updatePings() {
        Settings settings = this.plugin.settings;
        FileConfiguration fileConfiguration = settings.config;
        ThreadLocalRandom threadLocalRandom = ThreadLocalRandom.current();
        int[] nArray = Bukkit.getOnlinePlayers().stream().filter(player -> !this.isBot(player.getUniqueId())).mapToInt(Player::getPing).filter(n -> n >= 0 && n <= 5000).toArray();
        for (Bot object : this.bots.values()) {
            int n2;
            int n3 = settings.pingDefault;
            if (fileConfiguration.getBoolean("ping.enabled")) {
                if (fileConfiguration.getString("ping.mode").equals("MATCH_PLAYERS")) {
                    n3 = nArray.length == 0 ? settings.pingDefault + threadLocalRandom.nextInt(-8, 9) : nArray[threadLocalRandom.nextInt(nArray.length)] + threadLocalRandom.nextInt(-10, 11);
                } else {
                    n2 = threadLocalRandom.nextInt(100);
                    n3 = object.identity.ping();
                    if (n2 < fileConfiguration.getInt("ping.increase-chance")) {
                        n3 += threadLocalRandom.nextInt(1, fileConfiguration.getInt("ping.increase-step") + 1);
                    } else if (n2 < fileConfiguration.getInt("ping.increase-chance") + fileConfiguration.getInt("ping.decrease-chance")) {
                        n3 -= threadLocalRandom.nextInt(1, fileConfiguration.getInt("ping.decrease-step") + 1);
                    }
                }
            }
            n2 = Population.ping(object.identity.ping(), n3, settings.pingStep, settings.pingMin, settings.pingMax);
            object.identity = object.identity.withPing(n2);
            object.handle.ping(n2);
        }
        if (!this.bots.isEmpty()) {
            ClientboundPlayerInfoUpdatePacket clientboundPlayerInfoUpdatePacket = new ClientboundPlayerInfoUpdatePacket(EnumSet.of(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LATENCY), this.bots.values().stream().map(bot -> bot.handle.entity()).toList());
            for (Player player2 : Bukkit.getOnlinePlayers()) {
                if (this.isBot(player2.getUniqueId())) continue;
                ((CraftPlayer)player2).getHandle().connection.send((Packet)clientboundPlayerInfoUpdatePacket);
            }
        }
    }

    public void relist(Player player) {
        if (!this.isBot(player.getUniqueId()) && !this.bots.isEmpty()) {
            ((CraftPlayer)player).getHandle().connection.send((Packet)ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(this.bots.values().stream().map(bot -> bot.handle.entity()).toList()));
        }
    }

    private int random(String string, String string2) {
        FileConfiguration fileConfiguration = this.plugin.settings.config;
        return ThreadLocalRandom.current().nextInt(fileConfiguration.getInt(string), fileConfiguration.getInt(string2) + 1);
    }

    private void commands(String string, String string2) {
        for (String string3 : this.plugin.settings.config.getStringList(string)) {
            Bukkit.dispatchCommand((CommandSender)Bukkit.getConsoleSender(), (String)string3.replace("%player%", string2));
        }
    }

    private void updateBridge() {
        HashMap<String, UUID> hashMap = new HashMap<String, UUID>();
        for (Bot bot : this.bots.values()) {
            hashMap.put(bot.identity.name().toLowerCase(Locale.ROOT), bot.identity.id());
        }
        this.onlineNames = Map.copyOf(hashMap);
        if (this.plugin.bridge != null) {
            this.plugin.bridge.snapshot(this.identities());
        }
        if (this.plugin.directBridge != null) {
            this.plugin.directBridge.snapshot(this.identities());
        }
    }

    public void shutdown() {
        this.stopping = true;
        this.saveRoster();
        this.updateBridge();
        if (this.plugin.bridge != null) {
            this.plugin.bridge.close();
        }
        for (Bot bot : List.copyOf(this.bots.values())) {
            this.remove(bot, false);
        }
        this.pending.clear();
    }

    private /* synthetic */ void lambda$tick$1(BotIdentity botIdentity, String string) {
        if (!(this.find(botIdentity.name()) != null || this.isBot(botIdentity.id()) || this.restore.contains(botIdentity) || this.stopping)) {
            this.restore.addLast(botIdentity);
        }
    }

    public static final class Bot {
        public BotIdentity identity;
        public PaperBot.Handle handle;
        public final long expires;
        private long deadSince;
        private PermissionAttachment permission;

        Bot(BotIdentity botIdentity, PaperBot.Handle handle, long l) {
            this.identity = botIdentity;
            this.handle = handle;
            this.expires = l;
        }
    }
}

