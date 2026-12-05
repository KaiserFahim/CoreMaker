package dev.coremaker.paper;

import org.bukkit.GameMode;
import org.bukkit.configuration.file.FileConfiguration;
import dev.coremaker.shared.Population;
import java.time.*;
import java.util.*;

public final class Settings {
    public final FileConfiguration config;
    public final String server, network, bridgeMode;
    public final int cap, reserve, portMin, portMax, pingMin, pingMax, pingDefault, pingStep;
    public final boolean bridge;
    public final List<Window> windows = new ArrayList<>();
    public final ZoneId zone;
    public record Window(Set<DayOfWeek> days, LocalTime start, LocalTime end, int base, double percent) {}
    public Settings(FileConfiguration c) {
        config = c; server = c.getString("server-name", "main"); network = c.getString("network-id", "my-network");
        if (!server.matches("[A-Za-z0-9_-]{1,40}") || !network.matches("[A-Za-z0-9_-]{1,40}")) throw new IllegalArgumentException("server-name/network-id: use letters, numbers, _ or - (1-40 characters)");
        cap = range("bots.max", 0, 1000); reserve = range("bots.reserve-human-slots", 0, 1000);
        portMin = range("bots.port-min", 1024, 65535); portMax = range("bots.port-max", portMin, 65535);
        pingMin = range("ping.min", 0, 5000); pingMax = range("ping.max", pingMin, 5000);
        pingDefault = range("ping.default", pingMin, pingMax); pingStep = range("ping.max-step", 1, 1000);
        if (!Set.of("MATCH_PLAYERS", "CONFIGURED").contains(c.getString("ping.mode"))) throw new IllegalArgumentException("ping.mode must be MATCH_PLAYERS or CONFIGURED");
        GameMode.valueOf(c.getString("bots.game-mode", "SURVIVAL"));
        range("auto-join.min", 0, cap); range("auto-join.max", c.getInt("auto-join.min"), cap);
        range("auto-join.base", 0, 1000);
        double percent = c.getDouble("auto-join.percent-of-human-players");
        if (!Double.isFinite(percent) || percent < 0 || percent > 10000) throw new IllegalArgumentException("Invalid auto-join percent");
        ordered("auto-join.interval-min-seconds", "auto-join.interval-max-seconds", 1, 86400);
        ordered("auto-join.lifetime-min-minutes", "auto-join.lifetime-max-minutes", 1, 10080);
        range("ping.update-seconds", 1, 3600);
        range("ping.increase-chance", 0, 100); range("ping.decrease-chance", 0, 100);
        range("ping.increase-step", 1, 1000); range("ping.decrease-step", 1, 1000);
        range("behaviour.look-interval-seconds", 1, 3600); range("behaviour.respawn-after-seconds", 1, 3600);
        range("bots.save-interval-seconds", 10, 3600); range("bots.restore-interval-ticks", 1, 1200);
        ordered("simple-chat.idle-min-seconds", "simple-chat.idle-max-seconds", 1, 86400);
        ordered("simple-chat.delay-min-seconds", "simple-chat.delay-max-seconds", 0, 300);
        range("simple-chat.typing-chars-per-second", 1, 100); range("simple-chat.cooldown-seconds", 1, 86400);
        range("simple-chat.join-chance", 0, 100); range("simple-chat.greeting-chance", 0, 100);
        range("simple-chat.greeting-max-bots", 0, 100);
        zone = ZoneId.of(c.getString("fluctuation.timezone", "UTC"));
        var w = c.getConfigurationSection("fluctuation.windows");
        if (w != null) for (String key : w.getKeys(false)) {
            var section = w.getConfigurationSection(key); if (section == null) continue;
            Set<DayOfWeek> days = new HashSet<>(); for (String d : section.getStringList("days")) days.add(DayOfWeek.valueOf(d));
            windows.add(new Window(Set.copyOf(days), LocalTime.parse(section.getString("start", "18:00")), LocalTime.parse(section.getString("end", "23:00")), section.getInt("base-bonus"), section.getDouble("percent-bonus")));
        }
        bridge = c.getBoolean("bridge.enabled");
        bridgeMode = c.getString("bridge.mode", "REDIS").toUpperCase(Locale.ROOT);
        if (!Set.of("DIRECT", "REDIS").contains(bridgeMode)) throw new IllegalArgumentException("bridge.mode must be DIRECT or REDIS");
        range("bridge.publish-interval-seconds", 1, 30); range("bridge.lease-seconds", 5, 120);
        if (c.getInt("bridge.lease-seconds") < c.getInt("bridge.publish-interval-seconds") * 3 + 2) throw new IllegalArgumentException("bridge.lease-seconds must be at least 3 x publish-interval + 2");
        range("bridge.restart-grace-seconds", 0, 3600);
        if (bridge && bridgeMode.equals("DIRECT")) {
            dev.coremaker.shared.DirectProtocol.validateSecret(c.getString("bridge.shared-secret"));
            if (cap > dev.coremaker.shared.DirectProtocol.MAX_BOTS) throw new IllegalArgumentException("DIRECT mode requires bots.max <= " + dev.coremaker.shared.DirectProtocol.MAX_BOTS);
        }
        if (bridge && bridgeMode.equals("REDIS")) try (var ignored = new dev.coremaker.shared.RedisClient(c.getString("bridge.redis-url"))) {}
        String prefix = c.getString("bots.ip-prefix", "192.0.2.");
        new dev.coremaker.shared.BotIdentity(UUID.randomUUID(), "ValidateBot", server, prefix + "1", portMin, pingDefault);
    }
    private int range(String path, int min, int max) { int n = config.getInt(path); if (n < min || n > max) throw new IllegalArgumentException(path + " must be " + min + ".." + max); return n; }
    private void ordered(String a, String b, int min, int max) { int low = range(a, min, max); range(b, low, max); }
    public int target(int humans) {
        int base = config.getInt("auto-join.base"); double percent = config.getDouble("auto-join.percent-of-human-players");
        if (config.getBoolean("fluctuation.enabled")) for (Window w : windows) if (Population.active(ZonedDateTime.now(zone), w.days(), w.start(), w.end())) { base += w.base(); percent += w.percent(); }
        return Population.target(base, percent, humans, config.getInt("auto-join.min"), config.getInt("auto-join.max"));
    }
}
