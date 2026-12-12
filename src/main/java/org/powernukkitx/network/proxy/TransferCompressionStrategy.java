package org.powernukkitx.network.proxy;

import cn.powernukkitx.libdeflate.CompressionType;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import org.cloudburstmc.protocol.bedrock.data.CompressionAlgorithm;
import org.cloudburstmc.protocol.bedrock.netty.BedrockBatchWrapper;
import org.cloudburstmc.protocol.bedrock.netty.codec.compression.BatchCompression;
import org.cloudburstmc.protocol.bedrock.netty.codec.compression.CompressionStrategy;
import org.cloudburstmc.protocol.bedrock.netty.codec.compression.ZlibCompression;
import org.cloudburstmc.protocol.bedrock.packet.BiomeDefinitionListPacket;
import org.cloudburstmc.protocol.bedrock.packet.CraftingDataPacket;
import org.cloudburstmc.protocol.bedrock.packet.CreativeContentPacket;
import org.cloudburstmc.protocol.bedrock.packet.ItemRegistryPacket;
import org.cloudburstmc.protocol.bedrock.packet.LevelChunkPacket;
import org.cloudburstmc.protocol.bedrock.packet.PlayerListPacket;
import org.cloudburstmc.protocol.common.util.Zlib;
import org.jetbrains.annotations.NotNull;
import org.powernukkitx.network.protocol.GameProtocol;
import org.powernukkitx.utils.PNXLibDeflater;

import java.nio.ByteBuffer;

/** Uses native raw DEFLATE for large game data on authenticated proxy transfers. */
public final class TransferCompressionStrategy implements CompressionStrategy {
    private static final int NO_CACHE = Integer.MAX_VALUE;
    private static final int DEFAULT_MIN_CACHEABLE_BYTES = 64 * 1024;
    private static final int CREATIVE_MIN_CACHEABLE_BYTES = 48 * 1024;
    private static final int MIN_NATIVE_PLAYER_LIST_BYTES = 64 * 1024;
    private static final int FAST_TERRAIN_MAX_BYTES = 4 * 1024 * 1024;
    private static final BatchCompression NATIVE_DEFLATE = new NativeDeflate(NO_CACHE);
    private static final BatchCompression FAST_TERRAIN = new NativeDeflate(NO_CACHE, 6);
    private static final BatchCompression NATIVE_RECIPES = new NativeDeflate(DEFAULT_MIN_CACHEABLE_BYTES);
    private static final BatchCompression LEGACY_RECIPES = new NativeDeflate(DEFAULT_MIN_CACHEABLE_BYTES);
    private static final BatchCompression NATIVE_ITEM_REGISTRY = new NativeDeflate(DEFAULT_MIN_CACHEABLE_BYTES);
    private static final BatchCompression LEGACY_ITEM_REGISTRY = new NativeDeflate(DEFAULT_MIN_CACHEABLE_BYTES);
    private static final BatchCompression NATIVE_BIOMES = new NativeDeflate(DEFAULT_MIN_CACHEABLE_BYTES);
    private static final BatchCompression LEGACY_BIOMES = new NativeDeflate(DEFAULT_MIN_CACHEABLE_BYTES);
    private static final BatchCompression NATIVE_CREATIVE = new NativeDeflate(CREATIVE_MIN_CACHEABLE_BYTES);
    private static final BatchCompression LEGACY_CREATIVE = new NativeDeflate(CREATIVE_MIN_CACHEABLE_BYTES);
    private final CompressionStrategy defaultStrategy;
    private final BatchCompression recipeCompression;
    private final BatchCompression itemRegistryCompression;
    private final BatchCompression biomeCompression;
    private final BatchCompression creativeCompression;

    /** Wraps the negotiated Zlib strategy without changing its inbound compression. */
    public TransferCompressionStrategy(@NotNull CompressionStrategy defaultStrategy, @NotNull GameProtocol protocol) {
        this.defaultStrategy = defaultStrategy;
        this.recipeCompression = protocol.isNative() ? NATIVE_RECIPES : LEGACY_RECIPES;
        this.itemRegistryCompression = protocol.isNative() ? NATIVE_ITEM_REGISTRY : LEGACY_ITEM_REGISTRY;
        this.biomeCompression = protocol.isNative() ? NATIVE_BIOMES : LEGACY_BIOMES;
        this.creativeCompression = protocol.isNative() ? NATIVE_CREATIVE : LEGACY_CREATIVE;
    }

    @Override
    public BatchCompression getCompression(BedrockBatchWrapper batch) {
        var packets = batch.getPackets();
        final ByteBuf uncompressed = batch.getUncompressed();
        if (packets.size() == 1) {
            var packet = packets.getFirst().getPacket();
            if (packet instanceof CraftingDataPacket) {
                return this.recipeCompression;
            }
            if (packet instanceof ItemRegistryPacket) {
                return this.itemRegistryCompression;
            }
            if (packet instanceof BiomeDefinitionListPacket) {
                return this.biomeCompression;
            }
            if (packet instanceof CreativeContentPacket) {
                return this.creativeCompression;
            }
            if (packet instanceof PlayerListPacket && uncompressed != null) {
                final int bytes = uncompressed.readableBytes();
                if (bytes >= MIN_NATIVE_PLAYER_LIST_BYTES && bytes <= ProxyLink.MAX_UNCOMPRESSED_BATCH_BYTES) {
                    return NATIVE_DEFLATE;
                }
            }
        }
        for (var wrapper : packets) {
            if (wrapper.getPacket() instanceof LevelChunkPacket) {
                // Keep the original compression for large batches approaching the backend frame limit.
                return uncompressed != null && uncompressed.readableBytes() <= FAST_TERRAIN_MAX_BYTES
                    ? FAST_TERRAIN : NATIVE_DEFLATE;
            }
        }
        return this.defaultStrategy.getCompression(batch);
    }

    @Override
    public BatchCompression getCompression(CompressionAlgorithm algorithm) {
        return this.defaultStrategy.getCompression(algorithm);
    }

    @Override
    public BatchCompression getDefaultCompression() {
        return this.defaultStrategy.getDefaultCompression();
    }

    private static final class NativeDeflate extends ZlibCompression {
        private static final int MAX_CACHEABLE_BYTES = 2 * 1024 * 1024;
        private final int minCacheableBytes;
        // One immutable batch per packet type and protocol, shared by its event loops.
        private volatile EncodedBatch cached;

        private NativeDeflate(int minCacheableBytes) {
            super(Zlib.RAW);
            this.minCacheableBytes = minCacheableBytes;
        }

        private NativeDeflate(int minCacheableBytes, int level) {
            this(minCacheableBytes);
            this.setLevel(level);
        }

        @Override
        public ByteBuf encode(ChannelHandlerContext ctx, ByteBuf input) throws Exception {
            int rawSize = input.readableBytes();
            int level = this.getLevel();
            ByteBuffer raw = input.nioBuffer(input.readerIndex(), rawSize);
            boolean cacheable = rawSize >= this.minCacheableBytes && rawSize <= MAX_CACHEABLE_BYTES;
            if (cacheable) {
                EncodedBatch entry = this.cached;
                // Compare the bytes after serialization so plugin changes are reflected in the result.
                if (entry != null && entry.level() == level && raw.equals(ByteBuffer.wrap(entry.raw()))) {
                    return Unpooled.wrappedBuffer(entry.compressed()).asReadOnly();
                }
            }
            try (var compressor = new PNXLibDeflater(level)) {
                int bound = Math.toIntExact(compressor.getCompressBound(rawSize, CompressionType.DEFLATE));
                ByteBuf compressed = ctx.alloc().ioBuffer(bound, bound);
                try {
                    int written = compressor.compress(raw,
                        compressed.nioBuffer(0, bound), CompressionType.DEFLATE);
                    if (written > 0) {
                        compressed.writerIndex(written);
                        if (cacheable) {
                            this.cached = new EncodedBatch(level, ByteBufUtil.getBytes(input, input.readerIndex(), rawSize, true),
                                ByteBufUtil.getBytes(compressed, 0, written, true));
                        }
                        return compressed.retain();
                    }
                } finally {
                    compressed.release();
                }
            }
            return super.encode(ctx, input);
        }
    }

    private record EncodedBatch(int level, byte[] raw, byte[] compressed) {
    }
}
