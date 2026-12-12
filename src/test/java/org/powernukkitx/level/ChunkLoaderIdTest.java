package org.powernukkitx.level;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;

class ChunkLoaderIdTest {
    @Test
    void simultaneousLoginsReceiveUniqueChunkLoaderIds() throws Exception {
        int workers = 4;
        int idsPerWorker = 4096;
        var ready = new CountDownLatch(workers);
        var start = new CountDownLatch(1);
        var results = new ArrayList<Future<int[]>>(workers);
        var ids = new HashSet<Integer>();
        try (var executor = Executors.newFixedThreadPool(workers)) {
            for (int worker = 0; worker < workers; worker++) {
                ChunkLoader loader = mock(ChunkLoader.class, withSettings().stubOnly());
                results.add(executor.submit(() -> {
                    int[] assigned = new int[idsPerWorker];
                    ready.countDown();
                    assertTrue(start.await(10, TimeUnit.SECONDS));
                    for (int i = 0; i < assigned.length; i++) {
                        assigned[i] = Level.generateChunkLoaderId(loader);
                    }
                    return assigned;
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            for (var result : results) {
                for (int id : result.get(10, TimeUnit.SECONDS)) {
                    assertTrue(ids.add(id), () -> "Duplicate chunk loader ID " + id);
                }
            }
        }
    }
}
