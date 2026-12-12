package org.powernukkitx;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.powernukkitx.scheduler.ServerScheduler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PlayerTransferCloseTest {
    private Player player;
    private Server server;
    private ServerScheduler scheduler;

    @BeforeEach
    void setUp() {
        player = mock(Player.class);
        server = mock(Server.class);
        scheduler = mock(ServerScheduler.class);
        player.spawned = true;
        player.loggedIn = true;
        when(player.getServer()).thenReturn(server);
        when(server.getScheduler()).thenReturn(scheduler);
        doCallRealMethod().when(player).requestClose(anyString());
        doCallRealMethod().when(player).requestProxyTransferClose();
    }

    @Test
    void sharedLoopClosesAfterDrainingQueuedPackets() {
        Runnable close = scheduleHandoff();
        verify(player, never()).close(anyString());

        close.run();
        close.run();

        var order = inOrder(player);
        order.verify(player).drainInboundPackets();
        order.verify(player).close("Server transfer");
        verify(player).drainInboundPackets();
        verify(player).close("Server transfer");
        assertNull(player.pendingClose);
    }

    @Test
    void packetThatDisconnectsPlayerDoesNotCloseItAgain() {
        doAnswer(call -> {
            player.loggedIn = false;
            return null;
        }).when(player).drainInboundPackets();

        scheduleHandoff().run();

        verify(player).drainInboundPackets();
        verify(player, never()).close(anyString());
    }

    @Test
    void playerWithDedicatedLevelThreadKeepsItsCloseRequest() {
        when(server.isLevelThreadMode()).thenReturn(true);

        player.requestProxyTransferClose();

        assertEquals("Server transfer", player.pendingClose);
        verifyNoInteractions(scheduler);
        verify(player, never()).close(anyString());
    }

    private Runnable scheduleHandoff() {
        player.requestProxyTransferClose();
        var task = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler).scheduleTask(task.capture());
        return task.getValue();
    }
}
