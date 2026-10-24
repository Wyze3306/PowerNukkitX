package org.powernukkitx;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.powernukkitx.level.Level;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Four /ap typed in a row from the hub: the first moves the player to the warzone, the others must
 * be handled by the warzone's thread only, once the first is done (prod, 2026-10-24: they ran on
 * the hub's and the warzone's threads at once and the player turned invisible).
 */
class PlayerInboundDrainTest {

    @Test
    void levelChangeHandsTheRestToTheNewLevel() {
        Level hub = Mockito.mock(Level.class);
        Level warzone = Mockito.mock(Level.class);
        AtomicReference<Level> level = new AtomicReference<>(hub);
        Queue<String> queue = new ConcurrentLinkedQueue<>(List.of("ap1", "ap2", "ap3", "ap4"));
        AtomicBoolean busy = new AtomicBoolean();
        List<String> handled = new ArrayList<>();

        Player.drainQueue(queue, p -> {
            handled.add(p);
            if (p.equals("ap1")) level.set(warzone);
        }, busy, level::get, (p, e) -> Assertions.fail(e));

        Assertions.assertEquals(List.of("ap1"), handled);
        Assertions.assertEquals(3, queue.size());

        Player.drainQueue(queue, handled::add, busy, level::get, (p, e) -> Assertions.fail(e));
        Assertions.assertEquals(List.of("ap1", "ap2", "ap3", "ap4"), handled);
        Assertions.assertFalse(busy.get());
    }

    @Test
    void secondThreadWaitsWhileTheFirstStillHandlesThePacket() throws Exception {
        Level hub = Mockito.mock(Level.class);
        Level warzone = Mockito.mock(Level.class);
        AtomicReference<Level> level = new AtomicReference<>(hub);
        Queue<String> queue = new ConcurrentLinkedQueue<>(List.of("ap1", "ap2"));
        AtomicBoolean busy = new AtomicBoolean();
        List<String> handledBy = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch switched = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);

        Thread hubThread = new Thread(() -> Player.drainQueue(queue, p -> {
            handledBy.add("hub:" + p);
            level.set(warzone);
            switched.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
        }, busy, level::get, (p, e) -> Assertions.fail(e)));
        hubThread.start();
        Assertions.assertTrue(switched.await(5, TimeUnit.SECONDS));

        Player.drainQueue(queue, p -> handledBy.add("warzone:" + p), busy, level::get, (p, e) -> Assertions.fail(e));
        Assertions.assertEquals(List.of("hub:ap1"), handledBy);

        release.countDown();
        hubThread.join(5000);
        Player.drainQueue(queue, p -> handledBy.add("warzone:" + p), busy, level::get, (p, e) -> Assertions.fail(e));
        Assertions.assertEquals(List.of("hub:ap1", "warzone:ap2"), handledBy);
    }

    @Test
    void aFailingPacketDoesNotStopTheDrainNorKeepTheFlag() {
        Level hub = Mockito.mock(Level.class);
        Queue<String> queue = new ConcurrentLinkedQueue<>(List.of("bad", "good"));
        AtomicBoolean busy = new AtomicBoolean();
        List<String> handled = new ArrayList<>();
        List<String> errors = new ArrayList<>();

        Player.drainQueue(queue, p -> {
            if (p.equals("bad")) throw new IllegalStateException("boom");
            handled.add(p);
        }, busy, () -> hub, (p, e) -> errors.add(p));

        Assertions.assertEquals(List.of("good"), handled);
        Assertions.assertEquals(List.of("bad"), errors);
        Assertions.assertFalse(busy.get());
    }
}
