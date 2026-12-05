/*
 * Decompiled with CFR 0.152.
 */
package dev.coremaker.paper;

import com.mojang.authlib.GameProfile;
import dev.coremaker.shared.BotIdentity;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.concurrent.Future;
import io.papermc.paper.adventure.PaperAdventure;
import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.PacketListener;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Statistic;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

public final class PaperBot {
    private PaperBot() {
    }

    private static Map<String, ServerPlayer> names(CraftServer craftServer) {
        try {
            Field field = PlayerList.class.getDeclaredField("playersByName");
            field.setAccessible(true);
            return (Map)field.get(craftServer.getHandle());
        }
        catch (ReflectiveOperationException reflectiveOperationException) {
            throw new IllegalStateException("Unsupported Paper player registry", reflectiveOperationException);
        }
    }

    public static Handle spawn(CraftServer craftServer, BotIdentity botIdentity, GameProfile gameProfile, Location location, boolean bl) {
        ServerPlayer serverPlayer = new ServerPlayer((MinecraftServer)craftServer.getServer(), ((CraftWorld)location.getWorld()).getHandle(), gameProfile, ClientInformation.createDefault());
        serverPlayer.snapTo(location.getX(), location.getY(), location.getZ(), location.getYaw(), location.getPitch());
        Connection connection = new Connection(botIdentity);
        CommonListenerCookie commonListenerCookie = CommonListenerCookie.createInitial((GameProfile)gameProfile, (boolean)false);
        try {
            if (bl) {
                serverPlayer.connection = new Listener((MinecraftServer)craftServer.getServer(), connection, serverPlayer, commonListenerCookie, botIdentity.ping());
                serverPlayer.loginTime = System.currentTimeMillis();
                serverPlayer.joining = false;
                serverPlayer.isRealPlayer = false;
                craftServer.getHandle().getPlayers().add(serverPlayer);
                craftServer.getHandle().getPlayersByUUID().put(botIdentity.id(), serverPlayer);
                PaperBot.names(craftServer).put(botIdentity.name().toLowerCase(Locale.ROOT), serverPlayer);
                serverPlayer.level().players().add(serverPlayer);
                serverPlayer.valid = true;
                PlayerJoinEvent playerJoinEvent = new PlayerJoinEvent((Player)serverPlayer.getBukkitEntity(), (net.kyori.adventure.text.Component)null);
                Bukkit.getPluginManager().callEvent((Event)playerJoinEvent);
                if (playerJoinEvent.joinMessage() != null) {
                    craftServer.getHandle().broadcastSystemMessage(PaperAdventure.asVanilla((net.kyori.adventure.text.Component)playerJoinEvent.joinMessage()), false);
                }
                ClientboundPlayerInfoUpdatePacket clientboundPlayerInfoUpdatePacket = ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(serverPlayer));
                for (ServerPlayer serverPlayer2 : craftServer.getHandle().getPlayers()) {
                    if (serverPlayer2 == serverPlayer) continue;
                    serverPlayer2.connection.send((Packet)clientboundPlayerInfoUpdatePacket);
                }
                return new Handle(serverPlayer, connection, true);
            }
            craftServer.getHandle().placeNewPlayer((net.minecraft.network.Connection)connection, serverPlayer, commonListenerCookie);
            if (!serverPlayer.getBukkitEntity().isOnline()) {
                throw new IllegalStateException("A plugin rejected the bot during join");
            }
            serverPlayer.connection = new Listener((MinecraftServer)craftServer.getServer(), connection, serverPlayer, commonListenerCookie, botIdentity.ping());
            return new Handle(serverPlayer, connection, false);
        }
        catch (Throwable throwable) {
            if (craftServer.getHandle().getPlayer(botIdentity.id()) == serverPlayer) {
                new Handle(serverPlayer, connection, bl).close(craftServer);
            }
            connection.close();
            throw throwable;
        }
    }

    public static final class Connection
    extends net.minecraft.network.Connection {
        private PacketListener listener;
        private boolean open = true;

        public Connection(BotIdentity botIdentity) {
            super(PacketFlow.SERVERBOUND);
            this.channel = new EmbeddedChannel();
            this.address = new InetSocketAddress(botIdentity.ip(), botIdentity.port());
            this.virtualHost = new InetSocketAddress("127.0.0.1", 25565);
        }

        public <T extends PacketListener> void setupInboundProtocol(ProtocolInfo<T> protocolInfo, T t) {
            this.listener = t;
        }

        public void setupOutboundProtocol(ProtocolInfo<?> protocolInfo) {
        }

        public PacketListener getPacketListener() {
            return this.listener;
        }

        public void send(Packet<?> packet) {
        }

        public void send(Packet<?> packet, ChannelFutureListener channelFutureListener) {
            this.complete(channelFutureListener);
        }

        public void send(Packet<?> packet, ChannelFutureListener channelFutureListener, boolean bl) {
            this.complete(channelFutureListener);
        }

        private void complete(ChannelFutureListener channelFutureListener) {
            if (channelFutureListener != null) {
                try {
                    channelFutureListener.operationComplete((Future)this.channel.newSucceededFuture());
                }
                catch (Exception exception) {
                    // empty catch block
                }
            }
        }

        public boolean isConnected() {
            return this.open;
        }

        public boolean isMemoryConnection() {
            return true;
        }

        public void tick() {
        }

        public void disconnect(Component component) {
            this.close();
        }

        public void disconnect(DisconnectionDetails disconnectionDetails) {
            this.close();
        }

        public void close() {
            this.open = false;
            ((EmbeddedChannel)this.channel).finishAndReleaseAll();
        }
    }

    public static final class Listener
    extends ServerGamePacketListenerImpl {
        private int ping;

        public Listener(MinecraftServer minecraftServer, Connection connection, ServerPlayer serverPlayer, CommonListenerCookie commonListenerCookie, int n) {
            super(minecraftServer, (net.minecraft.network.Connection)connection, serverPlayer, commonListenerCookie);
            this.ping = n;
            this.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
        }

        public int latency() {
            return this.ping;
        }

        public void ping(int n) {
            this.ping = n;
        }

        protected void keepConnectionAlive() {
        }

        public void tick() {
            if (this.player.isAlive()) {
                this.player.doTick();
            }
        }

        public void tickClientLoadTimeout() {
        }
    }

    public record Handle(ServerPlayer entity, Connection connection, boolean listOnly) {
        public Player player() {
            return this.entity.getBukkitEntity();
        }

        public void ping(int n) {
            ((Listener)this.entity.connection).ping(n);
        }

        public void tick() {
            if (this.listOnly) {
                Player player = this.player();
                if (!player.isDead()) {
                    player.incrementStatistic(Statistic.PLAY_ONE_MINUTE);
                }
            } else {
                this.entity.connection.tick();
            }
        }

        /*
         * WARNING - Removed try catching itself - possible behaviour change.
         */
        public void close(CraftServer craftServer) {
            try {
                if (craftServer.getHandle().getPlayer(this.entity.getUUID()) == this.entity) {
                    net.kyori.adventure.text.Component component;
                    if (this.listOnly) {
                        PlayerQuitEvent playerQuitEvent = new PlayerQuitEvent(this.player(), (net.kyori.adventure.text.Component)null);
                        Bukkit.getPluginManager().callEvent((Event)playerQuitEvent);
                        component = playerQuitEvent.quitMessage();
                        craftServer.getHandle().getPlayers().remove(this.entity);
                        craftServer.getHandle().getPlayersByUUID().remove(this.entity.getUUID(), this.entity);
                        PaperBot.names(craftServer).remove(this.entity.getPlainTextName().toLowerCase(Locale.ROOT), this.entity);
                        this.entity.level().players().remove(this.entity);
                        ClientboundPlayerInfoRemovePacket clientboundPlayerInfoRemovePacket = new ClientboundPlayerInfoRemovePacket(List.of(this.entity.getUUID()));
                        for (ServerPlayer serverPlayer : craftServer.getHandle().getPlayers()) {
                            serverPlayer.connection.send((Packet)clientboundPlayerInfoRemovePacket);
                        }
                        this.entity.valid = false;
                    } else {
                        component = craftServer.getHandle().remove(this.entity);
                    }
                    if (component != null) {
                        craftServer.getHandle().broadcastSystemMessage(PaperAdventure.asVanilla((net.kyori.adventure.text.Component)component), false);
                    }
                }
            }
            finally {
                this.connection.close();
            }
        }
    }
}

