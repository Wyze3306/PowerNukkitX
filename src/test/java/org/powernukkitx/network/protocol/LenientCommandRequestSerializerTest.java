package org.powernukkitx.network.protocol;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodecHelper;
import org.cloudburstmc.protocol.bedrock.codec.v2259.Bedrock_v2259;
import org.cloudburstmc.protocol.bedrock.data.CurrentCmdVersion;
import org.cloudburstmc.protocol.bedrock.data.command.CommandOriginData;
import org.cloudburstmc.protocol.bedrock.data.command.CommandOriginType;
import org.cloudburstmc.protocol.bedrock.packet.CommandRequestPacket;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.powernukkitx.network.NetworkConstants;
import org.powernukkitx.network.protocol.legacy.LegacyCodec_v2225;

import java.util.UUID;

class LenientCommandRequestSerializerTest {
    private static final String UNKNOWN = "sameactorblockreplacementretainsitemsfix";

    @Test
    void libraryRefusesTheVersionOf1_26_70Clients() {
        Assertions.assertThrows(Exception.class, () -> decode(Bedrock_v2259.CODEC, "/top", UNKNOWN));
    }

    @Test
    void unknownVersionIsReadAsLatest() {
        for (BedrockCodec codec : new BedrockCodec[]{NetworkConstants.CODEC, LegacyCodec_v2225.CODEC}) {
            final CommandRequestPacket packet = decode(codec, "/top", UNKNOWN);
            Assertions.assertEquals("/top", packet.getCommand());
            Assertions.assertEquals(CurrentCmdVersion.LATEST, packet.getVersion());
            Assertions.assertEquals(CommandOriginType.PLAYER, packet.getCommandOrigin().getCommandType());
        }
    }

    @Test
    void knownVersionIsKept() {
        final CurrentCmdVersion known = CurrentCmdVersion.values()[3];
        Assertions.assertEquals(known, decode(NetworkConstants.CODEC, "/spawn", known.getId()).getVersion());
    }

    private static CommandRequestPacket decode(BedrockCodec codec, String command, String version) {
        final BedrockCodecHelper helper = codec.createHelper();
        final ByteBuf buffer = Unpooled.buffer();
        try {
            helper.writeString(buffer, command);
            helper.writeCommandOrigin(buffer, new CommandOriginData(CommandOriginType.PLAYER, UUID.randomUUID(), "", -1));
            buffer.writeBoolean(false);
            helper.writeString(buffer, version);
            final int id = codec.getPacketDefinition(CommandRequestPacket.class).getId();
            final CommandRequestPacket packet = (CommandRequestPacket) codec.tryDecode(helper, buffer, id);
            Assertions.assertEquals(0, buffer.readableBytes());
            return packet;
        } finally {
            buffer.release();
        }
    }
}
