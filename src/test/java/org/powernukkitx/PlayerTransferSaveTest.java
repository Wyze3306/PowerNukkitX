package org.powernukkitx;

import org.cloudburstmc.protocol.bedrock.BedrockServerSession;
import org.junit.jupiter.api.Test;
import org.powernukkitx.network.proxy.ProxyLink;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PlayerTransferSaveTest {
    @Test
    void finalSaveWaitsForAnAutosaveAlreadyTakingItsSnapshot() throws Exception {
        TestPlayer player = playerWithoutPersistence();
        var snapshotStarted = new CountDownLatch(1);
        var resumeSnapshot = new CountDownLatch(1);
        var finalSaveCalled = new CountDownLatch(1);
        var finalSnapshotStarted = new CountDownLatch(1);
        doAnswer(call -> {
            if (snapshotStarted.getCount() != 0) {
                snapshotStarted.countDown();
                assertTrue(resumeSnapshot.await(5, TimeUnit.SECONDS));
            } else {
                finalSnapshotStarted.countDown();
            }
            return null;
        }).when(player).saveNBT();

        try (var executor = Executors.newFixedThreadPool(2)) {
            var autosave = executor.submit(() -> player.save(true));
            try {
                assertTrue(snapshotStarted.await(5, TimeUnit.SECONDS));
                var finalSave = executor.submit(() -> {
                    finalSaveCalled.countDown();
                    player.save();
                });
                assertTrue(finalSaveCalled.await(5, TimeUnit.SECONDS));
                assertFalse(finalSnapshotStarted.await(300, TimeUnit.MILLISECONDS));

                resumeSnapshot.countDown();
                autosave.get(5, TimeUnit.SECONDS);
                finalSave.get(5, TimeUnit.SECONDS);
                assertTrue(finalSnapshotStarted.await(5, TimeUnit.SECONDS));
            } finally {
                resumeSnapshot.countDown();
            }
        }
    }

    @Test
    void lateAutosaveDoesNotReadAnInventoryBeingReleased() {
        TestPlayer player = playerWithoutPersistence();
        doNothing().when(player).saveNBT();
        var peer = mock(BedrockServerSession.class, RETURNS_DEEP_STUBS).getPeer();
        when(player.getSession().getPeer()).thenReturn(peer);
        var proxy = mock(ProxyLink.class);
        when(proxy.isReleasing()).thenReturn(true);
        player.connected.set(false);

        try (var links = mockStatic(ProxyLink.class)) {
            var channel = peer.getChannel();
            links.when(() -> ProxyLink.get(channel)).thenReturn(proxy);
            player.save(true);
            verify(player, never()).saveNBT();

            player.save();
            verify(player).saveNBT();

            links.when(() -> ProxyLink.get(channel)).thenReturn(null);
            player.save(true);
            verify(player, times(2)).saveNBT();
        }
    }

    private static TestPlayer playerWithoutPersistence() {
        TestPlayer player = spy(PlayerFixture.newPlayer());
        player.setLevel(null);
        return player;
    }
}
