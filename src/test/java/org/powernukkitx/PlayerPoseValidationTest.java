package org.powernukkitx;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.powernukkitx.block.Block;
import org.powernukkitx.block.BlockID;
import org.powernukkitx.item.Item;
import org.powernukkitx.item.ItemID;
import org.powernukkitx.level.Level;
import org.powernukkitx.math.Vector3;

/**
 * A client can claim to swim or crawl anywhere: both poses shrink the player and lift movement
 * checks. They are only granted where the client itself would take them, and dropped once nothing
 * allows them anymore.
 */
class PlayerPoseValidationTest {

    static TestPlayer player;
    static Level level;

    @BeforeAll
    static void boot() {
        player = PlayerFixture.newPlayer();
        level = player.getLevel();
    }

    private static void fill(int x0, int y0, int z0, int x1, int y1, int z1, String id) {
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    level.setBlock(new Vector3(x, y, z), Block.get(id));
                }
            }
        }
    }

    @Test
    void swimmingNeedsWaterAround() {
        fill(-3, 199, -3, 3, 204, 3, BlockID.AIR);
        player.setPosition(new Vector3(0.5, 200, 0.5));
        Assertions.assertFalse(player.canStartSwimming(new Vector3(0.5, 200, 0.5)), "dry air");

        fill(0, 200, 0, 0, 200, 0, BlockID.WATER);
        Assertions.assertTrue(player.canStartSwimming(new Vector3(0.5, 200, 0.5)));

        fill(0, 200, 0, 0, 200, 0, BlockID.AIR);
        Assertions.assertFalse(player.canStartSwimming(new Vector3(0.5, 200, 0.5)));
        fill(10, 200, 0, 10, 200, 0, BlockID.WATER);
        Assertions.assertTrue(player.canStartSwimming(new Vector3(10.5, 200, 0.5)), "where the client already is");
        fill(10, 200, 0, 10, 200, 0, BlockID.AIR);
    }

    @Test
    void crawlingNeedsALowCeiling() {
        fill(17, 199, -3, 23, 204, 3, BlockID.AIR);
        player.setPosition(new Vector3(20.5, 200, 0.5));
        Assertions.assertFalse(player.canStartCrawling(new Vector3(20.5, 200, 0.5)), "room to stand");

        fill(20, 201, 0, 20, 201, 0, BlockID.STONE);
        Assertions.assertTrue(player.canStartCrawling(new Vector3(20.5, 200, 0.5)), "one block of room");
        fill(20, 201, 0, 20, 201, 0, BlockID.AIR);
    }

    @Test
    void strayPosesEndAfterAGrace() {
        fill(37, 199, -3, 43, 204, 3, BlockID.AIR);
        player.setPosition(new Vector3(40.5, 200, 0.5));
        player.setSwimming(true);
        player.setCrawling(true);
        for (int tick = 0; tick < 10; tick++) {
            player.checkStrayPose();
        }
        Assertions.assertTrue(player.isSwimming(), "a jump out of the water keeps the pose for a moment");
        player.checkStrayPose();
        Assertions.assertFalse(player.isSwimming());
        Assertions.assertFalse(player.isCrawling());

        // Swimming on into a tunnel one block high is what the client does too
        fill(40, 201, 0, 40, 201, 0, BlockID.STONE);
        player.setSwimming(true);
        for (int tick = 0; tick < 40; tick++) {
            player.checkStrayPose();
        }
        Assertions.assertTrue(player.isSwimming());
        fill(40, 201, 0, 40, 201, 0, BlockID.AIR);

        fill(40, 200, 0, 40, 200, 0, BlockID.WATER);
        for (int tick = 0; tick < 40; tick++) {
            player.checkStrayPose();
        }
        Assertions.assertTrue(player.isSwimming(), "in water");
        fill(40, 200, 0, 40, 200, 0, BlockID.AIR);
        player.setSwimming(false);
    }

    @Test
    void glidingNeedsAnElytra() {
        Assertions.assertFalse(player.canStartGliding(), "no elytra worn");
        if (player.getInventory() == null) {
            return;
        }
        final Item elytra = Item.get(ItemID.ELYTRA);
        player.getInventory().setChestplate(elytra);
        Assertions.assertTrue(player.canStartGliding());
        elytra.setDamage(elytra.getMaxDurability() - 1);
        player.getInventory().setChestplate(elytra);
        Assertions.assertFalse(player.canStartGliding(), "a broken elytra does not glide");
        player.getInventory().setChestplate(Item.AIR);
    }
}
