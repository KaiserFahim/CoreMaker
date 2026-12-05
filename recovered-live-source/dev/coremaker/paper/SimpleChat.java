/*
 * Decompiled with CFR 0.152.
 */
package dev.coremaker.paper;

import dev.coremaker.paper.BotService;
import dev.coremaker.paper.CoreMaker;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

public final class SimpleChat {
    private final CoreMaker plugin;
    private final Map<UUID, Long> cooldowns = new HashMap<UUID, Long>();
    private long nextIdle;
    private long typingQueue;

    public SimpleChat(CoreMaker coreMaker) {
        this.plugin = coreMaker;
    }

    public void onBotJoin(BotService.Bot bot) {
        if (this.roll("join-chance")) {
            this.say(bot, this.line("join-lines"), null);
        }
    }

    public void onHumanJoin(Player player) {
        if (!this.enabled()) {
            return;
        }
        ArrayList<BotService.Bot> arrayList = new ArrayList<BotService.Bot>(this.plugin.bots.all());
        Collections.shuffle(arrayList);
        int n = 0;
        for (BotService.Bot bot : arrayList) {
            if (n >= this.plugin.settings.config.getInt("simple-chat.greeting-max-bots") || !this.roll("greeting-chance")) continue;
            this.say(bot, this.line(player.hasPlayedBefore() ? "greeting-returning-lines" : "greeting-new-lines"), player.getName());
            ++n;
        }
    }

    public void tick(long l) {
        this.cooldowns.keySet().removeIf(uUID -> !this.plugin.bots.isBot((UUID)uUID));
        if (!this.enabled() || this.plugin.bots.humans() == 0 || l < this.nextIdle) {
            return;
        }
        FileConfiguration fileConfiguration = this.plugin.settings.config;
        ThreadLocalRandom threadLocalRandom = ThreadLocalRandom.current();
        this.nextIdle = l + (long)threadLocalRandom.nextInt(fileConfiguration.getInt("simple-chat.idle-min-seconds"), fileConfiguration.getInt("simple-chat.idle-max-seconds") + 1);
        List<BotService.Bot> list = this.plugin.bots.all().stream().filter(bot -> this.cooldowns.getOrDefault(bot.identity.id(), 0L) <= System.currentTimeMillis()).toList();
        if (!list.isEmpty()) {
            this.say(list.get(threadLocalRandom.nextInt(list.size())), this.line("idle-lines"), null);
        }
    }

    private boolean enabled() {
        return this.plugin.settings.config.getBoolean("simple-chat.enabled");
    }

    private boolean roll(String string) {
        return this.enabled() && ThreadLocalRandom.current().nextInt(100) < this.plugin.settings.config.getInt("simple-chat." + string);
    }

    private String line(String string) {
        List list = this.plugin.settings.config.getStringList("simple-chat." + string);
        return list.isEmpty() ? "" : (String)list.get(ThreadLocalRandom.current().nextInt(list.size()));
    }

    public void preview(BotService.Bot bot) {
        this.say(bot, this.line("idle-lines"), null);
    }

    private void say(BotService.Bot bot, String string, String string2) {
        long l;
        if (string.isBlank() || this.plugin.bots.humans() == 0) {
            return;
        }
        FileConfiguration fileConfiguration = this.plugin.settings.config;
        String string3 = string.replace("%player%", string2 == null ? "everyone" : string2);
        int n = ThreadLocalRandom.current().nextInt(fileConfiguration.getInt("simple-chat.delay-min-seconds"), fileConfiguration.getInt("simple-chat.delay-max-seconds") + 1);
        this.typingQueue = l = Math.max(System.currentTimeMillis() + (long)n * 1000L + (long)string3.length() * 1000L / (long)fileConfiguration.getInt("simple-chat.typing-chars-per-second"), this.typingQueue + 1000L);
        this.cooldowns.put(bot.identity.id(), l + fileConfiguration.getLong("simple-chat.cooldown-seconds") * 1000L);
        Bukkit.getScheduler().runTaskLater((Plugin)this.plugin, () -> {
            if (!this.enabled() || this.plugin.bots.find(bot.identity.name()) != bot || this.plugin.bots.humans() == 0) {
                return;
            }
            bot.handle.player().chat(string3);
        }, Math.max(1L, (l - System.currentTimeMillis()) / 50L));
    }
}

