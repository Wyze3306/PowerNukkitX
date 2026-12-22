package org.powernukkitx.entity;

import org.apache.commons.lang3.reflect.FieldUtils;
import org.cloudburstmc.protocol.bedrock.data.skin.ImageData;
import org.junit.jupiter.api.Test;
import org.powernukkitx.PlayerFixture;
import org.powernukkitx.ServerMockFixture;
import org.powernukkitx.TestPlayer;
import org.powernukkitx.entity.data.human.Skin;
import org.powernukkitx.inventory.HumanInventory;
import org.powernukkitx.nbt.tag.CompoundTag;
import org.powernukkitx.utils.SkinUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A skin the login accepts must also be one the player file can be written with.
 */
class HumanSkinSaveTest {

    @Test
    void savesASkinWithoutItsOptionalFields() throws IllegalAccessException {
        ServerMockFixture.boot();
        org.cloudburstmc.protocol.bedrock.data.skin.Skin skin = org.cloudburstmc.protocol.bedrock.data.skin.Skin.builder()
            .skinId("skin")
            .skinResourcePatch(SkinUtils.convertGeometryName("geometry.humanoid.custom"))
            .skinData(ImageData.of(64, 64, new byte[64 * 64 * 4]))
            .playFabId(null)
            .capeId(null)
            .capeData(null)
            .armSize(null)
            .skinColor(null)
            .geometryData(null)
            .animationData(null)
            .build();
        assertTrue(SkinUtils.isValid(skin), "the login accepts this skin");

        TestPlayer player = PlayerFixture.get();
        if (player.getInventory() == null) {
            // The fixture player never went through Player#initEntity
            FieldUtils.writeField(player, "inventory", new HumanInventory(player), true);
        }
        Skin previousSkin = player.getSkin();
        CompoundTag previousNbt = player.nbt;
        player.nbt = new CompoundTag();
        player.setSkin(new Skin(skin));
        try {
            player.saveHumanEntity(player);

            CompoundTag saved = player.nbt.getCompound("Skin");
            assertEquals("skin", saved.getString("ModelId"));
            assertEquals("", saved.getString("CapeId"));
            assertEquals(0, saved.getInt("CapeImageWidth"));
            assertFalse(saved.contains("PlayFabId"));
        } finally {
            player.setSkin(previousSkin);
            player.nbt = previousNbt;
        }
    }
}
