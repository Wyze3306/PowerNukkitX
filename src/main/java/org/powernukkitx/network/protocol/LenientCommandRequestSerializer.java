package org.powernukkitx.network.protocol;

import io.netty.buffer.ByteBuf;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodecHelper;
import org.cloudburstmc.protocol.bedrock.codec.v898.serializer.CommandRequestSerializer_v898;
import org.cloudburstmc.protocol.bedrock.data.CurrentCmdVersion;
import org.cloudburstmc.protocol.bedrock.packet.CommandRequestPacket;

/**
 * Reads the command version a client sends without refusing the ones the protocol library does not know.
 * <p>
 * Every Minecraft release adds command versions, and 1.26.70 clients send
 * {@code sameactorblockreplacementretainsitemsfix}: the library's serializer throws on it, which drops the whole
 * packet as a bad packet and disconnects the player on their first command. The server does not read the version, so
 * an unknown one is taken as {@link CurrentCmdVersion#LATEST}.
 */
public class LenientCommandRequestSerializer extends CommandRequestSerializer_v898 {
    public static final LenientCommandRequestSerializer INSTANCE = new LenientCommandRequestSerializer();

    protected LenientCommandRequestSerializer() {
    }

    @Override
    public void deserialize(ByteBuf buffer, BedrockCodecHelper helper, CommandRequestPacket packet) {
        packet.setCommand(helper.readStringMaxLen(buffer, 1000));
        packet.setCommandOrigin(helper.readCommandOrigin(buffer));
        packet.setInternal(buffer.readBoolean());
        packet.setVersion(version(helper.readString(buffer)));
    }

    static CurrentCmdVersion version(String id) {
        for (CurrentCmdVersion version : CurrentCmdVersion.values()) {
            if (version.getId().equalsIgnoreCase(id)) {
                return version;
            }
        }
        return CurrentCmdVersion.LATEST;
    }
}
