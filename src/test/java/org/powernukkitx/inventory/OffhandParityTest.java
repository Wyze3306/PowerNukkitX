package org.powernukkitx.inventory;

import org.apache.commons.lang3.reflect.FieldUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.powernukkitx.PlayerFixture;
import org.powernukkitx.ServerMockFixture;
import org.powernukkitx.TestPlayer;
import org.powernukkitx.block.BlockChest;
import org.powernukkitx.block.BlockDirt;
import org.powernukkitx.block.BlockStone;
import org.powernukkitx.item.Item;
import org.powernukkitx.item.ItemID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OffhandParityTest {

    private TestPlayer player;
    private Object previousInventory;
    private Object previousOffhandInventory;

    @BeforeEach
    void setUp() throws IllegalAccessException {
        ServerMockFixture.boot();
        player = PlayerFixture.get();
        player.spawned = true;
        player.setHealthCurrent(20);
        player.lastOffhandSwapTick = -1;
        previousInventory = FieldUtils.readField(player, "inventory", true);
        previousOffhandInventory = FieldUtils.readField(player, "offhandInventory", true);
        FieldUtils.writeField(player, "inventory", new HumanInventory(player), true);
        FieldUtils.writeField(player, "offhandInventory", new HumanOffHandInventory(player), true);
        player.getInventory().setItem(player.getInventory().getHeldItemIndex(), Item.get(ItemID.DIAMOND, 0, 3));
        player.getOffhandInventory().setItem(0, Item.get(ItemID.TOTEM_OF_UNDYING));
    }

    @AfterEach
    void tearDown() throws IllegalAccessException {
        FieldUtils.writeField(player, "inventory", previousInventory, true);
        FieldUtils.writeField(player, "offhandInventory", previousOffhandInventory, true);
    }

    @Test
    void swapsTheHeldItemWithTheOffhandItem() {
        OffhandParity.swap(player);

        assertEquals(ItemID.TOTEM_OF_UNDYING, player.getInventory().getItemInMainHand().getId());
        assertEquals(ItemID.DIAMOND, player.getOffhandInventory().getItem(0).getId());
        assertEquals(3, player.getOffhandInventory().getItem(0).getCount());
    }

    @Test
    void aKeyPressReportedTwiceInATickSwapsOnce() {
        OffhandParity.swap(player);
        OffhandParity.swap(player);

        assertEquals(ItemID.DIAMOND, player.getOffhandInventory().getItem(0).getId());
    }

    @Test
    void onlyBlocksThatTakeAnyItemReactToAClick() {
        assertTrue(OffhandParity.reactsToClick(new BlockChest()));
        assertFalse(OffhandParity.reactsToClick(new BlockDirt()));
        assertFalse(OffhandParity.reactsToClick(new BlockStone()));
    }
}
