package dev.coremaker.paper;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public final class SimpleChat {
    private final CoreMaker plugin;
    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private long nextIdle, typingQueue;
    public SimpleChat(CoreMaker plugin) { this.plugin = plugin; }
    public void onBotJoin(BotService.Bot b) { if (roll("join-chance")) say(b, line("join-lines"), null); }
    public void onHumanJoin(Player player) {
        if (!enabled()) return;
        List<BotService.Bot> bots = new ArrayList<>(plugin.bots.all()); Collections.shuffle(bots); int count = 0;
        for (var bot : bots) if (count < plugin.settings.config.getInt("simple-chat.greeting-max-bots") && roll("greeting-chance")) { say(bot, line(player.hasPlayedBefore() ? "greeting-returning-lines" : "greeting-new-lines"), player.getName()); count++; }
    }
    public void tick(long seconds) {
        cooldowns.keySet().removeIf(id -> !plugin.bots.isBot(id));
        if (!enabled() || plugin.bots.humans() == 0 || seconds < nextIdle) return;
        var c = plugin.settings.config; var r = ThreadLocalRandom.current();
        nextIdle = seconds + r.nextInt(c.getInt("simple-chat.idle-min-seconds"), c.getInt("simple-chat.idle-max-seconds") + 1);
        List<BotService.Bot> eligible = plugin.bots.all().stream().filter(b -> cooldowns.getOrDefault(b.identity.id(), 0L) <= System.currentTimeMillis()).toList();
        if (!eligible.isEmpty()) say(eligible.get(r.nextInt(eligible.size())), line("idle-lines"), null);
    }
    private boolean enabled() { return plugin.settings.config.getBoolean("simple-chat.enabled"); }
    private boolean roll(String key) { return enabled() && ThreadLocalRandom.current().nextInt(100) < plugin.settings.config.getInt("simple-chat." + key); }
    private String line(String key) { List<String> lines = plugin.settings.config.getStringList("simple-chat." + key); return lines.isEmpty() ? "" : lines.get(ThreadLocalRandom.current().nextInt(lines.size())); }
    public void preview(BotService.Bot bot) { say(bot, line("idle-lines"), null); }
    private void say(BotService.Bot bot, String line, String player) {
        if (line.isBlank() || plugin.bots.humans() == 0) return;
        var c = plugin.settings.config;
        String message = line.replace("%player%", player == null ? "everyone" : player);
        int delay = ThreadLocalRandom.current().nextInt(c.getInt("simple-chat.delay-min-seconds"), c.getInt("simple-chat.delay-max-seconds") + 1);
        long at = Math.max(System.currentTimeMillis() + delay * 1000L + message.length() * 1000L / c.getInt("simple-chat.typing-chars-per-second"), typingQueue + 1000);
        typingQueue = at; cooldowns.put(bot.identity.id(), at + c.getLong("simple-chat.cooldown-seconds") * 1000);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!enabled() || plugin.bots.find(bot.identity.name()) != bot || plugin.bots.humans() == 0) return;
            // Real Player.chat enters the server's normal chat pipeline and plugin hooks.
            bot.handle.player().chat(message);
        }, Math.max(1, (at - System.currentTimeMillis()) / 50));
    }
}
