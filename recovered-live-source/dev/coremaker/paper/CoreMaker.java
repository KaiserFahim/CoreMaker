/*
 * Decompiled with CFR 0.152.
 */
package dev.coremaker.paper;

import com.destroystokyo.paper.event.server.PaperServerListPingEvent;
import dev.coremaker.paper.AdminMenu;
import dev.coremaker.paper.BotService;
import dev.coremaker.paper.DirectStatusBridge;
import dev.coremaker.paper.NetworkBridge;
import dev.coremaker.paper.RosterStore;
import dev.coremaker.paper.Settings;
import dev.coremaker.paper.SimpleChat;
import dev.coremaker.shared.BotIdentity;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.lang.invoke.CallSite;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.CopyOption;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.Configuration;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

public final class CoreMaker
extends JavaPlugin
implements Listener,
TabExecutor {
    public Settings settings;
    public RosterStore store;
    public BotService bots;
    public SimpleChat chat;
    public NetworkBridge bridge;
    public DirectStatusBridge directBridge;
    private AdminMenu menu;
    private BukkitTask task;
    private boolean ready;

    public void onEnable() {
        try {
            YamlConfiguration yamlConfiguration;
            if (!Bukkit.getMinecraftVersion().equals("26.2")) {
                throw new IllegalStateException("This CoreMaker build requires Paper 26.2. Detected " + Bukkit.getMinecraftVersion());
            }
            this.saveDefaultConfig();
            if (!new File(this.getDataFolder(), "data.yml").exists()) {
                this.saveResource("data.yml", false);
            }
            if (!(yamlConfiguration = this.readConfig()).isSet("bridge.mode") && yamlConfiguration.getBoolean("bridge.enabled")) {
                yamlConfiguration.set("bridge.mode", (Object)"REDIS");
            }
            yamlConfiguration.setDefaults((Configuration)this.resourceDefaults());
            yamlConfiguration.options().copyDefaults(true);
            this.settings = new Settings((FileConfiguration)yamlConfiguration);
            yamlConfiguration.save(new File(this.getDataFolder(), "config.yml"));
            this.store = new RosterStore(this.getDataFolder().toPath().resolve("data.yml"));
            List<BotIdentity> list = this.store.roster();
            this.bots = new BotService(this);
            this.chat = new SimpleChat(this);
            this.menu = new AdminMenu(this);
            if (this.settings.bridge) {
                if (this.settings.bridgeMode.equals("DIRECT")) {
                    this.directBridge = new DirectStatusBridge(this.settings);
                } else {
                    this.bridge = new NetworkBridge(this.settings, string -> this.getLogger().warning((String)string));
                }
            }
            Bukkit.getPluginManager().registerEvents((Listener)this, (Plugin)this);
            Bukkit.getPluginManager().registerEvents((Listener)this.menu, (Plugin)this);
            Objects.requireNonNull(this.getCommand("coremaker")).setExecutor((CommandExecutor)this);
            Objects.requireNonNull(this.getCommand("coremaker")).setTabCompleter((TabCompleter)this);
            if (this.settings.config.getBoolean("bots.restore-roster-on-start")) {
                this.bots.restore(list);
            }
            this.ready = true;
            this.task = Bukkit.getScheduler().runTaskTimer((Plugin)this, () -> {
                try {
                    this.bots.tick();
                }
                catch (Exception exception) {
                    this.getLogger().log(Level.SEVERE, "Bot tick failed", exception);
                }
            }, 1L, 1L);
            this.getLogger().info("CoreMaker ready for Paper 26.2. /coremaker opens the admin menu. No player transfers are performed.");
        }
        catch (Exception | LinkageError throwable) {
            this.getLogger().log(Level.SEVERE, "CoreMaker could not start", throwable);
            Bukkit.getPluginManager().disablePlugin((Plugin)this);
        }
    }

    public void onDisable() {
        if (this.task != null) {
            this.task.cancel();
        }
        if (this.ready) {
            this.bots.shutdown();
            this.ready = false;
        } else if (this.bridge != null) {
            this.bridge.close();
        }
    }

    public static Component text(String string) {
        return LegacyComponentSerializer.legacyAmpersand().deserialize(string);
    }

    public void reply(CommandSender commandSender, String string) {
        commandSender.sendMessage(CoreMaker.text("&b[CoreMaker] &f" + string));
    }

    public void saveData() {
        try {
            this.store.save();
        }
        catch (IOException iOException) {
            this.getLogger().log(Level.SEVERE, "Could not save data.yml", iOException);
        }
    }

    private YamlConfiguration readConfig() throws Exception {
        YamlConfiguration yamlConfiguration = new YamlConfiguration();
        yamlConfiguration.load(new File(this.getDataFolder(), "config.yml"));
        return yamlConfiguration;
    }

    private YamlConfiguration resourceDefaults() throws Exception {
        YamlConfiguration yamlConfiguration = new YamlConfiguration();
        try (InputStreamReader inputStreamReader = new InputStreamReader(Objects.requireNonNull(this.getResource("config.yml")), StandardCharsets.UTF_8);){
            yamlConfiguration.load((Reader)inputStreamReader);
        }
        return yamlConfiguration;
    }

    public void reloadSettings() throws Exception {
        YamlConfiguration yamlConfiguration = this.readConfig();
        yamlConfiguration.setDefaults((Configuration)this.resourceDefaults());
        yamlConfiguration.options().copyDefaults(true);
        Settings settings = new Settings((FileConfiguration)yamlConfiguration);
        this.checkIdentity(settings);
        RosterStore rosterStore = new RosterStore(this.getDataFolder().toPath().resolve("data.yml"));
        rosterStore.roster();
        this.settings = settings;
        this.store = rosterStore;
        this.bots.reconfigure();
    }

    private void checkIdentity(Settings settings) {
        for (String string : List.of("server-name", "network-id", "bots.list-only", "bridge.enabled", "bridge.mode", "bridge.shared-secret", "bridge.redis-url", "bridge.publish-interval-seconds", "bridge.lease-seconds", "bridge.restart-grace-seconds")) {
            if (Objects.equals(this.settings.config.get(string), settings.config.get(string))) continue;
            throw new IllegalArgumentException(string + " requires a full server restart");
        }
    }

    public void setting(String string, String string2) throws Exception {
        Iterable<Path> iterable;
        Object object2;
        Object object3;
        if (!this.settings.config.contains(string) || this.settings.config.isConfigurationSection(string)) {
            throw new IllegalArgumentException("Unknown setting");
        }
        if (string.startsWith("bridge.") || string.equals("server-name") || string.equals("network-id") || string.equals("bots.list-only")) {
            throw new IllegalArgumentException("Edit this setting in config.yml and restart");
        }
        YamlConfiguration yamlConfiguration = new YamlConfiguration();
        yamlConfiguration.loadFromString(this.settings.config.saveToString());
        Object object4 = yamlConfiguration.get(string);
        if (object4 instanceof Boolean) {
            if (!string2.equalsIgnoreCase("true") && !string2.equalsIgnoreCase("false")) {
                throw new IllegalArgumentException("Enter true or false");
            }
            object3 = Boolean.parseBoolean(string2);
        } else if (object4 instanceof Integer || object4 instanceof Long) {
            object3 = Integer.parseInt(string2);
        } else if (object4 instanceof Number) {
            object3 = Double.parseDouble(string2);
        } else if (object4 instanceof List) {
            object2 = new YamlConfiguration();
            object2.loadFromString("value: " + string2);
            object3 = object2.get("value");
            if (!(object3 instanceof List) || (iterable = (List)object3).stream().anyMatch(object -> !(object instanceof String))) {
                throw new IllegalArgumentException("Enter a YAML string list, e.g. ['hello', 'welcome %player%']");
            }
        } else {
            object3 = string2;
        }
        yamlConfiguration.set(string, object3);
        object2 = new Settings((FileConfiguration)yamlConfiguration);
        this.checkIdentity((Settings)object2);
        iterable = this.getDataFolder().toPath().resolve("config.yml");
        Path path = iterable.resolveSibling("config.yml.tmp");
        Files.writeString(path, (CharSequence)yamlConfiguration.saveToString(), new OpenOption[0]);
        try {
            Files.move(path, iterable, new CopyOption[]{StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING});
        }
        catch (AtomicMoveNotSupportedException atomicMoveNotSupportedException) {
            Files.move(path, iterable, new CopyOption[]{StandardCopyOption.REPLACE_EXISTING});
        }
        this.settings = object2;
        this.bots.reconfigure();
    }

    @EventHandler(priority=EventPriority.LOWEST)
    public void humanLogin(AsyncPlayerPreLoginEvent asyncPlayerPreLoginEvent) {
        Runnable runnable = () -> this.bots.reserveHuman(asyncPlayerPreLoginEvent.getName());
        if (!asyncPlayerPreLoginEvent.isAsynchronous()) {
            runnable.run();
            return;
        }
        CompletableFuture completableFuture = new CompletableFuture();
        Bukkit.getScheduler().runTask((Plugin)this, () -> {
            try {
                runnable.run();
                completableFuture.complete(null);
            }
            catch (Exception exception) {
                completableFuture.completeExceptionally(exception);
            }
        });
        try {
            completableFuture.get(3L, TimeUnit.SECONDS);
        }
        catch (Exception exception) {
            asyncPlayerPreLoginEvent.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, "Server is busy. Please reconnect.");
        }
    }

    @EventHandler(priority=EventPriority.LOWEST)
    public void join(PlayerJoinEvent playerJoinEvent) {
        Player player = playerJoinEvent.getPlayer();
        if (this.bots.isBot(player.getUniqueId())) {
            player.setMetadata("coremaker-bot", (MetadataValue)new FixedMetadataValue((Plugin)this, (Object)true));
            String string = this.settings.config.getString("bots.join-message", "");
            playerJoinEvent.joinMessage(string.isBlank() ? null : CoreMaker.text(string.replace("%player%", player.getName())));
        } else {
            this.chat.onHumanJoin(player);
            Bukkit.getScheduler().runTaskLater((Plugin)this, () -> {
                if (player.isOnline()) {
                    this.bots.relist(player);
                }
            }, 40L);
        }
    }

    @EventHandler(priority=EventPriority.LOWEST)
    public void quit(PlayerQuitEvent playerQuitEvent) {
        if (this.bots.isBot(playerQuitEvent.getPlayer().getUniqueId())) {
            String string = this.settings.config.getString("bots.quit-message", "");
            playerQuitEvent.quitMessage(string.isBlank() ? null : CoreMaker.text(string.replace("%player%", playerQuitEvent.getPlayer().getName())));
        }
        this.menu.clear(playerQuitEvent.getPlayer().getUniqueId());
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void paperPing(PaperServerListPingEvent paperServerListPingEvent) {
        InetSocketAddress inetSocketAddress;
        String string;
        if (this.directBridge != null && (string = this.directBridge.respond((inetSocketAddress = paperServerListPingEvent.getClient().getVirtualHost()) == null ? null : inetSocketAddress.getHostString())) != null) {
            paperServerListPingEvent.motd((Component)Component.text((String)string));
            paperServerListPingEvent.setHidePlayers(true);
            paperServerListPingEvent.setServerIcon(null);
            return;
        }
        if (this.settings.config.getStringList("real-count-for-ips").contains(paperServerListPingEvent.getAddress().getHostAddress())) {
            paperServerListPingEvent.setNumPlayers(this.bots.humans());
            paperServerListPingEvent.getListedPlayers().removeIf(listedPlayerInfo -> this.bots.isBot(listedPlayerInfo.id()));
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST, ignoreCancelled=true)
    public void botTeleport(PlayerTeleportEvent playerTeleportEvent) {
        if (this.settings.config.getBoolean("bots.list-only", true) && this.bots.isBot(playerTeleportEvent.getPlayer().getUniqueId())) {
            playerTeleportEvent.setCancelled(true);
        }
    }

    public boolean onCommand(CommandSender commandSender, Command command, String string3, String[] stringArray) {
        if (!commandSender.hasPermission("coremaker.admin")) {
            this.reply(commandSender, "You do not have permission.");
            return true;
        }
        try {
            if (stringArray.length == 0) {
                if (commandSender instanceof Player) {
                    Player player = (Player)commandSender;
                    this.menu.open(player, "", 0);
                } else {
                    this.status(commandSender);
                }
                return true;
            }
            switch (stringArray[0].toLowerCase(Locale.ROOT)) {
                case "help": {
                    this.reply(commandSender, "/cm [spawn [name] [ip] | here [name] | kick <name|all> | list | status | verify | names add/remove/set <names> | import <names> | generate-names <amount> | generate-ips <amount> | location add/remove/list | set <path> <value> | answer <value> | reload]");
                    break;
                }
                case "spawn": 
                case "here": {
                    if (stringArray[0].equalsIgnoreCase("here") && !(commandSender instanceof Player)) {
                        throw new IllegalArgumentException("Run /cm here in game");
                    }
                    Location location = stringArray[0].equalsIgnoreCase("here") ? ((Player)commandSender).getLocation() : null;
                    this.bots.spawn(stringArray.length > 1 ? stringArray[1] : null, stringArray.length > 2 ? stringArray[2] : null, location, string -> this.reply(commandSender, (String)string));
                    break;
                }
                case "kick": {
                    CoreMaker.require(stringArray, 2, "/cm kick <name|all>");
                    if (stringArray[1].equalsIgnoreCase("all")) {
                        this.bots.kickAll();
                        this.reply(commandSender, "All bots removed; auto-join may add new bots if enabled.");
                        break;
                    }
                    this.reply(commandSender, this.bots.kick(stringArray[1]) ? "Bot removed." : "Bot not found.");
                    break;
                }
                case "list": {
                    this.reply(commandSender, this.bots.count() == 0 ? "No bots online." : String.join((CharSequence)", ", this.bots.all().stream().map(bot -> bot.identity.name() + " (" + bot.handle.player().getPing() + "ms)").toList()));
                    break;
                }
                case "status": {
                    this.status(commandSender);
                    break;
                }
                case "verify": {
                    int n = 0;
                    for (BotService.Bot bot2 : this.bots.all()) {
                        Player player = Bukkit.getPlayer((UUID)bot2.identity.id());
                        if (player == null || !player.isOnline() || player != bot2.handle.player() || player.getPing() != bot2.identity.ping()) continue;
                        ++n;
                    }
                    this.reply(commandSender, "Registered Paper player and ping checks: " + n + "/" + this.bots.count() + ". Bukkit online=" + Bukkit.getOnlinePlayers().size() + ", humans=" + this.bots.humans() + ".");
                    if (n != this.bots.count()) {
                        throw new IllegalStateException("Bot registration check failed");
                    }
                    break;
                }
                case "reload": {
                    this.reloadSettings();
                    this.reply(commandSender, "Configuration and names/locations reloaded.");
                    break;
                }
                case "set": {
                    CoreMaker.require(stringArray, 3, "/cm set <path> <value>");
                    this.setting(stringArray[1], String.join((CharSequence)" ", Arrays.copyOfRange(stringArray, 2, stringArray.length)));
                    this.reply(commandSender, "Updated " + stringArray[1] + ".");
                    break;
                }
                case "edit": {
                    if (!(commandSender instanceof Player)) {
                        throw new IllegalArgumentException("Open the editor in game");
                    }
                    Player player = (Player)commandSender;
                    CoreMaker.require(stringArray, 2, "/cm edit <path>");
                    this.menu.edit(player, stringArray[1]);
                    break;
                }
                case "answer": {
                    if (!(commandSender instanceof Player)) {
                        throw new IllegalArgumentException("In-game command only");
                    }
                    Player player = (Player)commandSender;
                    CoreMaker.require(stringArray, 2, "/cm answer <value>");
                    this.menu.answer(player, String.join((CharSequence)" ", Arrays.copyOfRange(stringArray, 1, stringArray.length)));
                    break;
                }
                case "names": 
                case "import": {
                    int n;
                    boolean bl = stringArray[0].equalsIgnoreCase("names") && stringArray.length > 1 && stringArray[1].equalsIgnoreCase("remove");
                    int n2 = n = stringArray[0].equalsIgnoreCase("import") ? 1 : 2;
                    if (stringArray.length <= n) {
                        throw new IllegalArgumentException("/cm names add/remove/set <name1,name2,...>");
                    }
                    boolean bl2 = stringArray[0].equalsIgnoreCase("names") && stringArray[1].equalsIgnoreCase("set");
                    ArrayList<String> arrayList = bl2 ? new ArrayList<String>() : new ArrayList(this.store.data.getStringList("names"));
                    for (String string4 : String.join((CharSequence)" ", Arrays.copyOfRange(stringArray, n, stringArray.length)).split("[,\\s]+")) {
                        if (!string4.matches("[A-Za-z0-9_]{3,16}")) {
                            throw new IllegalArgumentException("Invalid name: " + string4);
                        }
                        if (bl) {
                            arrayList.removeIf(string2 -> string2.equalsIgnoreCase(string4));
                            continue;
                        }
                        if (!arrayList.stream().noneMatch(string2 -> string2.equalsIgnoreCase(string4))) continue;
                        arrayList.add(string4);
                    }
                    if (arrayList.size() > 10000) {
                        throw new IllegalArgumentException("Name pool limit is 10000");
                    }
                    this.store.data.set("names", arrayList);
                    if (bl2) {
                        this.bots.namesChanged();
                    }
                    this.saveData();
                    this.reply(commandSender, arrayList.size() + " names in pool.");
                    break;
                }
                case "generate-names": 
                case "generate-ips": {
                    CoreMaker.require(stringArray, 2, "/cm " + stringArray[0] + " <amount>");
                    int n = Integer.parseInt(stringArray[1]);
                    if (n < 1 || n > 1000) {
                        throw new IllegalArgumentException("Amount must be 1..1000");
                    }
                    boolean bl = stringArray[0].equalsIgnoreCase("generate-names");
                    String string5 = bl ? "names" : "ips";
                    ArrayList<CallSite> arrayList = new ArrayList<CallSite>(this.store.data.getStringList(string5));
                    if (arrayList.size() + n > 10000) {
                        throw new IllegalArgumentException("Pool limit is 10000");
                    }
                    for (int i = 0; i < n; ++i) {
                        String string6;
                        do {
                            int n3 = ThreadLocalRandom.current().nextInt(1, 1000000);
                            String string7 = string6 = bl ? "Crafter" + n3 : "198.51.100." + (n3 % 254 + 1);
                        } while (bl && arrayList.contains(string6));
                        arrayList.add((CallSite)((Object)string6));
                    }
                    this.store.data.set(string5, arrayList);
                    this.saveData();
                    this.reply(commandSender, "Generated " + n + " " + string5 + (bl ? " locally." : " in a reserved documentation range."));
                    break;
                }
                case "location": {
                    CoreMaker.require(stringArray, 2, "/cm location add <name> [weight] | remove <name> | list");
                    if (stringArray[1].equalsIgnoreCase("list")) {
                        ConfigurationSection configurationSection = this.store.data.getConfigurationSection("locations");
                        this.reply(commandSender, configurationSection == null ? "No points; using world spawn." : configurationSection.getKeys(false).toString());
                        break;
                    }
                    if (stringArray[1].equalsIgnoreCase("add") && commandSender instanceof Player) {
                        Player player = (Player)commandSender;
                        CoreMaker.require(stringArray, 3, "/cm location add <name> [weight]");
                        this.store.addLocation(stringArray[2], player.getLocation(), stringArray.length > 3 ? Integer.parseInt(stringArray[3]) : 1);
                        this.saveData();
                        this.reply(commandSender, "Spawn point saved.");
                        break;
                    }
                    if (stringArray[1].equalsIgnoreCase("remove")) {
                        CoreMaker.require(stringArray, 3, "/cm location remove <name>");
                        if (!stringArray[2].matches("[A-Za-z0-9_-]{1,32}")) {
                            throw new IllegalArgumentException("Invalid point name");
                        }
                        this.store.data.set("locations." + stringArray[2], null);
                        this.saveData();
                        this.reply(commandSender, "Spawn point removed.");
                        break;
                    }
                    throw new IllegalArgumentException("Add locations in game, standing at the desired spawn.");
                }
                default: {
                    this.reply(commandSender, "Unknown command. /cm help");
                }
            }
        }
        catch (Exception exception) {
            this.reply(commandSender, "&c" + (exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage()));
        }
        return true;
    }

    public String bridgeStatus() {
        return this.directBridge != null ? this.directBridge.status() : (this.bridge == null ? "Disabled" : this.bridge.status());
    }

    private void status(CommandSender commandSender) {
        this.reply(commandSender, "Paper " + Bukkit.getMinecraftVersion() + " | Bots: " + this.bots.count() + " | Humans: " + this.bots.humans() + " | Capacity: " + this.bots.capacity() + " | Target: " + this.settings.target(this.bots.humans()) + " | Bridge: " + this.bridgeStatus() + " | Route: Main only (no transfers)");
    }

    private static void require(String[] stringArray, int n, String string) {
        if (stringArray.length < n) {
            throw new IllegalArgumentException(string);
        }
    }

    public List<String> onTabComplete(CommandSender commandSender, Command command, String string3, String[] stringArray) {
        if (!commandSender.hasPermission("coremaker.admin")) {
            return List.of();
        }
        List<String> list = List.of();
        if (stringArray.length == 1) {
            list = List.of("help", "spawn", "here", "kick", "list", "status", "verify", "reload", "names", "import", "generate-names", "generate-ips", "location", "set", "edit", "answer");
        } else if (stringArray.length == 2 && stringArray[0].equalsIgnoreCase("kick")) {
            list = new ArrayList<String>(this.bots.all().stream().map(bot -> bot.identity.name()).toList());
            list.add("all");
        } else if (stringArray.length == 2 && (stringArray[0].equalsIgnoreCase("set") || stringArray[0].equalsIgnoreCase("edit"))) {
            list = this.settings.config.getKeys(true).stream().filter(string -> !this.settings.config.isConfigurationSection(string) && !string.startsWith("bridge.") && !string.equals("network-id") && !string.equals("server-name")).sorted().toList();
        } else if (stringArray.length == 2 && stringArray[0].equalsIgnoreCase("location")) {
            list = List.of("add", "remove", "list");
        } else if (stringArray.length == 2 && stringArray[0].equalsIgnoreCase("names")) {
            list = List.of("add", "remove", "set");
        }
        String string4 = stringArray[stringArray.length - 1].toLowerCase(Locale.ROOT);
        return list.stream().filter(string2 -> string2.toLowerCase(Locale.ROOT).startsWith(string4)).toList();
    }
}

