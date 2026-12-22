package org.powernukkitx;

import org.cloudburstmc.protocol.bedrock.data.skin.ImageData;
import org.junit.jupiter.api.Test;
import org.powernukkitx.entity.EntityHuman;
import org.powernukkitx.entity.data.human.Skin;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PlayerSpawnVisibilityTest {
    @Test
    void joiningPlayerIsNotPublishedToAnArrivingViewer() {
        Player joining = PlayerFixture.newPlayer();
        Player viewer = viewerOf(joining);
        joining.setHealth(20);
        joining.setSkin(validSkin());
        assertNull(joining.getInventory());

        joining.spawnTo(viewer);

        assertFalse(joining.getViewers().containsKey(viewer.getLoaderId()));
        verify(viewer, never()).sendPacket(any());
    }

    @Test
    void humanWithoutInventoryDoesNotReserveAViewer() {
        Player human = PlayerFixture.newPlayer();
        Player viewer = viewerOf(human);
        human.setHealth(20);
        human.setSkin(validSkin());
        human.loggedIn = true;
        assertNull(human.getInventory());

        human.spawnTo(viewer);

        assertFalse(human.getViewers().containsKey(viewer.getLoaderId()));
        verify(viewer, never()).sendPacket(any());
    }

    private Player viewerOf(Player source) {
        Player viewer = mock(Player.class);
        viewer.spawned = true;
        when(viewer.getLevel()).thenReturn(source.getLevel());
        when(viewer.getLoaderId()).thenReturn(1);
        when(viewer.canSee(source)).thenReturn(true);
        return viewer;
    }

    private Skin validSkin() {
        return new Skin(org.cloudburstmc.protocol.bedrock.data.skin.Skin.builder()
            .skinId("spawn-visibility-test")
            .skinResourcePatch(EntityHuman.GEOMETRY_CUSTOM)
            .skinData(ImageData.of(64, 64, new byte[64 * 64 * 4]))
            .build());
    }
}
