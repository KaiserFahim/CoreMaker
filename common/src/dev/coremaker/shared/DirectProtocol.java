package dev.coremaker.shared;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Instant;
import java.util.*;
import java.io.IOException;

/** Authenticated request/response envelopes carried by ordinary Minecraft status packets. */
public final class DirectProtocol {
    public static final int MAX_RESPONSE = 131072;
    public static final int MAX_BOTS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();
    private DirectProtocol() {}
    public static void validateSecret(String secret) {
        if (secret == null || secret.length() < 32 || secret.length() > 256 || secret.startsWith("CHANGE"))
            throw new IllegalArgumentException("Direct bridge requires the same private shared-secret (32..256 characters) on Main and Velocity");
    }
    private static String sign(String key, String message) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(message.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }
    private static boolean matches(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.US_ASCII), b.getBytes(StandardCharsets.US_ASCII));
    }
    public static String request(String network, String server, String secret) {
        byte[] random = new byte[16]; RANDOM.nextBytes(random);
        String id = Instant.now().getEpochSecond() + "." + HexFormat.of().formatHex(random);
        String signature = sign(secret, "request|" + network + "|" + server + "|" + id);
        return "cm2." + id + "." + signature.substring(0,32) + "." + signature.substring(32) + ".invalid";
    }
    public static String authenticate(String host, String network, String server, String secret) {
        if (host == null || host.length() > 200) return null;
        String[] p = host.split("\\.");
        if (p.length != 6 || !p[0].equals("cm2") || !p[5].equals("invalid") || !p[1].matches("[0-9]{1,12}") || !p[2].matches("[0-9a-f]{32}") || !p[3].matches("[0-9a-f]{32}") || !p[4].matches("[0-9a-f]{32}")) return null;
        long seconds = Long.parseLong(p[1]);
        if (Math.abs(Instant.now().getEpochSecond() - seconds) > 120) return null;
        String id = p[1] + "." + p[2];
        return matches(sign(secret, "request|" + network + "|" + server + "|" + id), p[3] + p[4]) ? id : null;
    }
    public static String response(String network, String secret, String requestId, int grace, Snapshot snapshot) {
        if (snapshot.bots().size() > MAX_BOTS) throw new IllegalArgumentException("Direct bridge supports at most " + MAX_BOTS + " bots per Main");
        String body = "CM2|" + requestId + "|" + grace + "|" + snapshot.encode();
        String result = body + "|" + sign(secret, "response|" + network + "|" + snapshot.server() + "|" + body);
        if (result.length() > 24000) throw new IllegalArgumentException("Direct snapshot exceeds status text budget");
        return result;
    }
    public record Reply(Snapshot snapshot, int graceSeconds) {}
    public static final class AuthenticationException extends IOException {
        public AuthenticationException(String message) { super(message); }
    }
    public static Reply verify(String response, String requestHost, String network, String server, String secret) throws IOException {
        if (response == null || response.length() > MAX_RESPONSE) throw new AuthenticationException("Missing or oversized direct response");
        String[] p = response.split("\\|", -1);
        String id = authenticate(requestHost, network, server, secret);
        if (p.length != 5 || !p[0].equals("CM2") || id == null || !matches(p[1], id) || !p[2].matches("[0-9]{1,4}") || !p[4].matches("[0-9a-f]{64}")) throw new AuthenticationException("Invalid direct response; check mode, secret, network-id and server-name");
        String body = String.join("|", Arrays.copyOf(p, 4));
        if (!matches(sign(secret, "response|" + network + "|" + server + "|" + body), p[4])) throw new AuthenticationException("Direct response signature did not match");
        int grace = Integer.parseInt(p[2]); if (grace > 3600) throw new AuthenticationException("Invalid restart grace");
        Snapshot snapshot = Snapshot.decode(p[3]);
        if (snapshot.bots().size() > MAX_BOTS) throw new AuthenticationException("Oversized direct roster");
        if (!snapshot.server().equals(server)) throw new AuthenticationException("Unexpected direct backend");
        Set<UUID> ids = new HashSet<>(); Set<String> names = new HashSet<>();
        for (BotIdentity bot : snapshot.bots())
            if (!bot.home().equals(server) || !bot.id().equals(BotIdentity.uuid(network, bot.name())) || !ids.add(bot.id()) || !names.add(bot.name().toLowerCase(Locale.ROOT))) throw new AuthenticationException("Invalid direct identity");
        return new Reply(snapshot, grace);
    }
}
