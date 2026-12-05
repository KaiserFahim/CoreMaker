/*
 * Decompiled with CFR 0.152.
 */
package dev.coremaker.paper;

import dev.coremaker.paper.BotService;
import dev.coremaker.paper.CoreMaker;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.DialogRegistryEntry;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.time.Duration;
import java.time.temporal.TemporalAmount;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.kyori.adventure.dialog.DialogLike;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;

public final class AdminMenu
implements Listener {
    private final CoreMaker plugin;
    private final Map<UUID, Prompt> prompts = new HashMap<UUID, Prompt>();

    public AdminMenu(CoreMaker coreMaker) {
        this.plugin = coreMaker;
    }

    public void clear(UUID uUID) {
        this.prompts.remove(uUID);
    }

    public void edit(Player player, String string) {
        if (!player.hasPermission("coremaker.admin")) {
            throw new IllegalArgumentException("You do not have permission");
        }
        if (!this.plugin.settings.config.contains(string) || this.plugin.settings.config.isConfigurationSection(string) || string.startsWith("bridge.") || string.equals("network-id") || string.equals("server-name")) {
            throw new IllegalArgumentException("Choose an editable setting, e.g. ping.default");
        }
        this.prompt(player, string);
    }

    private static ItemStack item(Material material, String string2, String ... stringArray) {
        ItemStack itemStack = new ItemStack(material);
        ItemMeta itemMeta = itemStack.getItemMeta();
        itemMeta.displayName(CoreMaker.text("&b" + string2));
        itemMeta.lore(Arrays.stream(stringArray).map(string -> CoreMaker.text("&7" + string)).toList());
        itemStack.setItemMeta(itemMeta);
        return itemStack;
    }

    private void add(View view, int n, Material material, String string, String string2, String ... stringArray) {
        view.inventory.setItem(n, AdminMenu.item(material, string, stringArray));
        view.actions.put(n, string2);
    }

    public void open(Player player, String string, int n) {
        if (!player.hasPermission("coremaker.admin")) {
            return;
        }
        View view = new View(string, Math.max(0, n));
        view.inventory = Bukkit.createInventory((InventoryHolder)view, (int)54, (Component)CoreMaker.text("&3CoreMaker &8| &f" + (string.isEmpty() ? "Control Panel" : string)));
        if (string.isEmpty()) {
            this.add(view, 10, Material.CLOCK, "Auto join", "open:auto-join", "Enabled: " + this.plugin.settings.config.getBoolean("auto-join.enabled"), "Target now: " + this.plugin.settings.target(this.plugin.bots.humans()));
            this.add(view, 12, Material.COMPARATOR, "Ping", "open:ping", this.plugin.settings.config.getString("ping.mode"), "Range: " + this.plugin.settings.pingMin + "\u2013" + this.plugin.settings.pingMax + "ms");
            this.add(view, 14, Material.PLAYER_HEAD, "Bot settings", "open:bots", "Capacity: " + this.plugin.bots.capacity());
            this.add(view, 16, Material.DAYLIGHT_DETECTOR, "Peak hours", "open:fluctuation", "Stacking schedules and timezone");
            this.add(view, 28, Material.WRITABLE_BOOK, "Simple chat", "open:simple-chat", "Enabled: " + this.plugin.settings.config.getBoolean("simple-chat.enabled"), "Optional editable chat lines");
            this.add(view, 30, Material.ARMOR_STAND, "Behaviour", "open:behaviour", "Head turns and respawn");
            this.add(view, 32, Material.NAME_TAG, "Names and IPs", "open:pools", this.plugin.store.data.getStringList("names").size() + " names", "Click to manage pools");
            this.add(view, 34, Material.COMPASS, "Spawn points", "open:locations", "Weighted locations");
            this.add(view, 45, Material.EMERALD, "Spawn bot here", "spawn", "Spawn one at your position");
            this.add(view, 46, Material.SPYGLASS, "Online bots", "open:online", "Left: teleport to bot", "Right: kick bot");
            this.add(view, 48, Material.ENDER_PEARL, "Velocity bridge", "open:bridge", this.plugin.bridgeStatus(), "Main only; no transfers");
            this.add(view, 50, Material.BEACON, "Status", "status", "Bots: " + this.plugin.bots.count() + " | Humans: " + this.plugin.bots.humans(), "Paper 26.2 | CoreMaker 1.2.0");
            this.add(view, 52, Material.REPEATER, "Reload", "reload", "Read config.yml and data.yml");
        } else if (string.equals("online")) {
            int n2;
            ArrayList<BotService.Bot> arrayList = new ArrayList<BotService.Bot>(this.plugin.bots.all());
            for (int i = n2 = view.page * 45; i < Math.min(n2 + 45, arrayList.size()); ++i) {
                BotService.Bot bot = (BotService.Bot)arrayList.get(i);
                this.add(view, i - n2, Material.PLAYER_HEAD, bot.identity.name(), "bot:" + bot.identity.name(), bot.identity.ping() + "ms | " + bot.handle.player().getWorld().getName(), "Left: teleport | Right: kick");
            }
            this.pages(view, arrayList.size());
        } else if (string.equals("pools")) {
            this.add(view, 11, Material.NAME_TAG, "Add names", "prompt:names", "Comma-separated character names");
            this.add(view, 13, Material.PAPER, "Generate 20 names", "names20", "Generate fictional names locally");
            this.add(view, 15, Material.REDSTONE, "Generate 20 IPs", "ips20", "Documentation-range addresses");
            this.add(view, 22, Material.BOOK, "Current pools", "pools", this.plugin.store.data.getStringList("names").size() + " names", this.plugin.store.data.getStringList("ips").size() + " IPs", "Click to print names in chat");
        } else if (string.equals("locations")) {
            this.add(view, 4, Material.EMERALD, "Add current position", "prompt:location", "Enter name and optional weight");
            ConfigurationSection configurationSection = this.plugin.store.data.getConfigurationSection("locations");
            ArrayList arrayList = configurationSection == null ? List.of() : new ArrayList(configurationSection.getKeys(false));
            int n3 = 9;
            for (String string3 : arrayList.stream().skip((long)view.page * 36L).limit(36L).toList()) {
                this.add(view, n3++, Material.COMPASS, string3, "location:" + string3, "Weight: " + configurationSection.getInt(string3 + ".weight", 1), "Right click to remove");
            }
            if (arrayList.size() > 36) {
                if (view.page > 0) {
                    this.add(view, 48, Material.ARROW, "Previous", "page:" + (view.page - 1), new String[0]);
                }
                if ((view.page + 1) * 36 < arrayList.size()) {
                    this.add(view, 50, Material.ARROW, "Next", "page:" + (view.page + 1), new String[0]);
                }
            }
        } else if (string.equals("bridge")) {
            this.add(view, 13, Material.ENDER_EYE, "Bridge status", "status", this.plugin.bridgeStatus(), "Server: " + this.plugin.settings.server, "Restart grace: " + this.plugin.settings.config.getInt("bridge.restart-grace-seconds") + "s", "Credentials: edit config.yml and restart", "Limbo Fallback controls human routing");
        } else {
            List<String> list = this.plugin.settings.config.getKeys(true).stream().filter(string2 -> string2.startsWith(string + ".") && !this.plugin.settings.config.isConfigurationSection(string2)).sorted().toList();
            for (int i = view.page * 45; i < Math.min(view.page * 45 + 45, list.size()); ++i) {
                String string4 = list.get(i);
                Object object = this.plugin.settings.config.get(string4);
                Object object2 = String.valueOf(object);
                if (((String)object2).length() > 90) {
                    object2 = ((String)object2).substring(0, 87) + "...";
                }
                this.add(view, i - view.page * 45, object instanceof Boolean ? (Boolean.TRUE.equals(object) ? Material.LIME_DYE : Material.GRAY_DYE) : Material.PAPER, string4.substring(string.length() + 1), "setting:" + string4, new String[]{object2, object instanceof Boolean ? "Click to toggle" : "Click to enter a value"});
            }
            this.pages(view, list.size());
        }
        if (!string.isEmpty()) {
            this.add(view, 49, Material.ARROW, "Back", "open:", new String[0]);
        }
        player.openInventory(view.inventory);
    }

    private void pages(View view, int n) {
        if (view.page > 0) {
            this.add(view, 48, Material.ARROW, "Previous", "page:" + (view.page - 1), new String[0]);
        }
        if ((view.page + 1) * 45 < n) {
            this.add(view, 50, Material.ARROW, "Next", "page:" + (view.page + 1), new String[0]);
        }
    }

    @EventHandler
    public void drag(InventoryDragEvent inventoryDragEvent) {
        if (inventoryDragEvent.getView().getTopInventory().getHolder() instanceof View) {
            inventoryDragEvent.setCancelled(true);
        }
    }

    @EventHandler
    public void click(InventoryClickEvent inventoryClickEvent) {
        InventoryHolder inventoryHolder = inventoryClickEvent.getView().getTopInventory().getHolder();
        if (!(inventoryHolder instanceof View)) {
            return;
        }
        View view = (View)inventoryHolder;
        inventoryClickEvent.setCancelled(true);
        Object object = inventoryClickEvent.getWhoClicked();
        if (!(object instanceof Player) || !(inventoryHolder = (Player)object).hasPermission("coremaker.admin") || inventoryClickEvent.getRawSlot() < 0 || inventoryClickEvent.getRawSlot() >= 54) {
            return;
        }
        object = view.actions.get(inventoryClickEvent.getRawSlot());
        if (object == null) {
            return;
        }
        Bukkit.getScheduler().runTask((Plugin)this.plugin, () -> this.lambda$click$0((String)object, (Player)inventoryHolder, view, inventoryClickEvent));
    }

    private void prompt(Player player, String string) {
        Prompt prompt = new Prompt(string, System.currentTimeMillis() + 120000L);
        this.prompts.put(player.getUniqueId(), prompt);
        player.closeInventory();
        try {
            ClickCallback.Options options = (ClickCallback.Options)ClickCallback.Options.builder().uses(1).lifetime((TemporalAmount)Duration.ofMinutes(2L)).build();
            DialogAction.CustomClickAction customClickAction = DialogAction.customClick((dialogResponseView, audience) -> {
                Player player2;
                if (!(audience instanceof Player && (player2 = (Player)audience).getUniqueId().equals(player.getUniqueId()) && player2.hasPermission("coremaker.admin"))) {
                    return;
                }
                String string = dialogResponseView.getText("value");
                Bukkit.getScheduler().runTask((Plugin)this.plugin, () -> {
                    if (!prompt.equals(this.prompts.get(player2.getUniqueId()))) {
                        return;
                    }
                    try {
                        this.answer(player2, string == null ? "" : string);
                    }
                    catch (Exception exception) {
                        this.plugin.reply((CommandSender)player2, "&c" + exception.getMessage());
                    }
                });
            }, (ClickCallback.Options)options);
            DialogAction.CustomClickAction customClickAction2 = DialogAction.customClick((dialogResponseView, audience) -> {
                Player player2;
                if (audience instanceof Player && (player2 = (Player)audience).getUniqueId().equals(player.getUniqueId())) {
                    Bukkit.getScheduler().runTask((Plugin)this.plugin, () -> this.prompts.remove(player2.getUniqueId(), prompt));
                }
            }, (ClickCallback.Options)options);
            String string2 = string.equals("names") || string.equals("location") ? "" : Objects.toString(this.plugin.settings.config.get(string), "");
            player.showDialog((DialogLike)Dialog.create(registryBuilderFactory -> ((DialogRegistryEntry.Builder)registryBuilderFactory.empty()).base(DialogBase.builder((Component)CoreMaker.text("&3CoreMaker: " + string)).canCloseWithEscape(true).inputs(List.of(DialogInput.text((String)"value", (Component)CoreMaker.text("New value")).initial(string2).maxLength(2048).width(300).build())).build()).type((DialogType)DialogType.confirmation((ActionButton)ActionButton.builder((Component)CoreMaker.text("Save")).action((DialogAction)customClickAction).build(), (ActionButton)ActionButton.builder((Component)CoreMaker.text("Cancel")).action((DialogAction)customClickAction2).build()))));
        }
        catch (LinkageError | UnsupportedOperationException throwable) {
            this.plugin.reply((CommandSender)player, "Set " + string + " with /cm answer <value>. /cm answer cancel cancels. Expires in 2 minutes.");
        }
    }

    public void answer(Player player, String string) throws Exception {
        Prompt prompt = this.prompts.remove(player.getUniqueId());
        if (prompt == null || prompt.expires() < System.currentTimeMillis()) {
            throw new IllegalArgumentException("No current question. Open the menu again.");
        }
        if (string.equalsIgnoreCase("cancel")) {
            this.plugin.reply((CommandSender)player, "Cancelled.");
            return;
        }
        if (prompt.path().equals("names")) {
            player.performCommand("coremaker import " + string);
        } else if (prompt.path().equals("location")) {
            player.performCommand("coremaker location add " + string);
        } else {
            this.plugin.setting(prompt.path(), string);
            this.plugin.reply((CommandSender)player, "Setting updated.");
        }
    }

    private /* synthetic */ void lambda$click$0(String string, Player player, View view, InventoryClickEvent inventoryClickEvent) {
        try {
            if (string.startsWith("open:")) {
                this.open(player, string.substring(5), 0);
            } else if (string.startsWith("page:")) {
                this.open(player, view.category, Integer.parseInt(string.substring(5)));
            } else if (string.startsWith("setting:")) {
                String string2 = string.substring(8);
                Object object = this.plugin.settings.config.get(string2);
                if (object instanceof Boolean) {
                    Boolean bl = (Boolean)object;
                    this.plugin.setting(string2, Boolean.toString(bl == false));
                    this.open(player, view.category, view.page);
                } else {
                    this.prompt(player, string2);
                }
            } else if (string.startsWith("prompt:")) {
                this.prompt(player, string.substring(7));
            } else if (string.startsWith("bot:")) {
                BotService.Bot bot = this.plugin.bots.find(string.substring(4));
                if (bot != null) {
                    if (inventoryClickEvent.isRightClick()) {
                        this.plugin.bots.kick(bot.identity.name());
                        this.open(player, "online", view.page);
                    } else {
                        player.closeInventory();
                        player.teleport(bot.handle.player().getLocation());
                    }
                }
            } else if (string.startsWith("location:") && inventoryClickEvent.isRightClick()) {
                this.plugin.store.data.set("locations." + string.substring(9), null);
                this.plugin.saveData();
                this.open(player, "locations", view.page);
            } else if (string.equals("pools")) {
                this.plugin.reply((CommandSender)player, String.join((CharSequence)", ", this.plugin.store.data.getStringList("names")));
            } else if (string.equals("names20")) {
                player.performCommand("coremaker generate-names 20");
            } else if (string.equals("ips20")) {
                player.performCommand("coremaker generate-ips 20");
            } else if (string.equals("spawn")) {
                player.closeInventory();
                player.performCommand("coremaker here");
            } else if (string.equals("reload")) {
                this.plugin.reloadSettings();
                this.open(player, "", 0);
                this.plugin.reply((CommandSender)player, "Reloaded.");
            } else if (string.equals("status")) {
                player.performCommand("coremaker status");
            }
        }
        catch (Exception exception) {
            this.plugin.reply((CommandSender)player, "&c" + exception.getMessage());
        }
    }

    private static final class View
    implements InventoryHolder {
        final String category;
        final int page;
        final Map<Integer, String> actions = new HashMap<Integer, String>();
        Inventory inventory;

        View(String string, int n) {
            this.category = string;
            this.page = n;
        }

        public Inventory getInventory() {
            return this.inventory;
        }
    }

    private record Prompt(String path, long expires) {
    }
}

