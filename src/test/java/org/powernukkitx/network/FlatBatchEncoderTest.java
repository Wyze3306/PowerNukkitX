package org.powernukkitx.network;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandler;
import io.netty.channel.embedded.EmbeddedChannel;
import org.cloudburstmc.math.vector.Vector3f;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.data.BuildPlatform;
import org.cloudburstmc.protocol.bedrock.data.payload.list.PlayerListAddEntry;
import org.cloudburstmc.protocol.bedrock.data.payload.skin.ArmSizeType;
import org.cloudburstmc.protocol.bedrock.data.payload.skin.SerializedSkin;
import org.cloudburstmc.protocol.bedrock.data.payload.skin.SkinImage;
import org.cloudburstmc.protocol.bedrock.data.payload.skin.TrustedSkinFlag;
import org.cloudburstmc.protocol.bedrock.netty.BedrockBatchWrapper;
import org.cloudburstmc.protocol.bedrock.netty.BedrockPacketWrapper;
import org.cloudburstmc.protocol.bedrock.netty.codec.batch.BedrockBatchEncoder;
import org.cloudburstmc.protocol.bedrock.netty.codec.compression.SnappyCompression;
import org.cloudburstmc.protocol.bedrock.netty.codec.compression.ZlibCompression;
import org.cloudburstmc.protocol.bedrock.netty.codec.packet.BedrockPacketCodec;
import org.cloudburstmc.protocol.bedrock.netty.codec.packet.BedrockPacketCodec_v3;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.PlayerListPacket;
import org.cloudburstmc.protocol.bedrock.packet.SetActorMotionPacket;
import org.cloudburstmc.protocol.bedrock.packet.TextPacket;
import org.cloudburstmc.protocol.bedrock.data.TextPacketType;
import org.cloudburstmc.protocol.bedrock.data.payload.text.MessageOnly;
import org.cloudburstmc.protocol.common.util.VarInts;
import org.cloudburstmc.protocol.common.util.Zlib;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.powernukkitx.network.protocol.GameProtocol;
import org.powernukkitx.network.proxy.ProxyLink;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.stream.IntStream;

class FlatBatchEncoderTest {

    private static EmbeddedChannel channel(ChannelHandler batchEncoder) {
        return channel(batchEncoder, NetworkConstants.CODEC);
    }

    private static EmbeddedChannel channel(ChannelHandler batchEncoder, BedrockCodec protocol) {
        BedrockPacketCodec_v3 codec = new BedrockPacketCodec_v3();
        EmbeddedChannel channel = new EmbeddedChannel();
        channel.pipeline().addLast(BedrockBatchEncoder.NAME, batchEncoder);
        channel.pipeline().addLast(BedrockPacketCodec.NAME, codec);
        codec.setCodec(protocol);
        return channel;
    }

    private static List<BedrockPacket> packets() {
        SetActorMotionPacket motion = new SetActorMotionPacket();
        motion.setTargetRuntimeID(42L);
        motion.setMotion(Vector3f.from(0.5f, -1f, 2f));

        MessageOnly body = new MessageOnly();
        body.setMessage("x".repeat(300));
        TextPacket text = new TextPacket();
        text.setMessageType(TextPacketType.RAW);
        text.setSendersXUID("");
        text.setBody(body);

        SetActorMotionPacket other = new SetActorMotionPacket();
        other.setTargetRuntimeID(7L);
        other.setMotion(Vector3f.ZERO);
        return List.of(motion, text, other);
    }

    private static byte[] batch(ChannelHandler batchEncoder, List<BedrockPacket> packets) {
        EmbeddedChannel channel = channel(batchEncoder);
        for (BedrockPacket packet : packets) {
            channel.write(BedrockPacketWrapper.create(0, 0, 0, packet, null));
        }
        channel.flush();
        BedrockBatchWrapper written = channel.readOutbound();
        Assertions.assertNull(channel.readOutbound(), "one flush writes one batch");
        try {
            ByteBuf uncompressed = written.getUncompressed();
            return ByteBufUtil.getBytes(uncompressed, uncompressed.readerIndex(), uncompressed.readableBytes());
        } finally {
            written.release();
            channel.finishAndReleaseAll();
        }
    }

    @Test
    void writesTheSameBatchBytesAsTheProtocolLibrary() {
        Assertions.assertArrayEquals(batch(new BedrockBatchEncoder(), packets()), batch(new FlatBatchEncoder(), packets()));
    }

    @Test
    void splitsLimitedBatchesWithoutChangingPacketBytesOrOrder() {
        List<BedrockPacket> sample = packets();
        int limit = ProxyLink.MAX_BATCH_PACKETS;
        List<BedrockPacket> queued = IntStream.rangeClosed(0, limit)
            .mapToObj(index -> sample.get(index % sample.size())).toList();
        EmbeddedChannel channel = channel(new FlatBatchEncoder(limit, Integer.MAX_VALUE));
        ByteBuf joined = Unpooled.buffer();
        try {
            for (BedrockPacket packet : queued) {
                channel.write(BedrockPacketWrapper.create(0, 0, 0, packet, null));
            }
            channel.flush();
            for (int expected : new int[]{limit, 1}) {
                BedrockBatchWrapper written = channel.readOutbound();
                Assertions.assertNotNull(written);
                try {
                    Assertions.assertEquals(expected, written.getPackets().size());
                    joined.writeBytes(written.getUncompressed());
                } finally {
                    written.release();
                }
            }
            Assertions.assertNull(channel.readOutbound());
            Assertions.assertArrayEquals(batch(new BedrockBatchEncoder(), queued), ByteBufUtil.getBytes(joined));
        } finally {
            joined.release();
            channel.finishAndReleaseAll();
        }
    }

    @Test
    void splitsBatchesAtTheByteBudgetInPacketOrder() {
        List<BedrockPacket> sample = packets();
        List<BedrockPacket> queued = List.of(sample.get(0), sample.get(1), sample.get(1), sample.get(2));
        int limit = 512;
        EmbeddedChannel channel = channel(new FlatBatchEncoder(ProxyLink.MAX_BATCH_PACKETS, limit));
        ByteBuf joined = Unpooled.buffer();
        try {
            for (BedrockPacket packet : queued) {
                channel.write(BedrockPacketWrapper.create(0, 0, 0, packet, null));
            }
            channel.flush();
            for (int index = 0; index < 2; index++) {
                BedrockBatchWrapper written = channel.readOutbound();
                Assertions.assertNotNull(written);
                try {
                    Assertions.assertTrue(written.getUncompressed().readableBytes() <= limit);
                    Assertions.assertEquals(2, written.getPackets().size());
                    joined.writeBytes(written.getUncompressed());
                } finally {
                    written.release();
                }
            }
            Assertions.assertNull(channel.readOutbound());
            Assertions.assertArrayEquals(batch(new BedrockBatchEncoder(), queued), ByteBufUtil.getBytes(joined));
        } finally {
            joined.release();
            channel.finishAndReleaseAll();
        }
    }

    @ParameterizedTest
    @EnumSource(GameProtocol.class)
    void sendsLargePlayerListsInOrderWithEverySkinWithinTheTransportBudget(GameProtocol protocol) throws Exception {
        int limit = ProxyLink.MAX_UNCOMPRESSED_BATCH_BYTES;
        PlayerListPacket list = new PlayerListPacket();
        Random pixels = new Random(37L);
        for (int index = 0; index < 48; index++) {
            list.getEntries().add(playerListEntry(index, pixels));
        }
        EmbeddedChannel channel = channel(new FlatBatchEncoder(ProxyLink.MAX_BATCH_PACKETS, limit), protocol.codec());
        List<PlayerListAddEntry> decoded = new ArrayList<>();
        try {
            channel.writeAndFlush(BedrockPacketWrapper.create(0, 0, 0, list, null));
            BedrockBatchWrapper written;
            int batches = 0;
            while ((written = channel.readOutbound()) != null) {
                try {
                    batches++;
                    ByteBuf raw = written.getUncompressed().duplicate();
                    Assertions.assertTrue(raw.readableBytes() <= limit);
                    for (var compression : List.of(new ZlibCompression(Zlib.RAW), new SnappyCompression())) {
                        ByteBuf compressed = compression.encode(channel.pipeline().firstContext(), raw.duplicate());
                        try {
                            Assertions.assertTrue(compressed.readableBytes() + 1 <= 255 * 10_000);
                        } finally {
                            compressed.release();
                        }
                    }
                    while (raw.isReadable()) {
                        ByteBuf packet = raw.readSlice(VarInts.readUnsignedInt(raw));
                        PlayerListPacket result = (PlayerListPacket) protocol.codec().tryDecode(
                            protocol.codec().createHelper(), packet, VarInts.readUnsignedInt(packet));
                        result.getEntries().forEach(entry -> decoded.add((PlayerListAddEntry) entry));
                    }
                } finally {
                    written.release();
                }
            }
            Assertions.assertEquals(2, batches);
            Assertions.assertEquals(list.getEntries().size(), decoded.size());
            for (int index = 0; index < decoded.size(); index++) {
                PlayerListAddEntry expected = (PlayerListAddEntry) list.getEntries().get(index);
                PlayerListAddEntry actual = decoded.get(index);
                Assertions.assertEquals(expected.getUuid(), actual.getUuid());
                Assertions.assertEquals(expected.getActorUniqueID(), actual.getActorUniqueID());
                Assertions.assertEquals(expected.getPlayerName(), actual.getPlayerName());
                Assertions.assertArrayEquals(expected.getSerializedSkin().getImageData().getImageBytes(),
                    actual.getSerializedSkin().getImageData().getImageBytes());
            }
        } finally {
            channel.finishAndReleaseAll();
        }
    }

    private static PlayerListAddEntry playerListEntry(int index, Random pixels) {
        byte[] image = new byte[128 * 128 * 4];
        pixels.nextBytes(image);
        SerializedSkin skin = new SerializedSkin();
        skin.setID("skin" + index);
        skin.setPlayFabID("");
        skin.setResourcePatch("{}");
        skin.setImageData(new SkinImage(128, 128, image));
        skin.setCapeImageData(new SkinImage(0, 0, new byte[0]));
        skin.setGeometryData("");
        skin.setGeometryDataMinEngineVersion("");
        skin.setAnimationData("");
        skin.setCapeID("");
        skin.setFullID("full" + index);
        skin.setArmSize(ArmSizeType.WIDE);
        skin.setTrustedSkinFlag(TrustedSkinFlag.TRUE);
        skin.setProfileHash("");
        PlayerListAddEntry entry = new PlayerListAddEntry();
        entry.setUuid(new UUID(0, index));
        entry.setActorUniqueID(index);
        entry.setPlayerName("Load" + index);
        entry.setXblXUID(Integer.toString(index + 1));
        entry.setPlayFabID("");
        entry.setPlatformOnlineID("");
        entry.setBuildPlatform(BuildPlatform.UNKNOWN);
        entry.setSerializedSkin(skin);
        return entry;
    }

    @Test
    void flushWithoutPacketsWritesNothing() {
        EmbeddedChannel channel = channel(new FlatBatchEncoder());
        channel.flush();
        Assertions.assertNull(channel.readOutbound());
        channel.finishAndReleaseAll();
    }

    @Test
    void eachFlushWritesItsOwnBatch() {
        EmbeddedChannel channel = channel(new FlatBatchEncoder());
        for (BedrockPacket packet : packets()) {
            channel.writeAndFlush(BedrockPacketWrapper.create(0, 0, 0, packet, null));
        }
        int batches = 0;
        BedrockBatchWrapper batch;
        while ((batch = channel.readOutbound()) != null) {
            Assertions.assertEquals(1, batch.getPackets().size());
            batch.release();
            batches++;
        }
        Assertions.assertEquals(3, batches);
        channel.finishAndReleaseAll();
    }
}
