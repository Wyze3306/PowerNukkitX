package org.powernukkitx.network.process;

import org.cloudburstmc.protocol.bedrock.packet.LoginPacket;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.Map;
import java.lang.reflect.Field;
import io.netty.channel.embedded.EmbeddedChannel;
import org.cloudburstmc.math.vector.Vector3f;
import org.cloudburstmc.math.vector.Vector3i;
import org.cloudburstmc.protocol.bedrock.BedrockPeer;
import org.cloudburstmc.protocol.bedrock.BedrockServerSession;
import org.cloudburstmc.protocol.bedrock.data.DisconnectFailReason;
import org.cloudburstmc.protocol.bedrock.data.SoundEvent;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.CommandRequestPacket;
import org.cloudburstmc.protocol.bedrock.packet.DisconnectPacket;
import org.cloudburstmc.protocol.bedrock.packet.LecternUpdatePacket;
import org.cloudburstmc.protocol.bedrock.packet.LevelSoundEventPacket;
import org.cloudburstmc.protocol.bedrock.packet.SettingsCommandPacket;
import org.cloudburstmc.protocol.bedrock.packet.TickSyncPacket;
import org.cloudburstmc.protocol.common.PacketSignal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.powernukkitx.PlayerFixture;
import org.powernukkitx.PlayerHandle;
import org.powernukkitx.ServerMockFixture;
import org.powernukkitx.TestPlayer;
import org.powernukkitx.event.player.PlayerCommandPreprocessEvent;
import org.powernukkitx.level.Level;
import org.powernukkitx.math.BlockFace;
import org.powernukkitx.math.Vector3;
import org.powernukkitx.plugin.PluginManager;

import java.net.InetSocketAddress;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * What a modified client may send: gameplay packets before its login, positions out of its reach,
 * packets whose every field is copied to the other players.
 */
class InboundPacketGuardTest {
    private TestPlayer player;
    private Level level;
    private PlayerSessionHolder holder;

    @BeforeEach
    void setUp() {
        this.player = spy(PlayerFixture.newPlayer());
        this.player.spawned = true;
        this.player.setHealthCurrent(20);
        this.level = spy(ServerMockFixture.level);
        this.player.level = this.level;
        this.player.x = 0.5;
        this.player.y = 64;
        this.player.z = 0.5;
        final PlayerHandle handle = new PlayerHandle(this.player);
        this.player.setPlayerHandle(handle);
        this.holder = mock(PlayerSessionHolder.class);
        doReturn(this.player).when(this.holder).getPlayer();
        doReturn(handle).when(this.holder).getPlayerHandle();
    }

    @Test
    void gameplayPacketsAreDroppedUntilThePlayerExists() {
        final BedrockServerSession session = mock(BedrockServerSession.class);
        doReturn(new InetSocketAddress("127.0.0.1", 19132)).when(session).getSocketAddress();
        final PlayerSessionHolder unborn = new PlayerSessionHolder(session, ServerMockFixture.server.getSettings().networkSettings().rateLimitSettings());
        final NetworkPacketHandler handler = new NetworkPacketHandler(ServerMockFixture.server, unborn);

        for (BedrockPacket packet : new BedrockPacket[]{new TickSyncPacket(), new CommandRequestPacket(), new LevelSoundEventPacket()}) {
            assertEquals(PacketSignal.HANDLED, handler.handlePacket(packet));
        }
        verify(session, never()).sendPacketImmediately(any());
    }

    /** Plugins wrap the login handlers through the registry; theirs know nothing of the rule above. */
    @Test
    void theLoginStillReachesAHandlerReplacedByAPlugin() throws Exception {
        final Map<Class<?>, PacketHandler<?>> handlers = registry();
        final PacketHandler<?> original = handlers.get(LoginPacket.class);
        final AtomicInteger calls = new AtomicInteger();
        handlers.put(LoginPacket.class, (PacketHandler<LoginPacket>) (packet, holder, server) -> calls.incrementAndGet());
        try {
            final BedrockServerSession session = mock(BedrockServerSession.class);
            doReturn(new InetSocketAddress("127.0.0.1", 19132)).when(session).getSocketAddress();
            final PlayerSessionHolder unborn = new PlayerSessionHolder(session, ServerMockFixture.server.getSettings().networkSettings().rateLimitSettings());
            new NetworkPacketHandler(ServerMockFixture.server, unborn).handlePacket(new LoginPacket());
        } finally {
            handlers.put(LoginPacket.class, original);
        }
        assertEquals(1, calls.get());
    }

    @SuppressWarnings("unchecked")
    private static Map<Class<?>, PacketHandler<?>> registry() throws ReflectiveOperationException {
        final Field map = PacketHandlerRegistry.class.getDeclaredField("MAP");
        map.setAccessible(true);
        return (Map<Class<?>, PacketHandler<?>>) map.get(null);
    }

    @Test
    void aSessionToldToLeaveIsClosedAndIgnored() {
        final EmbeddedChannel channel = new EmbeddedChannel();
        final BedrockPeer peer = mock(BedrockPeer.class);
        doReturn(channel).when(peer).getChannel();
        final BedrockServerSession session = mock(BedrockServerSession.class);
        doReturn(new InetSocketAddress("127.0.0.1", 19132)).when(session).getSocketAddress();
        doReturn(peer).when(session).getPeer();
        doReturn(true).when(session).isConnected();
        final PlayerSessionHolder leaving = new PlayerSessionHolder(session, ServerMockFixture.server.getSettings().networkSettings().rateLimitSettings());

        leaving.disconnect(DisconnectFailReason.UNKNOWN, "bye");
        leaving.disconnect(DisconnectFailReason.UNKNOWN, "bye again");
        verify(session, times(1)).sendPacketImmediately(isA(DisconnectPacket.class));
        assertTrue(leaving.isDisconnected());

        channel.advanceTimeBy(9, TimeUnit.SECONDS);
        channel.runScheduledPendingTasks();
        verify(session, never()).close(anyString());
        channel.advanceTimeBy(2, TimeUnit.SECONDS);
        channel.runScheduledPendingTasks();
        verify(session).close("bye");
        channel.finishAndReleaseAll();
    }

    @Test
    void aSoundIsRebuiltByTheServer() {
        final LevelSoundEventPacket packet = new LevelSoundEventPacket();
        packet.setSoundEvent(SoundEvent.ATTACK_NO_DAMAGE);
        packet.setPosition(Vector3f.from(10_000, 64, 10_000));
        packet.setActorIdentifier("minecraft:player");
        packet.setGlobal(true);
        packet.setActorUniqueId(987_654L);
        handle(packet);

        final ArgumentCaptor<LevelSoundEventPacket> sent = ArgumentCaptor.forClass(LevelSoundEventPacket.class);
        verify(this.level).addChunkPacket(anyInt(), anyInt(), sent.capture());
        assertFalse(sent.getValue().isGlobal());
        assertEquals(this.player.getId(), sent.getValue().getActorUniqueId());
        assertEquals(Vector3f.from(0.5, 64, 0.5), sent.getValue().getPosition());

        packet.setActorIdentifier("x".repeat(65));
        handle(packet);
        packet.setActorIdentifier("");
        packet.setSoundEvent(null);
        handle(packet);
        verify(this.level, times(1)).addChunkPacket(anyInt(), anyInt(), any());
    }

    @Test
    void aLecternOutOfReachIsNotLookedUp() {
        final LecternUpdatePacket packet = new LecternUpdatePacket();
        packet.setPositionOfLecternToUpdate(Vector3i.from(40, 64, 0));
        handle(packet);
        verify(this.level, never()).getBlockEntity(any(Vector3.class));

        packet.setPositionOfLecternToUpdate(Vector3i.from(2, 64, 0));
        handle(packet);
        verify(this.level).getBlockEntity(any(Vector3.class));
    }

    @Test
    void aBlockOutOfReachIsNotMined() {
        this.player.onBlockBreakStart(new Vector3(5_000, 64, 5_000), BlockFace.UP);
        verify(this.level, never()).getBlock(any(Vector3.class));
        verify(this.level, never()).getBlock(any(Vector3.class), anyBoolean());
        assertFalse(this.player.isBreakingBlock());
    }

    @Test
    void aSettingsCommandGoesThroughThePlugins() {
        final PluginManager plugins = ServerMockFixture.server.getPluginManager();
        final PluginManager watched = spy(plugins);
        final String[] seen = new String[1];
        doAnswer(call -> {
            if (call.getArgument(0) instanceof PlayerCommandPreprocessEvent event) {
                seen[0] = event.getMessage();
                event.setCancelled();
            }
            return null;
        }).when(watched).callEvent(any());

        final SettingsCommandPacket packet = new SettingsCommandPacket();
        packet.setCommand("gamerule doDaylightCycle false");
        doReturn(watched).when(ServerMockFixture.server).getPluginManager();
        try {
            handle(packet);
        } finally {
            doReturn(plugins).when(ServerMockFixture.server).getPluginManager();
        }
        assertEquals("/gamerule doDaylightCycle false", seen[0]);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void handle(BedrockPacket packet) {
        ((PacketHandler) PacketHandlerRegistry.getPacketHandler(packet.getClass())).handle(packet, this.holder, ServerMockFixture.server);
    }
}
