package dev.coremaker.paper;

import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import java.util.*;

public final class AdminMenu implements Listener {
    private final CoreMaker plugin;
    private record Prompt(String path, long expires) {}
    private final Map<UUID, Prompt> prompts = new HashMap<>();
    private static final class View implements InventoryHolder {
        final String category; final int page; final Map<Integer, String> actions = new HashMap<>(); Inventory inventory;
        View(String category, int page) { this.category = category; this.page = page; }
        @Override public Inventory getInventory() { return inventory; }
    }
    public AdminMenu(CoreMaker plugin) { this.plugin = plugin; }
    public void clear(UUID id) { prompts.remove(id); }
    public void edit(Player player, String path) {
        if (!player.hasPermission("coremaker.admin")) throw new IllegalArgumentException("You do not have permission");
        if (!plugin.settings.config.contains(path) || plugin.settings.config.isConfigurationSection(path) || path.startsWith("bridge.") || path.equals("network-id") || path.equals("server-name")) throw new IllegalArgumentException("Choose an editable setting, e.g. ping.default");
        prompt(player, path);
    }
    private static ItemStack item(Material material, String name, String... lore) {
        ItemStack item = new ItemStack(material); var meta = item.getItemMeta(); meta.displayName(CoreMaker.text("&b" + name)); meta.lore(Arrays.stream(lore).map(s -> CoreMaker.text("&7" + s)).toList()); item.setItemMeta(meta); return item;
    }
    private void add(View v, int slot, Material material, String title, String action, String... lore) { v.inventory.setItem(slot, item(material, title, lore)); v.actions.put(slot, action); }
    public void open(Player p, String category, int page) {
        if (!p.hasPermission("coremaker.admin")) return;
        View v = new View(category, Math.max(0, page)); v.inventory = Bukkit.createInventory(v, 54, CoreMaker.text("&3CoreMaker &8| &f" + (category.isEmpty() ? "Control Panel" : category)));
        if (category.isEmpty()) {
            add(v, 10, Material.CLOCK, "Auto join", "open:auto-join", "Enabled: " + plugin.settings.config.getBoolean("auto-join.enabled"), "Target now: " + plugin.settings.target(plugin.bots.humans()));
            add(v, 12, Material.COMPARATOR, "Ping", "open:ping", plugin.settings.config.getString("ping.mode"), "Range: " + plugin.settings.pingMin + "–" + plugin.settings.pingMax + "ms");
            add(v, 14, Material.PLAYER_HEAD, "Bot settings", "open:bots", "Capacity: " + plugin.bots.capacity());
            add(v, 16, Material.DAYLIGHT_DETECTOR, "Peak hours", "open:fluctuation", "Stacking schedules and timezone");
            add(v, 28, Material.WRITABLE_BOOK, "Simple chat", "open:simple-chat", "Enabled: " + plugin.settings.config.getBoolean("simple-chat.enabled"), "Optional editable chat lines");
            add(v, 30, Material.ARMOR_STAND, "Behaviour", "open:behaviour", "Head turns and respawn");
            add(v, 32, Material.NAME_TAG, "Names and IPs", "open:pools", plugin.store.data.getStringList("names").size() + " names", "Click to manage pools");
            add(v, 34, Material.COMPASS, "Spawn points", "open:locations", "Weighted locations");
            add(v, 45, Material.EMERALD, "Spawn bot here", "spawn", "Spawn one at your position");
            add(v, 46, Material.SPYGLASS, "Online bots", "open:online", "Left: teleport to bot", "Right: kick bot");
            add(v, 48, Material.ENDER_PEARL, "Velocity bridge", "open:bridge", plugin.bridgeStatus(), "Main only; no transfers");
            add(v, 50, Material.BEACON, "Status", "status", "Bots: " + plugin.bots.count() + " | Humans: " + plugin.bots.humans(), "Paper 26.2 | CoreMaker 1.2.0");
            add(v, 52, Material.REPEATER, "Reload", "reload", "Read config.yml and data.yml");
        } else if (category.equals("online")) {
            List<BotService.Bot> bots = new ArrayList<>(plugin.bots.all()); int first = v.page * 45;
            for (int i = first; i < Math.min(first + 45, bots.size()); i++) { var b = bots.get(i); add(v, i - first, Material.PLAYER_HEAD, b.identity.name(), "bot:" + b.identity.name(), b.identity.ping() + "ms | " + b.handle.player().getWorld().getName(), "Left: teleport | Right: kick"); }
            pages(v, bots.size());
        } else if (category.equals("pools")) {
            add(v, 11, Material.NAME_TAG, "Add names", "prompt:names", "Comma-separated character names");
            add(v, 13, Material.PAPER, "Generate 20 names", "names20", "Generate fictional names locally");
            add(v, 15, Material.REDSTONE, "Generate 20 IPs", "ips20", "Documentation-range addresses");
            add(v, 22, Material.BOOK, "Current pools", "pools", plugin.store.data.getStringList("names").size() + " names", plugin.store.data.getStringList("ips").size() + " IPs", "Click to print names in chat");
        } else if (category.equals("locations")) {
            add(v, 4, Material.EMERALD, "Add current position", "prompt:location", "Enter name and optional weight");
            var section = plugin.store.data.getConfigurationSection("locations"); List<String> keys = section == null ? List.of() : new ArrayList<>(section.getKeys(false));
            int index = 9; for (String key : keys.stream().skip(v.page * 36L).limit(36).toList()) add(v, index++, Material.COMPASS, key, "location:" + key, "Weight: " + section.getInt(key + ".weight", 1), "Right click to remove");
            if (keys.size() > 36) { if (v.page > 0) add(v, 48, Material.ARROW, "Previous", "page:" + (v.page - 1)); if ((v.page + 1) * 36 < keys.size()) add(v, 50, Material.ARROW, "Next", "page:" + (v.page + 1)); }
        } else if (category.equals("bridge")) {
            add(v, 13, Material.ENDER_EYE, "Bridge status", "status", plugin.bridgeStatus(), "Server: " + plugin.settings.server, "Restart grace: " + plugin.settings.config.getInt("bridge.restart-grace-seconds") + "s", "Credentials: edit config.yml and restart", "Limbo Fallback controls human routing");
        } else {
            List<String> keys = plugin.settings.config.getKeys(true).stream().filter(k -> k.startsWith(category + ".") && !plugin.settings.config.isConfigurationSection(k)).sorted().toList();
            for (int i = v.page * 45; i < Math.min(v.page * 45 + 45, keys.size()); i++) {
                String key = keys.get(i); Object value = plugin.settings.config.get(key); String display = String.valueOf(value); if (display.length() > 90) display = display.substring(0, 87) + "...";
                add(v, i - v.page * 45, value instanceof Boolean ? (Boolean.TRUE.equals(value) ? Material.LIME_DYE : Material.GRAY_DYE) : Material.PAPER, key.substring(category.length() + 1), "setting:" + key, display, value instanceof Boolean ? "Click to toggle" : "Click to enter a value");
            }
            pages(v, keys.size());
        }
        if (!category.isEmpty()) add(v, 49, Material.ARROW, "Back", "open:");
        p.openInventory(v.inventory);
    }
    private void pages(View v, int total) { if (v.page > 0) add(v, 48, Material.ARROW, "Previous", "page:" + (v.page - 1)); if ((v.page + 1) * 45 < total) add(v, 50, Material.ARROW, "Next", "page:" + (v.page + 1)); }
    @EventHandler public void drag(InventoryDragEvent e) { if (e.getView().getTopInventory().getHolder() instanceof View) e.setCancelled(true); }
    @EventHandler public void click(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof View view)) return;
        e.setCancelled(true); if (!(e.getWhoClicked() instanceof Player p) || !p.hasPermission("coremaker.admin") || e.getRawSlot() < 0 || e.getRawSlot() >= 54) return;
        String action = view.actions.get(e.getRawSlot()); if (action == null) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            try {
                if (action.startsWith("open:")) open(p, action.substring(5), 0);
                else if (action.startsWith("page:")) open(p, view.category, Integer.parseInt(action.substring(5)));
                else if (action.startsWith("setting:")) {
                    String key = action.substring(8); Object value = plugin.settings.config.get(key);
                    if (value instanceof Boolean b) { plugin.setting(key, Boolean.toString(!b)); open(p, view.category, view.page); }
                    else prompt(p, key);
                } else if (action.startsWith("prompt:")) prompt(p, action.substring(7));
                else if (action.startsWith("bot:")) { var bot = plugin.bots.find(action.substring(4)); if (bot != null) { if (e.isRightClick()) { plugin.bots.kick(bot.identity.name()); open(p, "online", view.page); } else { p.closeInventory(); p.teleport(bot.handle.player().getLocation()); } } }
                else if (action.startsWith("location:") && e.isRightClick()) { plugin.store.data.set("locations." + action.substring(9), null); plugin.saveData(); open(p, "locations", view.page); }
                else if (action.equals("pools")) plugin.reply(p, String.join(", ", plugin.store.data.getStringList("names")));
                else if (action.equals("names20")) p.performCommand("coremaker generate-names 20");
                else if (action.equals("ips20")) p.performCommand("coremaker generate-ips 20");
                else if (action.equals("spawn")) { p.closeInventory(); p.performCommand("coremaker here"); }
                else if (action.equals("reload")) { plugin.reloadSettings(); open(p, "", 0); plugin.reply(p, "Reloaded."); }
                else if (action.equals("status")) p.performCommand("coremaker status");
            } catch (Exception ex) { plugin.reply(p, "&c" + ex.getMessage()); }
        });
    }
    private void prompt(Player p, String path) {
        Prompt prompt = new Prompt(path, System.currentTimeMillis() + 120000); prompts.put(p.getUniqueId(), prompt); p.closeInventory();
        try {
            var options = net.kyori.adventure.text.event.ClickCallback.Options.builder().uses(1).lifetime(java.time.Duration.ofMinutes(2)).build();
            var submit = io.papermc.paper.registry.data.dialog.action.DialogAction.customClick((response, audience) -> {
                if (!(audience instanceof Player player) || !player.getUniqueId().equals(p.getUniqueId()) || !player.hasPermission("coremaker.admin")) return;
                String value = response.getText("value");
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!prompt.equals(prompts.get(player.getUniqueId()))) return;
                    try { answer(player, value == null ? "" : value); } catch (Exception e) { plugin.reply(player, "&c" + e.getMessage()); }
                });
            }, options);
            var cancel = io.papermc.paper.registry.data.dialog.action.DialogAction.customClick((response, audience) -> {
                if (audience instanceof Player player && player.getUniqueId().equals(p.getUniqueId())) Bukkit.getScheduler().runTask(plugin, () -> prompts.remove(player.getUniqueId(), prompt));
            }, options);
            String initial = path.equals("names") || path.equals("location") ? "" : Objects.toString(plugin.settings.config.get(path), "");
            p.showDialog(io.papermc.paper.dialog.Dialog.create(factory -> factory.empty()
                .base(io.papermc.paper.registry.data.dialog.DialogBase.builder(CoreMaker.text("&3CoreMaker: " + path))
                    .canCloseWithEscape(true).inputs(List.of(io.papermc.paper.registry.data.dialog.input.DialogInput.text("value", CoreMaker.text("New value")).initial(initial).maxLength(2048).width(300).build())).build())
                .type(io.papermc.paper.registry.data.dialog.type.DialogType.confirmation(
                    io.papermc.paper.registry.data.dialog.ActionButton.builder(CoreMaker.text("Save")).action(submit).build(),
                    io.papermc.paper.registry.data.dialog.ActionButton.builder(CoreMaker.text("Cancel")).action(cancel).build()))));
        } catch (LinkageError | UnsupportedOperationException e) {
            plugin.reply(p, "Set " + path + " with /cm answer <value>. /cm answer cancel cancels. Expires in 2 minutes.");
        }
    }
    public void answer(Player p, String value) throws Exception {
        Prompt prompt = prompts.remove(p.getUniqueId()); if (prompt == null || prompt.expires() < System.currentTimeMillis()) throw new IllegalArgumentException("No current question. Open the menu again.");
        if (value.equalsIgnoreCase("cancel")) { plugin.reply(p, "Cancelled."); return; }
        if (prompt.path().equals("names")) p.performCommand("coremaker import " + value);
        else if (prompt.path().equals("location")) p.performCommand("coremaker location add " + value);
        else { plugin.setting(prompt.path(), value); plugin.reply(p, "Setting updated."); }
    }
}
