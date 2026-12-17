package org.powernukkitx.level;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.powernukkitx.ServerMockFixture;
import org.powernukkitx.block.Block;
import org.powernukkitx.block.BlockID;
import org.powernukkitx.block.BlockState;
import org.powernukkitx.level.format.IChunk;
import org.powernukkitx.block.BlockLightProperties;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * The column written in one go gives the sky light the cell-by-cell writing gave, whatever was stored before.
 */
class SkyLightColumnTest {
    private static final String[] BLOCKS = {BlockID.AIR, BlockID.AIR, BlockID.AIR, BlockID.AIR, BlockID.GLASS,
            BlockID.OAK_LEAVES, BlockID.WATER, BlockID.ICE, BlockID.SLIME, BlockID.STONE};

    static Level level;

    @BeforeAll
    static void boot() {
        ServerMockFixture.boot();
        level = ServerMockFixture.level;
    }

    @Test
    void sameLightAsCellByCell() {
        Random random = new Random(20261217L);
        DimensionData dim = level.getDimensionData();
        int minY = dim.getMinHeight();
        int maxY = dim.getMaxHeight();
        for (int column = 0; column < 300; column++) {
            int x = 4000 + random.nextInt(64);
            int z = -4000 + random.nextInt(64);
            IChunk chunk = level.getChunk(x >> 4, z >> 4, true);
            // Mostly air with a few blocks; sometimes a solid floor that leaves a dark region below.
            for (int y = minY; y <= maxY; y++) {
                String id = random.nextInt(12) == 0 ? BLOCKS[random.nextInt(BLOCKS.length)] : BlockID.AIR;
                level.setBlock(x, y, z, 0, Block.get(id), false, false);
            }
            if (random.nextBoolean()) {
                level.setBlock(x, minY + random.nextInt(maxY - minY), z, 0, Block.get(BlockID.STONE), false, false);
            }
            // Whatever was stored before must not matter.
            for (int y = minY; y <= maxY; y++) {
                if (random.nextInt(3) == 0) chunk.setBlockSkyLight(x & 15, y, z & 15, random.nextInt(16));
            }

            int[] expected = cellByCell(chunk, x & 15, z & 15, minY, maxY);
            level.updateBlockSkyLight(x, 70, z);
            for (int y = minY; y <= maxY; y++) {
                assertEquals(expected[y - minY], chunk.getBlockSkyLight(x & 15, y, z & 15), "column " + column + " y=" + y);
            }

            chunk.setChanged(false);
            level.updateBlockSkyLight(x, 70, z);
            assertFalse(chunk.hasChanged(), "a column already right must not mark the chunk for saving");
        }
    }

    /** The light the former cell-by-cell writing gave. */
    private static int[] cellByCell(IChunk chunk, int x, int z, int minY, int maxY) {
        int[] out = new int[maxY - minY + 1];
        int level = 15;
        for (int y = maxY; y >= minY; y--) {
            BlockState state = chunk.getBlockState(x, y, z, 0);
            int packed = BlockLightProperties.packed(state);
            if (!BlockLightProperties.isTransparent(packed)) {
                level = 0;
            } else if (BlockLightProperties.diffusesSkyLight(packed)) {
                level--;
            } else {
                level -= BlockLightProperties.lightLevel(packed);
            }
            if (level <= 0) break;
            out[y - minY] = level;
        }
        return out;
    }
}
