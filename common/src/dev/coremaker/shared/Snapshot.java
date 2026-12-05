package dev.coremaker.shared;

import java.io.*;
import java.util.*;

/** A bounded, versioned wire format. No Java object deserialization. */
public record Snapshot(String server, String session, List<BotIdentity> bots) {
    public Snapshot { bots = List.copyOf(bots); }
    public String encode() {
        try {
            var bytes = new ByteArrayOutputStream();
            var out = new DataOutputStream(bytes);
            out.writeInt(1); out.writeUTF(server); out.writeUTF(session); out.writeInt(bots.size());
            for (var b : bots) {
                out.writeUTF(b.id().toString()); out.writeUTF(b.name()); out.writeUTF(b.home());
                out.writeUTF(b.ip()); out.writeInt(b.port()); out.writeInt(b.ping());
            }
            return Base64.getEncoder().encodeToString(bytes.toByteArray());
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }
    public static Snapshot decode(String encoded) throws IOException {
        if (encoded.length() > 4_000_000) throw new IOException("Snapshot too large");
        try (var in = new DataInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(encoded)))) {
            if (in.readInt() != 1) throw new IOException("Unknown snapshot version");
            String server = in.readUTF(), session = in.readUTF();
            if (!server.matches("[A-Za-z0-9_-]{1,40}") || !session.startsWith(server + "#")) throw new IOException("Invalid server/session");
            int count = in.readInt();
            if (count < 0 || count > 10000) throw new IOException("Invalid bot count");
            List<BotIdentity> bots = new ArrayList<>();
            for (int i = 0; i < count; i++) bots.add(new BotIdentity(UUID.fromString(in.readUTF()), in.readUTF(), in.readUTF(), in.readUTF(), in.readInt(), in.readInt()));
            if (in.available() != 0) throw new IOException("Trailing snapshot data");
            return new Snapshot(server, session, bots);
        } catch (IllegalArgumentException e) { throw new IOException("Invalid snapshot", e); }
    }
}
