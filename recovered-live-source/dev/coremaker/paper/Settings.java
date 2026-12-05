/*
 * Decompiled with CFR 0.152.
 */
package dev.coremaker.paper;

import dev.coremaker.shared.BotIdentity;
import dev.coremaker.shared.DirectProtocol;
import dev.coremaker.shared.Population;
import dev.coremaker.shared.RedisClient;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

public final class Settings {
    public final FileConfiguration config;
    public final String server;
    public final String network;
    public final String bridgeMode;
    public final int cap;
    public final int reserve;
    public final int portMin;
    public final int portMax;
    public final int pingMin;
    public final int pingMax;
    public final int pingDefault;
    public final int pingStep;
    public final boolean bridge;
    public final List<Window> windows = new ArrayList<Window>();
    public final ZoneId zone;

    public Settings(FileConfiguration fileConfiguration) {
        Object object;
        this.config = fileConfiguration;
        this.server = fileConfiguration.getString("server-name", "main");
        this.network = fileConfiguration.getString("network-id", "my-network");
        if (!this.server.matches("[A-Za-z0-9_-]{1,40}") || !this.network.matches("[A-Za-z0-9_-]{1,40}")) {
            throw new IllegalArgumentException("server-name/network-id: use letters, numbers, _ or - (1-40 characters)");
        }
        this.cap = this.range("bots.max", 0, 1000);
        this.reserve = this.range("bots.reserve-human-slots", 0, 1000);
        this.portMin = this.range("bots.port-min", 1024, 65535);
        this.portMax = this.range("bots.port-max", this.portMin, 65535);
        this.pingMin = this.range("ping.min", 0, 5000);
        this.pingMax = this.range("ping.max", this.pingMin, 5000);
        this.pingDefault = this.range("ping.default", this.pingMin, this.pingMax);
        this.pingStep = this.range("ping.max-step", 1, 1000);
        if (!Set.of("MATCH_PLAYERS", "CONFIGURED").contains(fileConfiguration.getString("ping.mode"))) {
            throw new IllegalArgumentException("ping.mode must be MATCH_PLAYERS or CONFIGURED");
        }
        GameMode.valueOf((String)fileConfiguration.getString("bots.game-mode", "SURVIVAL"));
        this.range("auto-join.min", 0, this.cap);
        this.range("auto-join.max", fileConfiguration.getInt("auto-join.min"), this.cap);
        this.range("auto-join.base", 0, 1000);
        double d = fileConfiguration.getDouble("auto-join.percent-of-human-players");
        if (!Double.isFinite(d) || d < 0.0 || d > 10000.0) {
            throw new IllegalArgumentException("Invalid auto-join percent");
        }
        this.ordered("auto-join.interval-min-seconds", "auto-join.interval-max-seconds", 1, 86400);
        this.ordered("auto-join.lifetime-min-minutes", "auto-join.lifetime-max-minutes", 1, 10080);
        this.range("ping.update-seconds", 1, 3600);
        this.range("ping.increase-chance", 0, 100);
        this.range("ping.decrease-chance", 0, 100);
        this.range("ping.increase-step", 1, 1000);
        this.range("ping.decrease-step", 1, 1000);
        this.range("behaviour.look-interval-seconds", 1, 3600);
        this.range("behaviour.respawn-after-seconds", 1, 3600);
        this.range("bots.save-interval-seconds", 10, 3600);
        this.range("bots.restore-interval-ticks", 1, 1200);
        this.ordered("simple-chat.idle-min-seconds", "simple-chat.idle-max-seconds", 1, 86400);
        this.ordered("simple-chat.delay-min-seconds", "simple-chat.delay-max-seconds", 0, 300);
        this.range("simple-chat.typing-chars-per-second", 1, 100);
        this.range("simple-chat.cooldown-seconds", 1, 86400);
        this.range("simple-chat.join-chance", 0, 100);
        this.range("simple-chat.greeting-chance", 0, 100);
        this.range("simple-chat.greeting-max-bots", 0, 100);
        this.zone = ZoneId.of(fileConfiguration.getString("fluctuation.timezone", "UTC"));
        ConfigurationSection configurationSection = fileConfiguration.getConfigurationSection("fluctuation.windows");
        if (configurationSection != null) {
            for (String string : configurationSection.getKeys(false)) {
                ConfigurationSection configurationSection2 = configurationSection.getConfigurationSection(string);
                if (configurationSection2 == null) continue;
                HashSet<DayOfWeek> hashSet = new HashSet<DayOfWeek>();
                for (String string2 : configurationSection2.getStringList("days")) {
                    hashSet.add(DayOfWeek.valueOf(string2));
                }
                this.windows.add(new Window(Set.copyOf(hashSet), LocalTime.parse(configurationSection2.getString("start", "18:00")), LocalTime.parse(configurationSection2.getString("end", "23:00")), configurationSection2.getInt("base-bonus"), configurationSection2.getDouble("percent-bonus")));
            }
        }
        this.bridge = fileConfiguration.getBoolean("bridge.enabled");
        this.bridgeMode = fileConfiguration.getString("bridge.mode", "REDIS").toUpperCase(Locale.ROOT);
        if (!Set.of("DIRECT", "REDIS").contains(this.bridgeMode)) {
            throw new IllegalArgumentException("bridge.mode must be DIRECT or REDIS");
        }
        this.range("bridge.publish-interval-seconds", 1, 30);
        this.range("bridge.lease-seconds", 5, 120);
        if (fileConfiguration.getInt("bridge.lease-seconds") < fileConfiguration.getInt("bridge.publish-interval-seconds") * 3 + 2) {
            throw new IllegalArgumentException("bridge.lease-seconds must be at least 3 x publish-interval + 2");
        }
        this.range("bridge.restart-grace-seconds", 0, 3600);
        if (this.bridge && this.bridgeMode.equals("DIRECT")) {
            DirectProtocol.validateSecret(fileConfiguration.getString("bridge.shared-secret"));
            if (this.cap > 128) {
                throw new IllegalArgumentException("DIRECT mode requires bots.max <= 128");
            }
        }
        if (this.bridge && this.bridgeMode.equals("REDIS")) {
            object = new RedisClient(fileConfiguration.getString("bridge.redis-url"));
            ((RedisClient)object).close();
        }
        object = fileConfiguration.getString("bots.ip-prefix", "192.0.2.");
        new BotIdentity(UUID.randomUUID(), "ValidateBot", this.server, (String)object + "1", this.portMin, this.pingDefault);
    }

    private int range(String string, int n, int n2) {
        int n3 = this.config.getInt(string);
        if (n3 < n || n3 > n2) {
            throw new IllegalArgumentException(string + " must be " + n + ".." + n2);
        }
        return n3;
    }

    private void ordered(String string, String string2, int n, int n2) {
        int n3 = this.range(string, n, n2);
        this.range(string2, n3, n2);
    }

    public int target(int n) {
        int n2 = this.config.getInt("auto-join.base");
        double d = this.config.getDouble("auto-join.percent-of-human-players");
        if (this.config.getBoolean("fluctuation.enabled")) {
            for (Window window : this.windows) {
                if (!Population.active(ZonedDateTime.now(this.zone), window.days(), window.start(), window.end())) continue;
                n2 += window.base();
                d += window.percent();
            }
        }
        return Population.target(n2, d, n, this.config.getInt("auto-join.min"), this.config.getInt("auto-join.max"));
    }

    public record Window(Set<DayOfWeek> days, LocalTime start, LocalTime end, int base, double percent) {
    }
}

