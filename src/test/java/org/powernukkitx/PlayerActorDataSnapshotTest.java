package org.powernukkitx;

import org.cloudburstmc.protocol.bedrock.data.actor.ActorDataTypes;
import org.cloudburstmc.protocol.bedrock.data.actor.ActorFlags;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.SetActorDataPacket;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class PlayerActorDataSnapshotTest {
    @Test
    void queuedPacketsKeepTheMetadataFromSendTime() {
        Player player = PlayerFixture.newPlayer();
        Player viewer = mock(Player.class);
        player.setDataProperty(ActorDataTypes.NAME, "before", false);
        player.setDataFlag(ActorFlags.SNEAKING, false, false);

        player.sendData(viewer);
        player.broadcastClientSyncedProperties(viewer);

        player.setDataProperty(ActorDataTypes.NAME, "after", false);
        player.setDataFlag(ActorFlags.SNEAKING, true, false);

        ArgumentCaptor<BedrockPacket> sent = ArgumentCaptor.forClass(BedrockPacket.class);
        verify(viewer, times(2)).sendPacket(sent.capture());
        assertTrue(player.getDataFlag(ActorFlags.SNEAKING));
        for (BedrockPacket packet : sent.getAllValues()) {
            var metadata = ((SetActorDataPacket) packet).getActorData();
            assertEquals("before", metadata.get(ActorDataTypes.NAME));
            assertFalse(metadata.getFlags().contains(ActorFlags.SNEAKING));
        }
    }
}
