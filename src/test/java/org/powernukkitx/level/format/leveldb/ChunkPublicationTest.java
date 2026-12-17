package org.powernukkitx.level.format.leveldb;

import org.junit.jupiter.api.Test;
import org.powernukkitx.ServerMockFixture;
import org.powernukkitx.level.Level;
import org.powernukkitx.level.format.ChunkState;
import org.powernukkitx.level.format.IChunk;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChunkPublicationTest {
    @Test
    void teleportAndPreloadShareOneStoredChunk() throws Exception {
        LevelDBProvider db = (LevelDBProvider) ServerMockFixture.level.getProvider();
        try (var pool = Executors.newFixedThreadPool(2)) {
            for (int x = -4100; x < -4080; x++) {
                int cx = x;
                int cz = -17;
                IChunk saved = db.getEmptyChunk(cx, cz);
                saved.setChunkState(ChunkState.FINISHED);
                db.getStorage().writeChunk(saved);
                CountDownLatch ready = new CountDownLatch(2);
                var preload = pool.submit(() -> {
                    ready.countDown();
                    assertTrue(ready.await(5, TimeUnit.SECONDS));
                    return db.getChunk(cx, cz, false);
                });
                var teleport = pool.submit(() -> {
                    ready.countDown();
                    assertTrue(ready.await(5, TimeUnit.SECONDS));
                    return db.getChunk(cx, cz, true);
                });
                IChunk first = preload.get(10, TimeUnit.SECONDS);
                assertSame(first, teleport.get(10, TimeUnit.SECONDS));
                assertSame(first, db.getLoadedChunks().get(Level.chunkHash(cx, cz)));
            }
        }
    }

    @Test
    void otherThreadsObserveReplacedAndUnloadedChunks() throws Exception {
        LevelDBProvider db = (LevelDBProvider) ServerMockFixture.level.getProvider();
        int cx = -4200;
        int cz = -17;
        long key = Level.chunkHash(cx, cz);
        IChunk first = db.getEmptyChunk(cx, cz);
        IChunk next = db.getEmptyChunk(cx, cz);
        db.putChunk(key, first);
        try (var reader = Executors.newSingleThreadExecutor()) {
            assertSame(first, reader.submit(() -> db.getLoadedChunk(key)).get());
            db.putChunk(key, next);
            assertSame(next, reader.submit(() -> db.getLoadedChunk(cx, cz)).get());
            assertTrue(db.unloadChunk(cx, cz, false));
            assertNull(reader.submit(() -> db.getLoadedChunk(key)).get());
        }
    }
}
