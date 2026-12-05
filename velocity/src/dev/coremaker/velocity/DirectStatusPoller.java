package dev.coremaker.velocity;

import com.google.gson.*;
import dev.coremaker.shared.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** Polls authenticated status over the existing Main Minecraft port, even with zero humans online. */
public final class DirectStatusPoller implements AutoCloseable {
    private final String network, secret;
    private final Map<String, InetSocketAddress> endpoints;
    private final Map<String, Cached> cache = new HashMap<>();
    private volatile String status = "waiting for Main";
    private volatile boolean closed;
    private volatile Socket active;
    private record Cached(DirectProtocol.Reply reply, long received) {}
    public DirectStatusPoller(String network, String secret, Map<String, InetSocketAddress> endpoints) {
        DirectProtocol.validateSecret(secret); this.network = network; this.secret = secret; this.endpoints = Map.copyOf(endpoints);
        if (endpoints.isEmpty()) throw new IllegalArgumentException("No direct Main endpoints configured");
    }
    public synchronized List<BotIdentity> poll() {
        if (closed) return List.of();
        int connected = 0, retained = 0; String issue = "Main unreachable";
        for (var endpoint : endpoints.entrySet()) {
            try {
                var reply = read(endpoint.getKey(), endpoint.getValue());
                cache.put(endpoint.getKey(), new Cached(reply, System.nanoTime())); connected++;
            } catch (DirectProtocol.AuthenticationException invalid) {
                cache.remove(endpoint.getKey()); issue = "authentication failed; check Main bridge settings, secret and clock";
                continue;
            } catch (IOException | RuntimeException unavailable) {
                issue = "Main unreachable or status response invalid";
                var last = cache.get(endpoint.getKey());
                if (last != null && System.nanoTime() - last.received() > last.reply().graceSeconds() * 1_000_000_000L) cache.remove(endpoint.getKey());
                else if (last != null) retained++;
            }
        }
        status = connected == endpoints.size() ? "connected" : issue + (retained > 0 ? "; restart grace active" : "");
        var result = new LinkedHashMap<UUID, BotIdentity>();
        for (var c : cache.values()) for (var bot : c.reply().snapshot().bots()) result.putIfAbsent(bot.id(), bot);
        return List.copyOf(result.values());
    }
    private DirectProtocol.Reply read(String server, InetSocketAddress endpoint) throws IOException {
        String host = DirectProtocol.request(network, server, secret);
        try (Socket socket = new Socket()) {
            active = socket; if (closed) throw new IOException("Bridge closed");
            socket.connect(endpoint, 2000); socket.setSoTimeout(2500);
            var out = new DataOutputStream(socket.getOutputStream());
            var bytes = new ByteArrayOutputStream(); var handshake = new DataOutputStream(bytes);
            writeVarInt(handshake, 0); writeVarInt(handshake, 776);
            byte[] hostname = host.getBytes(StandardCharsets.UTF_8); writeVarInt(handshake, hostname.length); handshake.write(hostname);
            handshake.writeShort(endpoint.getPort()); writeVarInt(handshake, 1);
            writeVarInt(out, bytes.size()); out.write(bytes.toByteArray()); out.writeByte(1); out.writeByte(0); out.flush();
            var input = new DataInputStream(socket.getInputStream()); int length = readVarInt(input);
            if (length < 3 || length > DirectProtocol.MAX_RESPONSE) throw new IOException("Invalid status packet length");
            byte[] frame = input.readNBytes(length); if (frame.length != length) throw new EOFException("Truncated status frame");
            var packet = new DataInputStream(new ByteArrayInputStream(frame));
            if (readVarInt(packet) != 0) throw new IOException("Invalid status packet ID");
            int textLength = readVarInt(packet); if (textLength < 0 || textLength > packet.available()) throw new IOException("Invalid status string length");
            String json = new String(packet.readNBytes(textLength), StandardCharsets.UTF_8);
            if (packet.available() != 0) throw new IOException("Trailing status bytes");
            JsonObject response = JsonParser.parseString(json).getAsJsonObject();
            return DirectProtocol.verify(text(response.get("description")), host, network, server, secret);
        } finally { active = null; }
    }
    private static String text(JsonElement element) {
        if (element == null || element.isJsonNull()) return "";
        if (element.isJsonPrimitive()) return element.getAsString();
        StringBuilder text = new StringBuilder();
        if (element.isJsonArray()) { for (JsonElement child : element.getAsJsonArray()) text.append(text(child)); }
        else { var object = element.getAsJsonObject(); if (object.has("text")) text.append(object.get("text").getAsString()); if (object.has("extra")) text.append(text(object.get("extra"))); }
        return text.toString();
    }
    private static int readVarInt(DataInputStream in) throws IOException {
        int value = 0; for (int i = 0; i < 5; i++) { int b = in.readUnsignedByte(); if (i == 4 && (b & 0xf0) != 0) throw new IOException("Invalid VarInt"); value |= (b & 127) << (7*i); if ((b & 128) == 0) return value; } throw new IOException("VarInt too long");
    }
    private static void writeVarInt(DataOutputStream out, int value) throws IOException { while ((value & ~127) != 0) { out.writeByte((value & 127) | 128); value >>>= 7; } out.writeByte(value); }
    public String status() { return status; }
    @Override public void close() { closed = true; Socket socket = active; if (socket != null) try { socket.close(); } catch (IOException ignored) {} }
}
