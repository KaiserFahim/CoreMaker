package dev.coremaker.paper;

import com.mojang.authlib.GameProfile;
import dev.coremaker.shared.BotIdentity;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.*;
import net.minecraft.network.protocol.*;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.server.network.*;
import org.bukkit.Location;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.entity.Player;
import java.net.InetSocketAddress;
import java.lang.reflect.Field;
import java.util.*;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;

/** Version-specific adapter: compiled and tested against Paper 26.2 build 134. */
public final class PaperBot {
    private PaperBot() {}
    public static final class Connection extends net.minecraft.network.Connection {
        private PacketListener listener;
        private boolean open = true;
        public Connection(BotIdentity b) {
            super(PacketFlow.SERVERBOUND);
            channel = new EmbeddedChannel(); address = new InetSocketAddress(b.ip(), b.port());
            virtualHost = new InetSocketAddress("127.0.0.1", 25565);
        }
        @Override public <T extends PacketListener> void setupInboundProtocol(ProtocolInfo<T> protocol, T listener) { this.listener = listener; }
        @Override public void setupOutboundProtocol(ProtocolInfo<?> protocol) {}
        @Override public PacketListener getPacketListener() { return listener; }
        @Override public void send(Packet<?> packet) {}
        @Override public void send(Packet<?> packet, ChannelFutureListener callback) { complete(callback); }
        @Override public void send(Packet<?> packet, ChannelFutureListener callback, boolean flush) { complete(callback); }
        private void complete(ChannelFutureListener callback) { if (callback != null) try { callback.operationComplete(channel.newSucceededFuture()); } catch (Exception ignored) {} }
        @Override public boolean isConnected() { return open; }
        @Override public boolean isMemoryConnection() { return true; }
        @Override public void tick() {}
        @Override public void disconnect(net.minecraft.network.chat.Component reason) { close(); }
        @Override public void disconnect(DisconnectionDetails reason) { close(); }
        public void close() { open = false; ((EmbeddedChannel) channel).finishAndReleaseAll(); }
    }
    public static final class Listener extends ServerGamePacketListenerImpl {
        private int ping;
        public Listener(MinecraftServer server, Connection connection, ServerPlayer player, CommonListenerCookie cookie, int ping) {
            super(server, connection, player, cookie); this.ping = ping;
            handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
        }
        @Override public int latency() { return ping; }
        public void ping(int value) { ping = value; }
        @Override protected void keepConnectionAlive() {}
        @Override public void tick() { if (player.isAlive()) player.doTick(); }
        @Override public void tickClientLoadTimeout() {}
    }
    @SuppressWarnings("unchecked") private static Map<String, ServerPlayer> names(CraftServer server) {
        try { Field field = net.minecraft.server.players.PlayerList.class.getDeclaredField("playersByName"); field.setAccessible(true); return (Map<String, ServerPlayer>) field.get(server.getHandle()); }
        catch (ReflectiveOperationException e) { throw new IllegalStateException("Unsupported Paper player registry", e); }
    }
    public record Handle(ServerPlayer entity, Connection connection, boolean listOnly) {
        public Player player() { return entity.getBukkitEntity(); }
        public void ping(int value) { ((Listener) entity.connection).ping(value); }
        public void tick() {
            if (listOnly) {
                Player p = player();
                if (!p.isDead()) p.incrementStatistic(org.bukkit.Statistic.PLAY_ONE_MINUTE);
            } else entity.connection.tick();
        }
        public void close(CraftServer server) {
            try {
                if (server.getHandle().getPlayer(entity.getUUID()) == entity) {
                    net.kyori.adventure.text.Component message;
                    if (listOnly) {
                        var event = new PlayerQuitEvent(player(), (net.kyori.adventure.text.Component) null);
                        org.bukkit.Bukkit.getPluginManager().callEvent(event); message = event.quitMessage();
                        server.getHandle().getPlayers().remove(entity);
                        server.getHandle().getPlayersByUUID().remove(entity.getUUID(), entity);
                        names(server).remove(entity.getPlainTextName().toLowerCase(Locale.ROOT), entity);
                        entity.level().players().remove(entity);
                        var packet = new ClientboundPlayerInfoRemovePacket(List.of(entity.getUUID()));
                        for (var viewer : server.getHandle().getPlayers()) viewer.connection.send(packet);
                        entity.valid = false;
                    } else message = server.getHandle().remove(entity);
                    if (message != null) server.getHandle().broadcastSystemMessage(io.papermc.paper.adventure.PaperAdventure.asVanilla(message), false);
                }
            } finally { connection.close(); }
        }
    }
    public static Handle spawn(CraftServer craft, BotIdentity identity, GameProfile profile, Location location, boolean listOnly) {
        var entity = new ServerPlayer(craft.getServer(), ((CraftWorld) location.getWorld()).getHandle(), profile, ClientInformation.createDefault());
        entity.snapTo(location.getX(), location.getY(), location.getZ(), location.getYaw(), location.getPitch());
        var connection = new Connection(identity);
        var cookie = CommonListenerCookie.createInitial(profile, false);
        try {
            if (listOnly) {
                entity.connection = new Listener(craft.getServer(), connection, entity, cookie, identity.ping());
                entity.loginTime = System.currentTimeMillis(); entity.joining = false; entity.isRealPlayer = false;
                craft.getHandle().getPlayers().add(entity);
                craft.getHandle().getPlayersByUUID().put(identity.id(), entity);
                names(craft).put(identity.name().toLowerCase(Locale.ROOT), entity);
                // Register player information without adding an entity to the world's entity manager.
                entity.level().players().add(entity);
                entity.valid = true;
                var event = new PlayerJoinEvent(entity.getBukkitEntity(), (net.kyori.adventure.text.Component) null);
                org.bukkit.Bukkit.getPluginManager().callEvent(event);
                if (event.joinMessage() != null) craft.getHandle().broadcastSystemMessage(io.papermc.paper.adventure.PaperAdventure.asVanilla(event.joinMessage()), false);
                var packet = ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(entity));
                for (var viewer : craft.getHandle().getPlayers()) if (viewer != entity) viewer.connection.send(packet);
                return new Handle(entity, connection, true);
            }
            craft.getHandle().placeNewPlayer(connection, entity, cookie);
            if (!entity.getBukkitEntity().isOnline()) throw new IllegalStateException("A plugin rejected the bot during join");
            entity.connection = new Listener(craft.getServer(), connection, entity, cookie, identity.ping());
            return new Handle(entity, connection, false);
        } catch (Throwable failure) {
            if (craft.getHandle().getPlayer(identity.id()) == entity) new Handle(entity, connection, listOnly).close(craft);
            connection.close(); throw failure;
        }
    }
}
