import dev.coremaker.shared.*;
import java.time.*;
import java.util.*;
import java.io.*;

public final class SharedTest {
    private static int checks;
    private static void check(boolean condition, String message) { checks++; if (!condition) throw new AssertionError(message); }
    public static void main(String[] args) throws Exception {
        check(Population.target(0, 150, 10, 0, 40) == 15, "percent target");
        check(Population.target(100, 150, 10, 0, 40) == 40, "cap");
        check(Population.target(-10, 0, 0, 3, 40) == 3, "floor");
        check(Population.ping(100, 200, 12, 25, 180) == 112, "ping increase bounded");
        check(Population.ping(100, 0, 12, 25, 180) == 88, "ping decrease bounded");
        check(Population.ping(26, 0, 12, 25, 180) == 25, "ping lower bound");
        var zone = ZoneId.of("Asia/Dhaka"); var friday = Set.of(DayOfWeek.FRIDAY);
        check(Population.active(ZonedDateTime.of(2026,10,23,23,0,0,0,zone), friday, LocalTime.of(18,0), LocalTime.of(2,0)), "Friday evening");
        check(Population.active(ZonedDateTime.of(2026,10,24,1,0,0,0,zone), friday, LocalTime.of(18,0), LocalTime.of(2,0)), "cross-midnight starts on Friday");
        check(!Population.active(ZonedDateTime.of(2026,10,23,1,0,0,0,zone), friday, LocalTime.of(18,0), LocalTime.of(2,0)), "Friday early is Thursday window");
        check(!Population.active(ZonedDateTime.of(2026,10,24,2,0,0,0,zone), friday, LocalTime.of(18,0), LocalTime.of(2,0)), "end is exclusive");
        check(BotIdentity.uuid("network", "CopperFox").equals(BotIdentity.uuid("network", "copperfox")), "case insensitive identity");
        check(!BotIdentity.uuid("network", "CopperFox").equals(BotIdentity.uuid("other", "CopperFox")), "network isolation");
        var bot = new BotIdentity(BotIdentity.uuid("test", "TestBot"), "TestBot", "main", "192.0.2.1", 35000, 70);
        var snapshot = new Snapshot("main", "main#session", List.of(bot));
        check(Snapshot.decode(snapshot.encode()).equals(snapshot), "snapshot round trip");
        check(Snapshot.decode(new Snapshot("main", "main#session", List.of()).encode()).bots().isEmpty(), "empty snapshot");
        try { Snapshot.decode("invalid!"); throw new AssertionError("accepted invalid snapshot"); } catch (IOException expected) { checks++; }
        try { new BotIdentity(UUID.randomUUID(), "Invalid Name", "main", "192.0.2.1", 30000, 70); throw new AssertionError(); } catch (IllegalArgumentException expected) { checks++; }
        try { new BotIdentity(UUID.randomUUID(), "ValidName", "main", "999.0.0.1", 30000, 70); throw new AssertionError(); } catch (IllegalArgumentException expected) { checks++; }
        String secret = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        String request = DirectProtocol.request("test", "main", secret);
        String requestId = DirectProtocol.authenticate(request, "test", "main", secret);
        check(requestId != null, "direct signed challenge authenticates");
        check(DirectProtocol.authenticate(request, "other", "main", secret) == null, "direct network separation");
        check(DirectProtocol.authenticate(request, "test", "lobby", secret) == null, "direct backend separation");
        check(DirectProtocol.authenticate(request, "test", "main", secret + "wrong") == null, "direct wrong key rejected");
        check(DirectProtocol.authenticate("public.example.com", "test", "main", secret) == null, "ordinary ping has no roster access");
        String response = DirectProtocol.response("test", secret, requestId, 12, snapshot);
        check(DirectProtocol.verify(response, request, "test", "main", secret).snapshot().equals(snapshot), "direct authenticated roster round trip");
        check(DirectProtocol.verify(response, request, "test", "main", secret).graceSeconds() == 12, "restart grace is authenticated");
        try { DirectProtocol.verify(response.replace("|12|", "|180|"), request, "test", "main", secret); throw new AssertionError("accepted altered grace"); } catch (IOException expected) { checks++; }
        try { DirectProtocol.verify(response, DirectProtocol.request("test", "main", secret), "test", "main", secret); throw new AssertionError("accepted reply to another challenge"); } catch (IOException expected) { checks++; }
        try { DirectProtocol.verify(response, request, "test", "main", secret + "wrong"); throw new AssertionError("accepted wrong response key"); } catch (IOException expected) { checks++; }
        var wrongHome = new Snapshot("main", "main#session", List.of(new BotIdentity(bot.id(), bot.name(), "lobby", bot.ip(), bot.port(), 70)));
        try { DirectProtocol.verify(DirectProtocol.response("test", secret, requestId, 12, wrongHome), request, "test", "main", secret); throw new AssertionError("accepted wrong home identity"); } catch (IOException expected) { checks++; }
        try { DirectProtocol.validateSecret("CHANGE_TO_A_PRIVATE_RANDOM_SECRET_AT_LEAST_32_CHARACTERS"); throw new AssertionError("accepted example key"); } catch (IllegalArgumentException expected) { checks++; }
        List<BotIdentity> large = new ArrayList<>(); String longHome = "m".repeat(40);
        for (int i=0;i<128;i++) { String name=String.format("DirectBot%07d",i); large.add(new BotIdentity(BotIdentity.uuid("test",name),name,longHome,"192.168.100.254",65535,5000)); }
        var maximum = new Snapshot(longHome,longHome+"#"+UUID.randomUUID(),large);
        String challenge = DirectProtocol.request("test",longHome,secret);
        String maximumWire = DirectProtocol.response("test",secret,DirectProtocol.authenticate(challenge,"test",longHome,secret),3600,maximum);
        check(maximumWire.length() < 24000, "maximum direct roster fits status JSON text budget");
        check(DirectProtocol.verify(maximumWire,challenge,"test",longHome,secret).snapshot().bots().size()==128,"maximum direct roster authenticates without truncation");
        large.add(large.getFirst());
        try { DirectProtocol.response("test",secret,requestId,12,new Snapshot(longHome,longHome+"#session",large)); throw new AssertionError("accepted roster over direct capacity"); } catch (IllegalArgumentException expected) { checks++; }
        if (args.length > 0) {
            String prefix = "coremaker-test:" + UUID.randomUUID() + ":";
            try (var redis = new RedisClient(args[0])) {
                redis.set(prefix + "wire", snapshot.encode(), 5000);
                check(Snapshot.decode(redis.get(prefix + "wire")).equals(snapshot), "real Redis snapshot");
                check(redis.claim(prefix + "owner", "main#one", 2000), "claim empty");
                check(redis.claim(prefix + "owner", "main#one", 2000), "renew own claim");
                check(!redis.claim(prefix + "owner", "main#two", 2000), "reject concurrent owner");
                redis.release(prefix + "owner", "main#two"); check("main#one".equals(redis.get(prefix + "owner")), "fenced release");
                redis.release(prefix + "owner", "main#one"); check(redis.get(prefix + "owner") == null, "release owner");
                check(redis.claim(prefix + "expires", "main#one", 100), "expiring lease"); Thread.sleep(180);
                check(redis.claim(prefix + "expires", "main#two", 1000), "claim expired lease");
                check(redis.scan(prefix + "*").contains(prefix + "wire"), "SCAN");
                for (String key : redis.scan(prefix + "*")) redis.command("DEL", key);
            }
        }
        System.out.println("PASS: " + checks + " shared/Redis checks");
    }
}
