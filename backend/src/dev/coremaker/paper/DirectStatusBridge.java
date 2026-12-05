package dev.coremaker.paper;

import dev.coremaker.shared.*;
import java.util.*;

/** Immutable roster published by the server thread; status callbacks never touch Bukkit players. */
public final class DirectStatusBridge {
    private final String server, network, secret, session;
    private final int grace;
    private volatile Snapshot snapshot;
    private volatile long lastRequest;
    public DirectStatusBridge(Settings settings) {
        server = settings.server; network = settings.network; secret = settings.config.getString("bridge.shared-secret");
        DirectProtocol.validateSecret(secret);
        session = server + "#" + UUID.randomUUID(); grace = settings.config.getInt("bridge.restart-grace-seconds");
        snapshot = new Snapshot(server, session, List.of());
    }
    public void snapshot(List<BotIdentity> bots) { snapshot = new Snapshot(server, session, bots); }
    public String respond(String hostname) {
        String request = DirectProtocol.authenticate(hostname, network, server, secret);
        if (request == null) return null;
        lastRequest = System.nanoTime();
        return DirectProtocol.response(network, secret, request, grace, snapshot);
    }
    public String status() { return lastRequest > 0 && System.nanoTime() - lastRequest < 35_000_000_000L ? "Direct connected" : "Direct ready; waiting for proxy"; }
}
