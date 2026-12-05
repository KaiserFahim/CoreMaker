/*
 * Decompiled with CFR 0.152.
 */
package dev.coremaker.paper;

import dev.coremaker.paper.Settings;
import dev.coremaker.shared.BotIdentity;
import dev.coremaker.shared.DirectProtocol;
import dev.coremaker.shared.Snapshot;
import java.util.List;
import java.util.UUID;

public final class DirectStatusBridge {
    private final String server;
    private final String network;
    private final String secret;
    private final String session;
    private final int grace;
    private volatile Snapshot snapshot;
    private volatile long lastRequest;

    public DirectStatusBridge(Settings settings) {
        this.server = settings.server;
        this.network = settings.network;
        this.secret = settings.config.getString("bridge.shared-secret");
        DirectProtocol.validateSecret(this.secret);
        this.session = this.server + "#" + String.valueOf(UUID.randomUUID());
        this.grace = settings.config.getInt("bridge.restart-grace-seconds");
        this.snapshot = new Snapshot(this.server, this.session, List.of());
    }

    public void snapshot(List<BotIdentity> list) {
        this.snapshot = new Snapshot(this.server, this.session, list);
    }

    public String respond(String string) {
        String string2 = DirectProtocol.authenticate(string, this.network, this.server, this.secret);
        if (string2 == null) {
            return null;
        }
        this.lastRequest = System.nanoTime();
        return DirectProtocol.response(this.network, this.secret, string2, this.grace, this.snapshot);
    }

    public String status() {
        return this.lastRequest > 0L && System.nanoTime() - this.lastRequest < 35000000000L ? "Direct connected" : "Direct ready; waiting for proxy";
    }
}

