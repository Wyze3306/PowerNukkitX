package org.powernukkitx;

import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerDataWritesTest {
    @Test
    void delayedAutosaveCannotOverwriteATransfer() {
        PlayerDataWrites writes = new PlayerDataWrites();
        UUID player = UUID.randomUUID();
        AtomicInteger diamonds = new AtomicInteger(1);

        Runnable autosave = writes.submit(player, () -> () -> diamonds.set(1));
        writes.commit(player, () -> diamonds.set(3));
        autosave.run();
        autosave.run(); // Shutdown can cancel a task that has already run.
        assertEquals(3, diamonds.get());

        writes.submit(player, () -> () -> diamonds.set(4)).run();
        assertEquals(4, diamonds.get());
    }

    @Test
    void snapshotPausedDuringTransferCannotOverwriteIt() throws Exception {
        PlayerDataWrites writes = new PlayerDataWrites();
        UUID player = UUID.randomUUID();
        AtomicInteger diamonds = new AtomicInteger(1);
        CountDownLatch captured = new CountDownLatch(1);
        CountDownLatch continueSnapshot = new CountDownLatch(1);

        try (var executor = Executors.newSingleThreadExecutor()) {
            var autosave = executor.submit(() -> writes.submit(player, () -> {
                int snapshot = diamonds.get();
                captured.countDown();
                try {
                    assertTrue(continueSnapshot.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(error);
                }
                return () -> diamonds.set(snapshot);
            }));

            try {
                assertTrue(captured.await(5, TimeUnit.SECONDS));
                writes.commit(player, () -> diamonds.set(3));
            } finally {
                continueSnapshot.countDown();
            }
            autosave.get(5, TimeUnit.SECONDS).run();
        }
        assertEquals(3, diamonds.get());
    }

    @Test
    void failedTransferDoesNotDiscardTheLastScheduledSave() {
        PlayerDataWrites writes = new PlayerDataWrites();
        UUID player = UUID.randomUUID();
        AtomicInteger diamonds = new AtomicInteger();

        Runnable autosave = writes.submit(player, () -> () -> diamonds.set(3));
        assertThrows(IllegalStateException.class, () -> writes.commit(player, () -> {
            throw new IllegalStateException("write failed");
        }));
        autosave.run();
        assertEquals(3, diamonds.get());
    }
}
