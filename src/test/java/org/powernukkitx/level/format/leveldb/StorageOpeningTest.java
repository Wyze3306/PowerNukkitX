package org.powernukkitx.level.format.leveldb;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.powernukkitx.ServerMockFixture;

import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A world's database opened ahead off the main thread is the one its provider uses, is never opened twice, and is
 * closed if no provider takes it.
 */
class StorageOpeningTest {

    @Test
    void providerTakesTheDatabaseOpenedAhead(@TempDir Path dir) throws Exception {
        ServerMockFixture.boot();
        String path = dir.resolve("world").toString();
        LevelDBProvider.openStorageAsync(path, Runnable::run).get(10, TimeUnit.SECONDS);
        LevelDBStorage opened = LevelDBProvider.CACHE.get(path);
        assertNotNull(opened);

        LevelDBProvider provider = new LevelDBProvider(ServerMockFixture.level, path);
        assertSame(opened, provider.getStorage());
        LevelDBProvider.releaseStorageIfUnused(path);
        assertSame(opened, LevelDBProvider.CACHE.get(path), "a database in use is never released");
        provider.close();
        assertFalse(LevelDBProvider.CACHE.containsKey(path));
    }

    @Test
    void providerBuiltDuringTheOpeningWaitsForIt(@TempDir Path dir) throws Exception {
        ServerMockFixture.boot();
        String path = dir.resolve("world").toString();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Executor slow = task -> pool.execute(() -> {
                started.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                task.run();
            });
            var opening = LevelDBProvider.openStorageAsync(path, slow);
            assertSame(opening, LevelDBProvider.openStorageAsync(path, slow), "a second request joins the first");
            assertTrue(started.await(10, TimeUnit.SECONDS));
            var built = pool.submit(() -> new LevelDBProvider(ServerMockFixture.level, path));
            Thread.sleep(200);
            assertFalse(built.isDone(), "the provider waits for the opening instead of opening the folder again");
            release.countDown();
            LevelDBProvider provider = built.get(10, TimeUnit.SECONDS);
            assertTrue(opening.isDone());
            assertSame(LevelDBProvider.CACHE.get(path), provider.getStorage());
            provider.close();
        }
        assertFalse(LevelDBProvider.CACHE.containsKey(path));
    }

    @Test
    void databaseNobodyTookIsClosed(@TempDir Path dir) throws Exception {
        ServerMockFixture.boot();
        String path = dir.resolve("world").toString();
        LevelDBProvider.openStorageAsync(path, Runnable::run).get(10, TimeUnit.SECONDS);
        assertTrue(LevelDBProvider.CACHE.containsKey(path));
        LevelDBProvider.releaseStorageIfUnused(path);
        assertFalse(LevelDBProvider.CACHE.containsKey(path));
        // Closed for real: it opens again.
        LevelDBProvider.openStorageAsync(path, Runnable::run).get(10, TimeUnit.SECONDS);
        LevelDBProvider.releaseStorageIfUnused(path);
        assertFalse(LevelDBProvider.CACHE.containsKey(path));
    }
}
