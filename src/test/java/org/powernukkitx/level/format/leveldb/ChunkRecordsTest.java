package org.powernukkitx.level.format.leveldb;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.powernukkitx.ServerMockFixture;
import org.powernukkitx.block.BlockDiamondBlock;
import org.powernukkitx.block.BlockGlass;
import org.powernukkitx.block.BlockStone;
import org.powernukkitx.level.DimensionData;
import org.powernukkitx.level.format.ChunkSection;
import org.powernukkitx.level.format.ChunkState;
import org.powernukkitx.level.format.IChunk;
import org.powernukkitx.level.format.IChunkBuilder;
import org.powernukkitx.level.format.LevelProvider;
import org.powernukkitx.level.format.palette.UpgradedPaletteEntries;
import org.powernukkitx.level.util.LevelDBKeyUtil;
import org.powernukkitx.nbt.tag.CompoundTag;
import org.iq80.leveldb.DB;
import org.iq80.leveldb.DBIterator;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A chunk read in one pass over its key range must be the very chunk the record-by-record reading gives.
 */
class ChunkRecordsTest {
    private static final LevelDBChunkSerializer SERIALIZER = LevelDBChunkSerializer.INSTANCE;

    @Test
    void oneSeekReadsTheSameChunkAsOneLookupPerRecord() throws Exception {
        LevelDBProvider provider = (LevelDBProvider) ServerMockFixture.level.getProvider();
        DB db = provider.getStorage().getDb();
        // Neighbours whose keys share bytes with the chunk read, below and above it in key order.
        int[][] coords = {{-3000, 41}, {-3000, 42}, {-3000, 40}, {-2999, 41}, {-3001, 41}, {-3000, 41 + 256}, {-3000 + 256, 41}, {7, -1}};
        for (int i = 0; i < coords.length; i++) {
            IChunk chunk = provider.getEmptyChunk(coords[i][0], coords[i][1]);
            chunk.setChunkState(ChunkState.FINISHED);
            chunk.setBlockState(1, -60 + i, 2, BlockStone.PROPERTIES.getDefaultState());
            chunk.setBlockState(3, 70, 4 + i, BlockDiamondBlock.PROPERTIES.getDefaultState());
            chunk.setBlockState(5, 200, 6, BlockGlass.PROPERTIES.getDefaultState(), 1);
            chunk.setBlockSkyLight(1, 100, 1, i + 1);
            chunk.setBlockLight(2, 70, 2, 15 - i);
            chunk.setBiomeId(0, 0, 0, i + 1);
            provider.getStorage().writeChunk(chunk);
        }
        // Another dimension's records at the same coordinates sit inside the overworld chunk's key range.
        byte[] netherVersion = LevelDBKeyUtil.VERSION.getKey(-3000, 41, org.powernukkitx.level.DimensionEnum.NETHER.getDimensionData());
        db.put(netherVersion, new byte[]{IChunk.VERSION});

        for (int i = 0; i < coords.length; i++) {
            Recorded byLookups = new Recorded(provider, coords[i][0], coords[i][1]);
            Recorded bySeek = new Recorded(provider, coords[i][0], coords[i][1]);
            assertTrue(SERIALIZER.deserializeByLookups(db, byLookups));
            assertTrue(SERIALIZER.deserialize(db, bySeek));
            assertSameChunk(byLookups, bySeek);

            ChunkSection low = bySeek.sections[(-60 + i >> 4) - provider.getDimensionData().getMinSectionY()];
            assertEquals(BlockStone.PROPERTIES.getDefaultState(), low.getBlockState(1, (-60 + i) & 15, 2));
            ChunkSection top = bySeek.sections[(200 >> 4) - provider.getDimensionData().getMinSectionY()];
            assertEquals(BlockGlass.PROPERTIES.getDefaultState(), top.getBlockState(5, 200 & 15, 6, 1));
            ChunkSection sky = bySeek.sections[(100 >> 4) - provider.getDimensionData().getMinSectionY()];
            assertEquals(i + 1, sky.getBlockSkyLight(1, 100 & 15, 1));
        }

        assertFalse(SERIALIZER.deserialize(db, new Recorded(provider, -5000, 7)));
        assertFalse(SERIALIZER.deserializeByLookups(db, new Recorded(provider, -5000, 7)));
    }

    /**
     * Reads every chunk of real worlds both ways, checks they match and prints how long each way takes. Run with
     * {@code PNX_BENCH_WORLDS=<folder holding world folders>}.
     */
    @Test
    @EnabledIfEnvironmentVariable(named = "PNX_BENCH_WORLDS", matches = ".+")
    void realWorlds() throws Exception {
        LevelProvider provider = ServerMockFixture.level.getProvider();
        File[] worlds = new File(System.getenv("PNX_BENCH_WORLDS")).listFiles(f -> new File(f, "db").isDirectory());
        assertNotNull(worlds);
        Arrays.sort(worlds);
        StringBuilder report = new StringBuilder("\n");
        for (File world : worlds) {
            LevelDBStorage storage = new LevelDBStorage(1, world.getPath());
            try {
                DB db = storage.getDb();
                List<int[]> chunks = new ArrayList<>();
                try (DBIterator it = db.iterator()) {
                    it.seekToFirst();
                    while (it.hasNext()) {
                        byte[] key = it.next().getKey();
                        if (key.length == 9 && key[8] == ',') {
                            chunks.add(new int[]{readIntLE(key, 0), readIntLE(key, 4)});
                        }
                    }
                }
                if (chunks.size() > 1500) {
                    List<int[]> sample = new ArrayList<>();
                    for (int i = 0; i < 1500; i++) sample.add(chunks.get((int) ((long) i * chunks.size() / 1500)));
                    chunks = sample;
                }
                // Each chunk read the former way with nothing remembered, then the new way: same chunk.
                for (int[] c : chunks) {
                    Recorded a = new Recorded(provider, c[0], c[1]);
                    Recorded b = new Recorded(provider, c[0], c[1]);
                    UpgradedPaletteEntries.clear();
                    assertTrue(SERIALIZER.deserializeByLookups(db, a));
                    assertTrue(SERIALIZER.deserialize(db, b));
                    assertSameChunk(a, b);
                }
                // Before: one lookup per record, every outdated block upgraded on each read.
                // After: one pass, upgrades remembered.
                long[] before = new long[chunks.size()];
                long[] after = new long[chunks.size()];
                for (int round = 0; round < 4; round++) {
                    for (int i = 0; i < chunks.size(); i++) {
                        int[] c = chunks.get(i);
                        Recorded r1 = new Recorded(provider, c[0], c[1]);
                        UpgradedPaletteEntries.clear();
                        long t = System.nanoTime();
                        SERIALIZER.deserializeByLookups(db, r1);
                        long d1 = System.nanoTime() - t;
                        Recorded r2 = new Recorded(provider, c[0], c[1]);
                        t = System.nanoTime();
                        SERIALIZER.deserialize(db, r2);
                        long d2 = System.nanoTime() - t;
                        if (round >= 2) {
                            before[i] += d1;
                            after[i] += d2;
                        }
                    }
                }
                report.append(String.format("%-14s %5d chunks | avant : %7.1f µs/chunk (pire %6.2f ms) | après : %7.1f µs/chunk (pire %6.2f ms)%n",
                        world.getName(), chunks.size(), mean(before) / 2_000.0, max(before) / 2_000_000.0, mean(after) / 2_000.0, max(after) / 2_000_000.0));
            } finally {
                storage.close();
            }
        }
        System.out.println(report);
    }

    private static double mean(long[] values) {
        return values.length == 0 ? 0 : Arrays.stream(values).average().orElse(0);
    }

    private static long max(long[] values) {
        return Arrays.stream(values).max().orElse(0);
    }

    private static int readIntLE(byte[] b, int off) {
        return (b[off] & 0xff) | (b[off + 1] & 0xff) << 8 | (b[off + 2] & 0xff) << 16 | (b[off + 3] & 0xff) << 24;
    }

    private static void assertSameChunk(Recorded expected, Recorded actual) {
        assertEquals(expected.state, actual.state);
        assertEquals(expected.extraData, actual.extraData);
        assertArrayEquals(expected.heightMap, actual.heightMap);
        assertEquals(expected.entities, actual.entities);
        assertEquals(expected.blockEntities, actual.blockEntities);
        assertEquals(expected.sections == null, actual.sections == null);
        if (expected.sections == null) return;
        assertEquals(expected.sections.length, actual.sections.length);
        for (int s = 0; s < expected.sections.length; s++) {
            ChunkSection e = expected.sections[s];
            ChunkSection a = actual.sections[s];
            if (e == null || a == null) {
                assertNull(e);
                assertNull(a);
                continue;
            }
            assertEquals(e.y(), a.y());
            assertEquals(e.blockLayer().length, a.blockLayer().length);
            for (int i = 0; i < ChunkSection.SIZE; i++) {
                for (int l = 0; l < e.blockLayer().length; l++) {
                    assertEquals(e.blockLayer()[l].get(i), a.blockLayer()[l].get(i));
                }
                assertEquals(e.biomes().get(i), a.biomes().get(i));
            }
            assertArrayEquals(e.blockLights().getData(), a.blockLights().getData());
            assertArrayEquals(e.skyLights().getData(), a.skyLights().getData());
        }
    }

    /** Keeps what the reading hands over, without building a chunk. */
    private static final class Recorded implements IChunkBuilder {
        private final LevelProvider provider;
        private final int x;
        private final int z;
        ChunkState state;
        ChunkSection[] sections;
        short[] heightMap;
        List<CompoundTag> entities;
        List<CompoundTag> blockEntities;
        CompoundTag extraData;

        Recorded(LevelProvider provider, int x, int z) {
            this.provider = provider;
            this.x = x;
            this.z = z;
        }

        @Override public IChunkBuilder chunkX(int chunkX) { throw new UnsupportedOperationException(); }
        @Override public int getChunkX() { return x; }
        @Override public IChunkBuilder chunkZ(int chunkZ) { throw new UnsupportedOperationException(); }
        @Override public int getChunkZ() { return z; }
        @Override public IChunkBuilder state(ChunkState state) { this.state = state; return this; }
        @Override public IChunkBuilder levelProvider(LevelProvider levelProvider) { throw new UnsupportedOperationException(); }
        @Override public LevelProvider getLevelProvider() { return provider; }
        @Override public DimensionData getDimensionData() { return provider.getDimensionData(); }
        @Override public IChunkBuilder sections(ChunkSection[] sections) { this.sections = sections; return this; }
        @Override public ChunkSection[] getSections() { return sections; }
        @Override public IChunkBuilder heightMap(short[] heightMap) { this.heightMap = heightMap; return this; }
        @Override public IChunkBuilder entities(List<CompoundTag> entities) { this.entities = entities; return this; }
        @Override public IChunkBuilder blockEntities(List<CompoundTag> blockEntities) { this.blockEntities = blockEntities; return this; }
        @Override public IChunkBuilder extraData(CompoundTag extraData) { this.extraData = extraData; return this; }
        @Override public IChunk build() { throw new UnsupportedOperationException(); }
        @Override public IChunk emptyChunk(int chunkX, int chunkZ) { throw new UnsupportedOperationException(); }
    }
}
