package dev.coremaker.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.PostOrder;
import com.velocitypowered.api.event.proxy.*;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.server.ServerPing;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.scheduler.ScheduledTask;
import dev.coremaker.shared.*;
import net.kyori.adventure.text.Component;
import org.slf4j.Logger;
import java.nio.file.*;
import java.io.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import com.velocitypowered.api.event.connection.PreLoginEvent;

/** Synchronizes backend bot snapshots into Velocity's player registries and public pings. */
public final class CoreMakerVelocity {
    private final ProxyServer proxy;
    private final Logger logger;
    private final Path directory;
    private RedisClient redis;
    private DirectStatusPoller direct;
    private String bridgeMode;
    private ScheduledTask poll;
    private volatile List<BotIdentity> cached = List.of();
    private volatile long lastSuccess;
    private String prefix;
    private List<String> servers;
    private Set<String> realIps;
    private int maximum, sampleSize;
    private boolean warned;
    private NativeVelocityRegistry registry;
    private final ConcurrentHashMap<String, Long> reservations = new ConcurrentHashMap<>();
    private int maxVirtual;
    @Inject public CoreMakerVelocity(ProxyServer proxy, Logger logger, @DataDirectory Path directory) { this.proxy = proxy; this.logger = logger; this.directory = directory; }
    @Subscribe public void start(ProxyInitializeEvent event) {
        try {
            Files.createDirectories(directory); Path config = directory.resolve("config.properties");
            if (!Files.exists(config)) try (InputStream in = getClass().getResourceAsStream("/config.properties")) { Files.copy(Objects.requireNonNull(in), config); }
            var settings = new Properties(); try (Reader in = Files.newBufferedReader(config)) { settings.load(in); }
            String network = settings.getProperty("network-id", "my-network"); if (!network.matches("[A-Za-z0-9_-]{1,40}")) throw new IllegalArgumentException("Invalid network-id");
            prefix = "coremaker:" + network + ":";
            bridgeMode = settings.getProperty("bridge-mode", "REDIS").toUpperCase(Locale.ROOT);
            if (!Set.of("DIRECT", "REDIS").contains(bridgeMode)) throw new IllegalArgumentException("bridge-mode must be DIRECT or REDIS");
            servers = Arrays.stream(settings.getProperty("servers", "main").split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
            if (servers.isEmpty() || servers.stream().anyMatch(s -> !s.matches("[A-Za-z0-9_-]{1,40}"))) throw new IllegalArgumentException("Configure valid backend names under servers");
            if (bridgeMode.equals("DIRECT")) {
                Map<String, java.net.InetSocketAddress> endpoints = new LinkedHashMap<>();
                if (servers.size() > 16) throw new IllegalArgumentException("Direct mode supports at most 16 backends");
                for (String name : servers) {
                    var registered = proxy.getServer(name).orElseThrow(() -> new IllegalArgumentException("Unknown Main server: " + name));
                    var address = registered.getServerInfo().getAddress();
                    String host = settings.getProperty("direct." + name + ".host", address.getHostString());
                    int port = Integer.parseInt(settings.getProperty("direct." + name + ".port", Integer.toString(address.getPort())));
                    if (host.isBlank() || port < 1 || port > 65535) throw new IllegalArgumentException("Invalid direct Main address");
                    endpoints.put(name, new java.net.InetSocketAddress(host, port));
                }
                direct = new DirectStatusPoller(network, settings.getProperty("shared-secret"), endpoints);
            } else redis = new RedisClient(settings.getProperty("redis-url"));
            realIps = new HashSet<>(Arrays.stream(settings.getProperty("real-count-for-ips", "").split(",")).map(String::trim).toList());
            maximum = Integer.parseInt(settings.getProperty("minimum-max-players", "100")); sampleSize = Integer.parseInt(settings.getProperty("sample-size", "12"));
            int seconds = Integer.parseInt(settings.getProperty("poll-seconds", "2")); if (seconds < 1 || seconds > 30 || sampleSize < 0 || sampleSize > 100 || maximum < 1) throw new IllegalArgumentException("Invalid poll/sample/capacity settings");
            maxVirtual = Integer.parseInt(settings.getProperty("max-virtual-players", "1000"));
            if (maxVirtual < 1 || maxVirtual > 10000) throw new IllegalArgumentException("max-virtual-players must be 1..10000");
            Set<String> botPermissions = new HashSet<>(Arrays.stream(settings.getProperty("bot-permissions", "coremaker.bot").split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList());
            if (!(proxy instanceof com.velocitypowered.proxy.VelocityServer implementation)) throw new IllegalStateException("Unsupported Velocity implementation");
            registry = new NativeVelocityRegistry(implementation, botPermissions);
            poll = proxy.getScheduler().buildTask(this, this::refresh).repeat(Duration.ofSeconds(seconds)).schedule();
            proxy.getCommandManager().register(proxy.getCommandManager().metaBuilder("coremakerproxy").plugin(this).build(), new SimpleCommand() {
                @Override public void execute(Invocation invocation) {
                    int valid = 0;
                    for (UUID id : registry.ids()) {
                        var player = proxy.getPlayer(id).orElse(null);
                        if (player != null && player.isActive() && proxy.getPlayer(player.getUsername()).orElse(null) == player && player.getCurrentServer().isPresent() && player.getCurrentServer().get().getServer().getPlayersConnected().contains(player) && player.hasPermission("coremaker.bot")) valid++;
                    }
                    invocation.source().sendMessage(Component.text("CoreMaker: " + registry.size() + " virtual players, API checks " + valid + "/" + registry.size() + ", Velocity getPlayerCount=" + proxy.getPlayerCount() + ", getAllPlayers=" + proxy.getAllPlayers().size() + ", " + (direct != null ? "Direct " + direct.status() : "Redis " + (healthy() ? "connected" : "unavailable")) + ". Names: " + String.join(", ", registry.names())));
                }
                @Override public boolean hasPermission(Invocation invocation) { return invocation.source().hasPermission("coremaker.proxy.admin"); }
            });
            logger.info("CoreMaker Velocity ready ({}). Bots remain assigned to Main; Limbo routing is untouched.", bridgeMode);
        } catch (Exception | LinkageError e) { logger.error("CoreMaker Velocity could not initialize: check configuration, Main server name, shared secret and Velocity compatibility. Error type: {}", e.getClass().getSimpleName()); if (registry != null) registry.close(); if (direct != null) direct.close(); if (redis != null) redis.close(); }
    }
    private synchronized void refresh() {
        try {
            LinkedHashMap<UUID, BotIdentity> bots = new LinkedHashMap<>();
            if (direct != null) for (BotIdentity bot : direct.poll()) bots.putIfAbsent(bot.id(), bot);
            else for (String name : servers) {
                String wire = redis.get(prefix + "live:" + name);
                if (wire == null) wire = redis.get(prefix + "roster:" + name);
                if (wire == null) continue;
                Snapshot snapshot = Snapshot.decode(wire); if (!snapshot.server().equals(name)) continue;
                for (BotIdentity bot : snapshot.bots()) bots.putIfAbsent(bot.id(), bot);
            }
            reservations.values().removeIf(until -> until < System.currentTimeMillis());
            cached = bots.values().stream().limit(maxVirtual).toList();
            registry.reconcile(cached, Set.copyOf(reservations.keySet()));
            lastSuccess = System.nanoTime();
            if (warned) { logger.info("CoreMaker bridge polling recovered."); warned = false; }
        } catch (Exception | LinkageError e) {
            // A Redis outage must never create indefinitely cached phantom counts.
            cached = List.of(); if (registry != null) registry.close(); if (!warned) { logger.warn("CoreMaker bridge/registration unavailable ({}); virtual entries removed until it recovers.", e.getClass().getSimpleName()); warned = true; } if (redis != null) redis.close();
        }
    }
    private boolean healthy() { return lastSuccess > 0 && System.nanoTime() - lastSuccess < 35_000_000_000L; }
    private List<BotIdentity> visible() {
        if (!healthy()) return List.of();
        Set<String> humans = new HashSet<>(); for (var player : proxy.getAllPlayers()) if (!registry.owns(player.getUniqueId())) humans.add(player.getUsername().toLowerCase(Locale.ROOT));
        return cached.stream().filter(bot -> !humans.contains(bot.name().toLowerCase(Locale.ROOT))).toList();
    }
    @Subscribe(order = PostOrder.LAST) public void ping(ProxyPingEvent event) {
        if ((redis == null && direct == null) || servers == null || registry == null) return;
        boolean realOnly = realIps.contains(event.getConnection().getRemoteAddress().getAddress().getHostAddress());
        var players = proxy.getAllPlayers().stream().filter(p -> !realOnly || !registry.owns(p.getUniqueId())).toList();
        int total = players.size();
        var builder = event.getPing().asBuilder().onlinePlayers(total).maximumPlayers(Math.max(total, Math.max(maximum, event.getPing().asBuilder().getMaximumPlayers()))).clearSamplePlayers();
        List<ServerPing.SamplePlayer> sample = new ArrayList<>();
        for (var player : players) { if (sample.size() >= sampleSize) break; sample.add(new ServerPing.SamplePlayer(player.getUsername(), player.getUniqueId())); }
        builder.samplePlayers(sample); event.setPing(builder.build());
    }
    @Subscribe(order = PostOrder.FIRST) public void humanLogin(PreLoginEvent event) {
        if (registry == null) return;
        reservations.put(event.getUsername().toLowerCase(Locale.ROOT), System.currentTimeMillis() + 30000);
        registry.removeName(event.getUsername());
    }
    @Subscribe(order = PostOrder.LAST) public void botRouting(com.velocitypowered.api.event.player.ServerPreConnectEvent event) {
        if (registry != null && registry.owns(event.getPlayer().getUniqueId())) event.setResult(com.velocitypowered.api.event.player.ServerPreConnectEvent.ServerResult.denied());
    }
    @Subscribe public void stop(ProxyShutdownEvent event) {
        if (poll != null) poll.cancel(); if (direct != null) direct.close();
        synchronized (this) { if (registry != null) registry.close(); if (redis != null) redis.close(); cached = List.of(); }
    }
}
