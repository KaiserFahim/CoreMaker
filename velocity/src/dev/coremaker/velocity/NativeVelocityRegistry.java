package dev.coremaker.velocity;

import com.velocitypowered.api.network.*;
import com.velocitypowered.api.permission.*;
import com.velocitypowered.api.util.GameProfile;
import com.velocitypowered.api.proxy.crypto.IdentifiedKey;
import com.velocitypowered.proxy.VelocityServer;
import com.velocitypowered.proxy.connection.*;
import com.velocitypowered.proxy.connection.client.ConnectedPlayer;
import com.velocitypowered.proxy.connection.backend.VelocityServerConnection;
import com.velocitypowered.proxy.server.VelocityRegisteredServer;
import com.velocitypowered.proxy.protocol.StateRegistry;
import dev.coremaker.shared.BotIdentity;
import io.netty.channel.*;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.ReferenceCountUtil;
import java.net.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;

/** Registration adapter for Velocity 3.5.1 and CTD 4.1.0. Synthetic sessions have no network login. */
public final class NativeVelocityRegistry implements AutoCloseable {
    private final VelocityServer server;
    private final Constructor<ConnectedPlayer> constructor;
    private final Method permissions;
    private final Field ping;
    private final Set<String> botPermissions;
    private final Object registrationTarget, removalTarget;
    private final Method register, unregister, finalizeLogin;
    private final Map<UUID, Entry> entries = new LinkedHashMap<>();
    private record Entry(ConnectedPlayer player, VelocityRegisteredServer backend, MemoryConnection connection) {}

    private static final class MemoryChannel extends EmbeddedChannel {
        private SocketAddress remote;
        MemoryChannel(SocketAddress remote) { super(); this.remote = remote; }
        @Override protected SocketAddress remoteAddress0() { return remote == null ? new InetSocketAddress("192.0.2.1", 30000) : remote; }
        @Override protected SocketAddress localAddress0() { return new InetSocketAddress("127.0.0.1", 0); }
    }
    private static final class MemoryConnection extends MinecraftConnection {
        private final InetSocketAddress address;
        MemoryConnection(BotIdentity b, VelocityServer server) { super(new MemoryChannel(new InetSocketAddress(b.ip(), b.port())), server); address = new InetSocketAddress(b.ip(), b.port()); setType(ConnectionTypes.VANILLA); }
        @Override public ProtocolVersion getProtocolVersion() { return ProtocolVersion.MINECRAFT_26_2; }
        @Override public StateRegistry getState() { return StateRegistry.PLAY; }
        @Override public SocketAddress getRemoteAddress() { return address; }
        @Override public void setState(StateRegistry state) {}
        @Override public void setProtocolVersion(ProtocolVersion protocol) {}
        @Override public ChannelFuture write(Object packet) { ReferenceCountUtil.release(packet); return getChannel().newSucceededFuture(); }
        @Override public void delayedWrite(Object packet) { ReferenceCountUtil.release(packet); }
        @Override public void flush() {}
        @Override public void closeWith(Object packet) { ReferenceCountUtil.release(packet); close(); }
        @Override public void close() { ((EmbeddedChannel) getChannel()).finishAndReleaseAll(); }
        @Override public void close(boolean ignored) { close(); }
    }
    private static final class MemoryBackend extends VelocityServerConnection {
        private final MinecraftConnection memory;
        MemoryBackend(VelocityRegisteredServer backend, ConnectedPlayer player, VelocityServer server, MinecraftConnection memory) { super(backend, null, player, server); this.memory = memory; }
        @Override public MinecraftConnection getConnection() { return memory; }
        @Override public boolean isActive() { return !memory.isClosed(); }
        @Override public void disconnect() {}
        @Override public CompletableFuture<com.velocitypowered.proxy.connection.util.ConnectionRequestResults.Impl> connect() { return CompletableFuture.failedFuture(new UnsupportedOperationException("CoreMaker list-only sessions do not connect to backend sockets")); }
    }
    public NativeVelocityRegistry(VelocityServer server, Set<String> botPermissions) throws ReflectiveOperationException {
        this.server = server; this.botPermissions = Set.copyOf(botPermissions);
        constructor = ConnectedPlayer.class.getDeclaredConstructor(VelocityServer.class, GameProfile.class, MinecraftConnection.class, InetSocketAddress.class, String.class, boolean.class, HandshakeIntent.class, IdentifiedKey.class);
        constructor.setAccessible(true);
        permissions = ConnectedPlayer.class.getDeclaredMethod("setPermissionFunction", PermissionFunction.class); permissions.setAccessible(true);
        ping = ConnectedPlayer.class.getDeclaredField("ping"); ping.setAccessible(true);
        register = server.getClass().getMethod("registerConnection", ConnectedPlayer.class); registrationTarget = server;
        Method removeMethod, finishMethod = null; Object removeTarget;
        try { removeMethod = server.getClass().getMethod("unregisterConnection", ConnectedPlayer.class); removeTarget = server; }
        catch (NoSuchMethodException newerRegistry) {
            removeTarget = server.getClass().getMethod("getPlayerRegistry").invoke(server);
            removeMethod = removeTarget.getClass().getMethod("unregisterConnection", ConnectedPlayer.class);
            finishMethod = removeTarget.getClass().getMethod("finalizeLogin", ConnectedPlayer.class);
        }
        unregister = removeMethod; removalTarget = removeTarget; finalizeLogin = finishMethod;
    }
    public synchronized boolean owns(UUID id) { return entries.containsKey(id); }
    public synchronized int size() { return entries.size(); }
    public synchronized Set<UUID> ids() { return Set.copyOf(entries.keySet()); }
    public synchronized List<String> names() { return entries.values().stream().map(e -> e.player().getUsername()).toList(); }
    public synchronized void removeName(String name) { for (var e : List.copyOf(entries.entrySet())) if (e.getValue().player().getUsername().equalsIgnoreCase(name)) remove(e.getKey()); }
    public synchronized void reconcile(List<BotIdentity> desired, Set<String> humanReservations) throws ReflectiveOperationException {
        Set<UUID> wanted = new HashSet<>();
        for (BotIdentity b : desired) {
            if (humanReservations.contains(b.name().toLowerCase(Locale.ROOT))) continue;
            var backend = ((com.velocitypowered.api.proxy.ProxyServer) server).getServer(b.home()).orElse(null);
            if (!(backend instanceof VelocityRegisteredServer actualBackend)) continue;
            Entry existing = entries.get(b.id());
            if (existing != null && (!existing.player().isActive() || existing.backend() != actualBackend)) { remove(b.id()); existing = null; }
            var nameOwner = server.getPlayer(b.name()).orElse(null);
            var uuidOwner = server.getPlayer(b.id()).orElse(null);
            if (existing == null && (nameOwner != null || uuidOwner != null)) continue;
            wanted.add(b.id());
            if (existing == null) {
                MemoryConnection connection = new MemoryConnection(b, server);
                ConnectedPlayer player;
                try {
                    player = constructor.newInstance(server, new GameProfile(b.id(), b.name(), List.of()), connection, new InetSocketAddress("127.0.0.1", 25565), "coremaker", false, HandshakeIntent.LOGIN, null);
                    permissions.invoke(player, (PermissionFunction) permission -> botPermissions.contains(permission) ? Tristate.TRUE : Tristate.FALSE);
                    ping.setLong(player, b.ping()); connection.setAssociation(player);
                    player.setConnectedServer(new MemoryBackend(actualBackend, player, server, connection));
                    Object registration = register.invoke(registrationTarget, player);
                    if (registration instanceof CompletableFuture<?> future) {
                        try { registration = future.get(2, TimeUnit.SECONDS); }
                        catch (Exception stalled) {
                            ConnectedPlayer latePlayer = player;
                            future.whenComplete((ok, error) -> { if (Boolean.TRUE.equals(ok)) try { unregister.invoke(removalTarget, latePlayer); } catch (ReflectiveOperationException ignored) {} });
                            throw new IllegalStateException("Proxy registration did not finish in time", stalled);
                        }
                    }
                    if (!Boolean.TRUE.equals(registration)) { connection.close(); continue; }
                    actualBackend.addPlayer(player);
                    entries.put(b.id(), new Entry(player, actualBackend, connection));
                    if (finalizeLogin != null) finalizeLogin.invoke(removalTarget, player);
                } catch (ReflectiveOperationException | RuntimeException failure) { connection.close(); throw failure; }
            } else ping.setLong(existing.player(), b.ping());
        }
        for (UUID id : List.copyOf(entries.keySet())) if (!wanted.contains(id)) remove(id);
    }
    public synchronized void remove(UUID id) {
        Entry entry = entries.remove(id); if (entry == null) return;
        entry.backend().removePlayer(entry.player());
        try {
            if (server.getPlayer(id).orElse(null) == entry.player()) {
                Object result = unregister.invoke(removalTarget, entry.player());
                if (result instanceof CompletableFuture<?> future) try { future.get(2, TimeUnit.SECONDS); } catch (Exception e) { throw new IllegalStateException("Proxy removal is still pending", e); }
            }
        } catch (ReflectiveOperationException e) { throw new IllegalStateException("Could not unregister synthetic player", e); }
        finally { entry.player().setConnectedServer(null); if (finalizeLogin == null) entry.player().disconnected(); entry.connection().close(); }
    }
    @Override public synchronized void close() { for (UUID id : List.copyOf(entries.keySet())) remove(id); }
}
