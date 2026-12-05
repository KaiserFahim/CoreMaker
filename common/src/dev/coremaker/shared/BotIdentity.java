package dev.coremaker.shared;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

public record BotIdentity(UUID id, String name, String home, String ip, int port, int ping) {
    public static UUID uuid(String network, String name) {
        return UUID.nameUUIDFromBytes(("CoreMaker:" + network + ":" + name.toLowerCase(java.util.Locale.ROOT)).getBytes(StandardCharsets.UTF_8));
    }
    public BotIdentity withPing(int ping) { return new BotIdentity(id, name, home, ip, port, ping); }
    public BotIdentity {
        if (id == null || !name.matches("[A-Za-z0-9_]{3,16}") || !home.matches("[A-Za-z0-9_-]{1,40}")) throw new IllegalArgumentException("Invalid bot identity");
        if (port < 1024 || port > 65535 || ping < 0 || ping > 5000) throw new IllegalArgumentException("Invalid port or ping");
        if (!ip.matches("(?:[0-9]{1,3}\\.){3}[0-9]{1,3}")) throw new IllegalArgumentException("Invalid IPv4 address");
        for (String part : ip.split("\\.")) if (Integer.parseInt(part) > 255) throw new IllegalArgumentException("Invalid IPv4 address");
    }
}
