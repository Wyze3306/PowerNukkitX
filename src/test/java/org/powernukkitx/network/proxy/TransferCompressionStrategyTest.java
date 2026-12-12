package org.powernukkitx.network.proxy;

import cn.powernukkitx.libdeflate.Libdeflate;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.cloudburstmc.protocol.bedrock.data.PacketCompressionAlgorithm;
import org.cloudburstmc.protocol.bedrock.netty.BedrockBatchWrapper;
import org.cloudburstmc.protocol.bedrock.netty.BedrockPacketWrapper;
import org.cloudburstmc.protocol.bedrock.netty.codec.compression.BatchCompression;
import org.cloudburstmc.protocol.bedrock.netty.codec.compression.SimpleCompressionStrategy;
import org.cloudburstmc.protocol.bedrock.netty.codec.compression.ZlibCompression;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.BiomeDefinitionListPacket;
import org.cloudburstmc.protocol.bedrock.packet.CraftingDataPacket;
import org.cloudburstmc.protocol.bedrock.packet.CreativeContentPacket;
import org.cloudburstmc.protocol.bedrock.packet.ItemRegistryPacket;
import org.cloudburstmc.protocol.bedrock.packet.LevelChunkPacket;
import org.cloudburstmc.protocol.bedrock.packet.PlayerListPacket;
import org.cloudburstmc.protocol.bedrock.packet.TextPacket;
import org.cloudburstmc.protocol.common.util.Zlib;
import org.junit.jupiter.api.Test;
import org.powernukkitx.network.protocol.GameProtocol;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class TransferCompressionStrategyTest {
    @Test
    void retainsNegotiatedCompressionForMixedBatchesAndDecoding() {
        var standard = new SimpleCompressionStrategy(new ZlibCompression(Zlib.RAW));
        var strategy = new TransferCompressionStrategy(standard, GameProtocol.NATIVE);
        BedrockBatchWrapper mixed = batch(new CraftingDataPacket(), new TextPacket());
        BedrockBatchWrapper mixedRegistry = batch(new ItemRegistryPacket(), new TextPacket());
        BedrockBatchWrapper mixedCreative = batch(new CreativeContentPacket(), new TextPacket());
        try {
            assertSame(standard.getCompression(mixed), strategy.getCompression(mixed));
            assertSame(standard.getCompression(mixedRegistry), strategy.getCompression(mixedRegistry));
            assertSame(standard.getCompression(mixedCreative), strategy.getCompression(mixedCreative));
            assertSame(standard.getDefaultCompression(), strategy.getDefaultCompression());
            assertSame(standard.getCompression(PacketCompressionAlgorithm.ZLIB),
                strategy.getCompression(PacketCompressionAlgorithm.ZLIB));
        } finally {
            mixedCreative.release();
            mixedRegistry.release();
            mixed.release();
        }
    }

    @Test
    void standardZlibDecodesNativeTransferBatches() throws Exception {
        assumeTrue(Libdeflate.isAvailable());
        var standard = new SimpleCompressionStrategy(new ZlibCompression(Zlib.RAW));
        var strategy = new TransferCompressionStrategy(standard, GameProtocol.NATIVE);
        BedrockBatchWrapper recipes = batch(new CraftingDataPacket());
        LevelChunkPacket chunk = new LevelChunkPacket();
        chunk.setSerializedChunkData(Unpooled.EMPTY_BUFFER);
        BedrockBatchWrapper terrain = batch(new TextPacket(), chunk);
        EmbeddedChannel channel = new EmbeddedChannel(new ChannelInboundHandlerAdapter());
        byte[] expected = "minecraft:recipe".repeat(4096).getBytes(StandardCharsets.UTF_8);
        ByteBuf input = Unpooled.buffer().writeShort(0).writeBytes(expected).skipBytes(2);
        terrain.setUncompressed(input.retainedDuplicate());
        try {
            var compression = strategy.getCompression(recipes);
            assertNotSame(standard.getCompression(recipes), compression);
            var terrainCompression = strategy.getCompression(terrain);
            assertNotSame(compression, terrainCompression);
            assertNotSame(standard.getCompression(terrain), terrainCompression);
            assertEquals(6, terrainCompression.getLevel());
            var context = channel.pipeline().firstContext();
            var decoder = standard.getCompression(PacketCompressionAlgorithm.ZLIB);
            for (var outbound : List.of(compression, terrainCompression)) {
                ByteBuf encoded = outbound.encode(context, input);
                try {
                    assertDecoded(context, decoder, encoded, expected);
                } finally {
                    encoded.release();
                }
            }
        } finally {
            input.release();
            terrain.release();
            recipes.release();
            channel.finishAndReleaseAll();
        }
    }

    @Test
    void largeTerrainBatchesKeepTheOriginalCompressionLevel() {
        var standard = new SimpleCompressionStrategy(new ZlibCompression(Zlib.RAW));
        var strategy = new TransferCompressionStrategy(standard, GameProtocol.NATIVE);
        LevelChunkPacket chunk = new LevelChunkPacket();
        chunk.setSerializedChunkData(Unpooled.EMPTY_BUFFER);
        BedrockBatchWrapper terrain = batch(chunk);
        int rawSize = 4 * 1024 * 1024 + 1;
        terrain.setUncompressed(Unpooled.buffer(rawSize).writeZero(rawSize));
        try {
            var compression = strategy.getCompression(terrain);
            assertNotSame(standard.getDefaultCompression(), compression);
            assertEquals(standard.getDefaultCompression().getLevel(), compression.getLevel());
        } finally {
            terrain.release();
        }
    }

    @Test
    void keepsNegotiatedCompressionForSmallMixedOrOversizedPlayerListBatches() {
        var standard = new SimpleCompressionStrategy(new ZlibCompression(Zlib.RAW));
        var strategy = new TransferCompressionStrategy(standard, GameProtocol.NATIVE);
        BedrockBatchWrapper small = batch(new PlayerListPacket());
        BedrockBatchWrapper mixed = batch(new PlayerListPacket(), new TextPacket());
        BedrockBatchWrapper oversized = batch(new PlayerListPacket());
        int minimum = 64 * 1024;
        int oversizedBytes = ProxyLink.MAX_UNCOMPRESSED_BATCH_BYTES + 1;
        try {
            assertSame(standard.getCompression(small), strategy.getCompression(small));
            small.setUncompressed(Unpooled.buffer(minimum - 1).writeZero(minimum - 1));
            mixed.setUncompressed(Unpooled.buffer(minimum).writeZero(minimum));
            oversized.setUncompressed(Unpooled.buffer(oversizedBytes).writeZero(oversizedBytes));
            for (var batch : List.of(small, mixed, oversized)) {
                assertSame(standard.getCompression(batch), strategy.getCompression(batch));
            }
        } finally {
            oversized.release();
            mixed.release();
            small.release();
        }
    }

    @Test
    void compressesLargeStandalonePlayerListsWithoutCachingTheirContents() throws Exception {
        assumeTrue(Libdeflate.isAvailable());
        var standard = new SimpleCompressionStrategy(new ZlibCompression(Zlib.RAW));
        BedrockBatchWrapper playerList = batch(new PlayerListPacket());
        EmbeddedChannel channel = new EmbeddedChannel(new ChannelInboundHandlerAdapter());
        byte[] expected = new byte[64 * 1024];
        ByteBuf input = Unpooled.directBuffer(expected.length).writeBytes(expected);
        playerList.setUncompressed(input.retainedDuplicate());
        try {
            var context = channel.pipeline().firstContext();
            var decoder = standard.getCompression(PacketCompressionAlgorithm.ZLIB);
            for (var protocol : GameProtocol.all()) {
                var strategy = new TransferCompressionStrategy(standard, protocol);
                var compression = strategy.getCompression(playerList);
                assertNotSame(standard.getCompression(playerList), compression);
                assertEquals(7, compression.getLevel());
                for (int attempt = 0; attempt < 2; attempt++) {
                    ByteBuf encoded = compression.encode(context, input);
                    try {
                        assertFalse(encoded.isReadOnly());
                        assertDecoded(context, decoder, encoded, expected);
                    } finally {
                        encoded.release();
                    }
                }
            }
        } finally {
            input.release();
            playerList.release();
            channel.finishAndReleaseAll();
        }
    }

    @Test
    void reusesOnlyIdenticalEncodedRecipes() throws Exception {
        assertReusesOnlyIdenticalBatches(new CraftingDataPacket(), "minecraft:cached_recipe".repeat(4096));
    }

    @Test
    void reusesOnlyIdenticalEncodedItemRegistries() throws Exception {
        assertReusesOnlyIdenticalBatches(new ItemRegistryPacket(), "minecraft:cached_item_registry".repeat(4096));
    }

    @Test
    void reusesOnlyIdenticalEncodedBiomeDefinitions() throws Exception {
        assertReusesOnlyIdenticalBatches(new BiomeDefinitionListPacket(), "minecraft:cached_biome_definition".repeat(4096));
    }

    @Test
    void reusesOnlyIdenticalEncodedCreativeContentBelowDefaultThreshold() throws Exception {
        assertReusesOnlyIdenticalBatches(new CreativeContentPacket(), "minecraft:creative".repeat(3072));
    }

    private static void assertReusesOnlyIdenticalBatches(BedrockPacket packet, String content) throws Exception {
        assumeTrue(Libdeflate.isAvailable());
        var standard = new SimpleCompressionStrategy(new ZlibCompression(Zlib.RAW));
        var nativeStrategy = new TransferCompressionStrategy(standard, GameProtocol.NATIVE);
        var legacyStrategy = new TransferCompressionStrategy(standard, GameProtocol.V1_26_60);
        BedrockBatchWrapper batch = batch(packet);
        EmbeddedChannel channel = new EmbeddedChannel(new ChannelInboundHandlerAdapter());
        byte[] expected = content.getBytes(StandardCharsets.UTF_8);
        ByteBuf input = Unpooled.directBuffer().writeByte(0).writeBytes(expected).skipBytes(1);
        try {
            var context = channel.pipeline().firstContext();
            var compression = nativeStrategy.getCompression(batch);
            var decoder = standard.getCompression(PacketCompressionAlgorithm.ZLIB);
            assertNotSame(standard.getCompression(batch), compression);
            assertNotSame(compression, legacyStrategy.getCompression(batch));

            ByteBuf first = compression.encode(context, input);
            byte[] compressed;
            try {
                compressed = ByteBufUtil.getBytes(first);
                assertDecoded(context, decoder, first, expected);
            } finally {
                first.release();
            }

            ByteBuf repeated = compression.encode(context, input);
            try {
                assertTrue(repeated.isReadOnly());
                assertArrayEquals(compressed, ByteBufUtil.getBytes(repeated));
                assertDecoded(context, decoder, repeated, expected);
            } finally {
                repeated.release();
            }

            expected[expected.length - 1] ^= 1;
            input.setByte(input.writerIndex() - 1, expected[expected.length - 1]);
            ByteBuf changed = compression.encode(context, input);
            try {
                assertDecoded(context, decoder, changed, expected);
            } finally {
                changed.release();
            }
        } finally {
            input.release();
            batch.release();
            channel.finishAndReleaseAll();
        }
    }

    private static void assertDecoded(ChannelHandlerContext context, BatchCompression decoder, ByteBuf encoded,
                                      byte[] expected) throws Exception {
        ByteBuf decoded = decoder.decode(context, encoded);
        try {
            assertArrayEquals(expected, ByteBufUtil.getBytes(decoded));
        } finally {
            decoded.release();
        }
    }

    private static BedrockBatchWrapper batch(BedrockPacket... packets) {
        BedrockBatchWrapper batch = BedrockBatchWrapper.newInstance();
        for (BedrockPacket packet : packets) {
            batch.addPacket(BedrockPacketWrapper.create(0, 0, 0, packet, null));
        }
        return batch;
    }
}
