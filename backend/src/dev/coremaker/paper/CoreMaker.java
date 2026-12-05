package dev.coremaker.paper;

import dev.coremaker.shared.BotIdentity;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import java.nio.file.*;
import java.io.*;
import java.util.*;

public final class CoreMaker extends JavaPlugin implements Listener, TabExecutor {
    public Settings settings;
    public RosterStore store;
    public BotService bots;
    public SimpleChat chat;
    public NetworkBridge bridge;
    public DirectStatusBridge directBridge;
    private AdminMenu menu;
    private BukkitTask task;
    private boolean ready;
    @Override public void onEnable() {
        try {
            if (!Bukkit.getMinecraftVersion().equals("26.2")) throw new IllegalStateException("This CoreMaker build requires Paper 26.2. Detected " + Bukkit.getMinecraftVersion());
            saveDefaultConfig(); if (!new File(getDataFolder(), "data.yml").exists()) saveResource("data.yml", false);
            var config = readConfig();
            if (!config.isSet("bridge.mode") && config.getBoolean("bridge.enabled")) config.set("bridge.mode", "REDIS");
            config.setDefaults(resourceDefaults()); config.options().copyDefaults(true);
            settings = new Settings(config); config.save(new File(getDataFolder(), "config.yml"));
            store = new RosterStore(getDataFolder().toPath().resolve("data.yml"));
            List<BotIdentity> roster = store.roster();
            bots = new BotService(this); chat = new SimpleChat(this); menu = new AdminMenu(this);
            if (settings.bridge) {
                if (settings.bridgeMode.equals("DIRECT")) directBridge = new DirectStatusBridge(settings);
                else bridge = new NetworkBridge(settings, message -> getLogger().warning(message));
            }
            Bukkit.getPluginManager().registerEvents(this, this); Bukkit.getPluginManager().registerEvents(menu, this);
            Objects.requireNonNull(getCommand("coremaker")).setExecutor(this); Objects.requireNonNull(getCommand("coremaker")).setTabCompleter(this);
            if (settings.config.getBoolean("bots.restore-roster-on-start")) bots.restore(roster);
            ready = true;
            task = Bukkit.getScheduler().runTaskTimer(this, () -> { try { bots.tick(); } catch (Exception e) { getLogger().log(java.util.logging.Level.SEVERE, "Bot tick failed", e); } }, 1, 1);
            getLogger().info("CoreMaker ready for Paper 26.2. /coremaker opens the admin menu. No player transfers are performed.");
        } catch (Exception | LinkageError e) { getLogger().log(java.util.logging.Level.SEVERE, "CoreMaker could not start", e); Bukkit.getPluginManager().disablePlugin(this); }
    }
    @Override public void onDisable() { if (task != null) task.cancel(); if (ready) { bots.shutdown(); ready = false; } else if (bridge != null) bridge.close(); }
    public static net.kyori.adventure.text.Component text(String value) { return LegacyComponentSerializer.legacyAmpersand().deserialize(value); }
    public void reply(CommandSender sender, String message) { sender.sendMessage(text("&b[CoreMaker] &f" + message)); }
    public void saveData() { try { store.save(); } catch (IOException e) { getLogger().log(java.util.logging.Level.SEVERE, "Could not save data.yml", e); } }
    private YamlConfiguration readConfig() throws Exception { var result = new YamlConfiguration(); result.load(new File(getDataFolder(), "config.yml")); return result; }
    private YamlConfiguration resourceDefaults() throws Exception {
        var result = new YamlConfiguration();
        try (var reader = new java.io.InputStreamReader(Objects.requireNonNull(getResource("config.yml")), java.nio.charset.StandardCharsets.UTF_8)) { result.load(reader); }
        return result;
    }
    public void reloadSettings() throws Exception {
        var config = readConfig(); config.setDefaults(resourceDefaults()); config.options().copyDefaults(true); var next = new Settings(config);
        checkIdentity(next);
        var nextStore = new RosterStore(getDataFolder().toPath().resolve("data.yml")); nextStore.roster();
        settings = next; store = nextStore; bots.reconfigure();
    }
    private void checkIdentity(Settings next) {
        for (String path : List.of("server-name", "network-id", "bots.list-only", "bridge.enabled", "bridge.mode", "bridge.shared-secret", "bridge.redis-url", "bridge.publish-interval-seconds", "bridge.lease-seconds", "bridge.restart-grace-seconds"))
            if (!Objects.equals(settings.config.get(path), next.config.get(path))) throw new IllegalArgumentException(path + " requires a full server restart");
    }
    public void setting(String path, String value) throws Exception {
        if (!settings.config.contains(path) || settings.config.isConfigurationSection(path)) throw new IllegalArgumentException("Unknown setting");
        if (path.startsWith("bridge.") || path.equals("server-name") || path.equals("network-id") || path.equals("bots.list-only")) throw new IllegalArgumentException("Edit this setting in config.yml and restart");
        var next = new YamlConfiguration(); next.loadFromString(settings.config.saveToString());
        Object current = next.get(path); Object parsed;
        if (current instanceof Boolean) { if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) throw new IllegalArgumentException("Enter true or false"); parsed = Boolean.parseBoolean(value); }
        else if (current instanceof Integer || current instanceof Long) parsed = Integer.parseInt(value);
        else if (current instanceof Number) parsed = Double.parseDouble(value);
        else if (current instanceof List<?>) { var wrapper = new YamlConfiguration(); wrapper.loadFromString("value: " + value); parsed = wrapper.get("value"); if (!(parsed instanceof List<?> list) || list.stream().anyMatch(x -> !(x instanceof String))) throw new IllegalArgumentException("Enter a YAML string list, e.g. ['hello', 'welcome %player%']"); }
        else parsed = value;
        next.set(path, parsed); Settings validated = new Settings(next); checkIdentity(validated);
        Path destination = getDataFolder().toPath().resolve("config.yml"), temporary = destination.resolveSibling("config.yml.tmp");
        Files.writeString(temporary, next.saveToString());
        try { Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
        catch (AtomicMoveNotSupportedException e) { Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING); }
        settings = validated; bots.reconfigure();
    }
    @EventHandler(priority = EventPriority.LOWEST) public void humanLogin(AsyncPlayerPreLoginEvent event) {
        // Evict before PlayerList writes the real player's name entry. Never remove it after join.
        Runnable evict = () -> bots.reserveHuman(event.getName());
        if (!event.isAsynchronous()) { evict.run(); return; }
        var done = new java.util.concurrent.CompletableFuture<Void>();
        Bukkit.getScheduler().runTask(this, () -> { try { evict.run(); done.complete(null); } catch (Exception e) { done.completeExceptionally(e); } });
        try { done.get(3, java.util.concurrent.TimeUnit.SECONDS); }
        catch (Exception e) { event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, "Server is busy. Please reconnect."); }
    }
    @EventHandler(priority = EventPriority.LOWEST) public void join(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        if (bots.isBot(p.getUniqueId())) {
            p.setMetadata("coremaker-bot", new org.bukkit.metadata.FixedMetadataValue(this, true));
            String message = settings.config.getString("bots.join-message", ""); event.joinMessage(message.isBlank() ? null : text(message.replace("%player%", p.getName())));
        } else {
            chat.onHumanJoin(p);
            Bukkit.getScheduler().runTaskLater(this, () -> { if (p.isOnline()) bots.relist(p); }, 40);
        }
    }
    @EventHandler(priority = EventPriority.LOWEST) public void quit(PlayerQuitEvent event) {
        if (bots.isBot(event.getPlayer().getUniqueId())) { String message = settings.config.getString("bots.quit-message", ""); event.quitMessage(message.isBlank() ? null : text(message.replace("%player%", event.getPlayer().getName()))); }
        menu.clear(event.getPlayer().getUniqueId());
    }
    @EventHandler(priority = EventPriority.HIGHEST) public void paperPing(com.destroystokyo.paper.event.server.PaperServerListPingEvent event) {
        if (directBridge != null) {
            var virtualHost = event.getClient().getVirtualHost();
            String response = directBridge.respond(virtualHost == null ? null : virtualHost.getHostString());
            if (response != null) {
                event.motd(net.kyori.adventure.text.Component.text(response));
                event.setHidePlayers(true); event.setServerIcon(null); return;
            }
        }
        if (settings.config.getStringList("real-count-for-ips").contains(event.getAddress().getHostAddress())) { event.setNumPlayers(bots.humans()); event.getListedPlayers().removeIf(profile -> bots.isBot(profile.id())); }
    }
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true) public void botTeleport(PlayerTeleportEvent event) {
        if (settings.config.getBoolean("bots.list-only", true) && bots.isBot(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }
    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] a) {
        if (!sender.hasPermission("coremaker.admin")) { reply(sender, "You do not have permission."); return true; }
        try {
            if (a.length == 0) { if (sender instanceof Player player) menu.open(player, "", 0); else status(sender); return true; }
            switch (a[0].toLowerCase(Locale.ROOT)) {
                case "help" -> reply(sender, "/cm [spawn [name] [ip] | here [name] | kick <name|all> | list | status | verify | names add/remove/set <names> | import <names> | generate-names <amount> | generate-ips <amount> | location add/remove/list | set <path> <value> | answer <value> | reload]");
                case "spawn", "here" -> {
                    if (a[0].equalsIgnoreCase("here") && !(sender instanceof Player)) throw new IllegalArgumentException("Run /cm here in game");
                    Location loc = a[0].equalsIgnoreCase("here") ? ((Player) sender).getLocation() : null;
                    bots.spawn(a.length > 1 ? a[1] : null, a.length > 2 ? a[2] : null, loc, message -> reply(sender, message));
                }
                case "kick" -> { require(a, 2, "/cm kick <name|all>"); if (a[1].equalsIgnoreCase("all")) { bots.kickAll(); reply(sender, "All bots removed; auto-join may add new bots if enabled."); } else reply(sender, bots.kick(a[1]) ? "Bot removed." : "Bot not found."); }
                case "list" -> reply(sender, bots.count() == 0 ? "No bots online." : String.join(", ", bots.all().stream().map(b -> b.identity.name() + " (" + b.handle.player().getPing() + "ms)").toList()));
                case "status" -> status(sender);
                case "verify" -> {
                    int valid = 0;
                    for (var bot : bots.all()) { Player p = Bukkit.getPlayer(bot.identity.id()); if (p != null && p.isOnline() && p == bot.handle.player() && p.getPing() == bot.identity.ping()) valid++; }
                    reply(sender, "Registered Paper player and ping checks: " + valid + "/" + bots.count() + ". Bukkit online=" + Bukkit.getOnlinePlayers().size() + ", humans=" + bots.humans() + ".");
                    if (valid != bots.count()) throw new IllegalStateException("Bot registration check failed");
                }
                case "reload" -> { reloadSettings(); reply(sender, "Configuration and names/locations reloaded."); }
                case "set" -> { require(a, 3, "/cm set <path> <value>"); setting(a[1], String.join(" ", Arrays.copyOfRange(a, 2, a.length))); reply(sender, "Updated " + a[1] + "."); }
                case "edit" -> { if (!(sender instanceof Player p)) throw new IllegalArgumentException("Open the editor in game"); require(a, 2, "/cm edit <path>"); menu.edit(p, a[1]); }
                case "answer" -> { if (!(sender instanceof Player p)) throw new IllegalArgumentException("In-game command only"); require(a, 2, "/cm answer <value>"); menu.answer(p, String.join(" ", Arrays.copyOfRange(a, 1, a.length))); }
                case "names", "import" -> {
                    boolean remove = a[0].equalsIgnoreCase("names") && a.length > 1 && a[1].equalsIgnoreCase("remove");
                    int start = a[0].equalsIgnoreCase("import") ? 1 : 2;
                    if (a.length <= start) throw new IllegalArgumentException("/cm names add/remove/set <name1,name2,...>");
                    boolean replace = a[0].equalsIgnoreCase("names") && a[1].equalsIgnoreCase("set");
                    List<String> names = replace ? new ArrayList<>() : new ArrayList<>(store.data.getStringList("names"));
                    for (String name : String.join(" ", Arrays.copyOfRange(a, start, a.length)).split("[,\\s]+")) {
                        if (!name.matches("[A-Za-z0-9_]{3,16}")) throw new IllegalArgumentException("Invalid name: " + name);
                        if (remove) names.removeIf(n -> n.equalsIgnoreCase(name)); else if (names.stream().noneMatch(n -> n.equalsIgnoreCase(name))) names.add(name);
                    }
                    if (names.size() > 10000) throw new IllegalArgumentException("Name pool limit is 10000"); store.data.set("names", names); if (replace) bots.namesChanged(); saveData(); reply(sender, names.size() + " names in pool.");
                }
                case "generate-names", "generate-ips" -> {
                    require(a, 2, "/cm " + a[0] + " <amount>"); int amount = Integer.parseInt(a[1]); if (amount < 1 || amount > 1000) throw new IllegalArgumentException("Amount must be 1..1000");
                    boolean namesMode = a[0].equalsIgnoreCase("generate-names"); String key = namesMode ? "names" : "ips";
                    List<String> values = new ArrayList<>(store.data.getStringList(key)); if (values.size() + amount > 10000) throw new IllegalArgumentException("Pool limit is 10000");
                    for (int n = 0; n < amount; n++) { String value; do { int r = java.util.concurrent.ThreadLocalRandom.current().nextInt(1, 1_000_000); value = namesMode ? "Crafter" + r : "198.51.100." + (r % 254 + 1); } while (namesMode && values.contains(value)); values.add(value); }
                    store.data.set(key, values); saveData(); reply(sender, "Generated " + amount + " " + key + (namesMode ? " locally." : " in a reserved documentation range."));
                }
                case "location" -> {
                    require(a, 2, "/cm location add <name> [weight] | remove <name> | list");
                    if (a[1].equalsIgnoreCase("list")) { var section = store.data.getConfigurationSection("locations"); reply(sender, section == null ? "No points; using world spawn." : section.getKeys(false).toString()); }
                    else if (a[1].equalsIgnoreCase("add") && sender instanceof Player p) { require(a, 3, "/cm location add <name> [weight]"); store.addLocation(a[2], p.getLocation(), a.length > 3 ? Integer.parseInt(a[3]) : 1); saveData(); reply(sender, "Spawn point saved."); }
                    else if (a[1].equalsIgnoreCase("remove")) { require(a, 3, "/cm location remove <name>"); if (!a[2].matches("[A-Za-z0-9_-]{1,32}")) throw new IllegalArgumentException("Invalid point name"); store.data.set("locations." + a[2], null); saveData(); reply(sender, "Spawn point removed."); }
                    else throw new IllegalArgumentException("Add locations in game, standing at the desired spawn.");
                }
                default -> reply(sender, "Unknown command. /cm help");
            }
        } catch (Exception e) { reply(sender, "&c" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage())); }
        return true;
    }
    public String bridgeStatus() { return directBridge != null ? directBridge.status() : bridge == null ? "Disabled" : bridge.status(); }
    private void status(CommandSender sender) { reply(sender, "Paper " + Bukkit.getMinecraftVersion() + " | Bots: " + bots.count() + " | Humans: " + bots.humans() + " | Capacity: " + bots.capacity() + " | Target: " + settings.target(bots.humans()) + " | Bridge: " + bridgeStatus() + " | Route: Main only (no transfers)"); }
    private static void require(String[] a, int size, String usage) { if (a.length < size) throw new IllegalArgumentException(usage); }
    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] a) {
        if (!sender.hasPermission("coremaker.admin")) return List.of();
        List<String> options = List.of();
        if (a.length == 1) options = List.of("help", "spawn", "here", "kick", "list", "status", "verify", "reload", "names", "import", "generate-names", "generate-ips", "location", "set", "edit", "answer");
        else if (a.length == 2 && a[0].equalsIgnoreCase("kick")) { options = new ArrayList<>(bots.all().stream().map(b -> b.identity.name()).toList()); options.add("all"); }
        else if (a.length == 2 && (a[0].equalsIgnoreCase("set") || a[0].equalsIgnoreCase("edit"))) options = settings.config.getKeys(true).stream().filter(k -> !settings.config.isConfigurationSection(k) && !k.startsWith("bridge.") && !k.equals("network-id") && !k.equals("server-name")).sorted().toList();
        else if (a.length == 2 && a[0].equalsIgnoreCase("location")) options = List.of("add", "remove", "list");
        else if (a.length == 2 && a[0].equalsIgnoreCase("names")) options = List.of("add", "remove", "set");
        String last = a[a.length - 1].toLowerCase(Locale.ROOT); return options.stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(last)).toList();
    }
}
