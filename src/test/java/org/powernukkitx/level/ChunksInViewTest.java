package org.powernukkitx.level;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ChunksInViewTest {

    /** The spawn threshold is capped with it: 56 by default, more than a view distance of 4 ever sends. */
    @Test
    void countsTheChunksOfTheViewCircle() {
        assertEquals(1, PlayerChunkManager.chunksInView(0));
        assertEquals(49, PlayerChunkManager.chunksInView(4));
        assertEquals(197, PlayerChunkManager.chunksInView(8));
    }
}
