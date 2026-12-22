package org.powernukkitx;

import io.netty.channel.Channel;
import org.cloudburstmc.protocol.bedrock.BedrockServerSession;
import org.cloudburstmc.protocol.bedrock.packet.TransferPacket;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.powernukkitx.network.proxy.ProxyLink;

import java.net.InetAddress;
import java.net.InetSocketAddress;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PlayerTransferAddressTest {
    @Test
    void proxiedTransferKeepsTheNameUsedToSelectTheBackend() throws Exception {
        assertTransferHost(true, "play.linesia.test");
    }

    @Test
    void directTransferKeepsSendingTheResolvedIpAddress() throws Exception {
        assertTransferHost(false, "127.0.0.1");
    }

    private static void assertTransferHost(boolean proxied, String expectedHost) throws Exception {
        final var player = mock(Player.class);
        final var session = mock(BedrockServerSession.class, RETURNS_DEEP_STUBS);
        final Channel channel = session.getPeer().getChannel();
        when(player.getSession()).thenReturn(session);
        doCallRealMethod().when(player).transfer(any(InetSocketAddress.class));

        final var address = InetAddress.getByAddress("play.linesia.test", new byte[]{127, 0, 0, 1});
        try (var links = mockStatic(ProxyLink.class)) {
            final var link = proxied ? mock(ProxyLink.class) : null;
            links.when(() -> ProxyLink.get(channel)).thenReturn(link);
            player.transfer(new InetSocketAddress(address, 19132));
        }
        final var packet = ArgumentCaptor.forClass(TransferPacket.class);
        verify(player).sendPacket(packet.capture());
        assertEquals(expectedHost, packet.getValue().getServerAddress());
        assertEquals(19132, packet.getValue().getServerPort());
    }
}
