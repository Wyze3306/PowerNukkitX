package org.powernukkitx.network.process;

import io.netty.channel.embedded.EmbeddedChannel;
import lombok.extern.slf4j.Slf4j;
import org.cloudburstmc.protocol.bedrock.data.PacketCompressionAlgorithm;
import org.cloudburstmc.protocol.bedrock.netty.BedrockBatchWrapper;
import org.cloudburstmc.protocol.bedrock.netty.BedrockPacketWrapper;
import org.cloudburstmc.protocol.bedrock.netty.codec.packet.BedrockPacketCodec_v3;
import org.cloudburstmc.protocol.bedrock.netty.initializer.BedrockChannelInitializer;
import org.jetbrains.annotations.ApiStatus;
import org.powernukkitx.network.FlatBatchEncoder;
import org.powernukkitx.network.protocol.GameProtocol;
import org.powernukkitx.network.protocol.legacy.LegacyBlockDefinitionRegistry;
import org.powernukkitx.network.proxy.ProxyLink;
import org.powernukkitx.network.proxy.TransferCompressionStrategy;
import org.powernukkitx.registry.Registries;
import org.powernukkitx.utils.RuntimeBlockDefinitionRegistry;

import java.util.List;

/** Prepares the shared transfer compression entries before the proxy listener is bound. */
@ApiStatus.Internal
@Slf4j
public final class ProxyLoginWarmup {
    private ProxyLoginWarmup() {
    }

    /** Encodes the startup packets used by transfers, including the legacy protocol when enabled. */
    public static void prepare(boolean multiVersion) {
        for (var protocol : GameProtocol.all()) {
            if (!protocol.isNative() && !multiVersion) {
                continue;
            }
            try {
                prepare(protocol);
            } catch (Exception error) {
                log.warn("Unable to precompress proxy login packets for protocol {}", protocol.protocolVersion(), error);
            }
        }
    }

    private static void prepare(GameProtocol protocol) throws Exception {
        final var palette = PlayerSessionHolder.itemPalette(protocol, true);
        final var codec = new BedrockPacketCodec_v3();
        codec.setCodec(protocol.codec());
        codec.getHelper().setItemDefinitions(palette.registry());
        codec.getHelper().setBlockDefinitions(protocol.isNative()
            ? new RuntimeBlockDefinitionRegistry() : new LegacyBlockDefinitionRegistry());
        final var compression = new TransferCompressionStrategy(BedrockChannelInitializer.getCompression(
            PacketCompressionAlgorithm.ZLIB, protocol.codec().getRaknetProtocolVersion(), false), protocol);

        final var channel = new EmbeddedChannel(new FlatBatchEncoder(), codec);
        try {
            final var context = channel.pipeline().firstContext();
            // Use the outbound codecs so that the cache keys include the negotiated wire format.
            for (var packet : List.of(PlayerSessionHolder.itemRegistryPacket(palette),
                    Registries.BIOME.getBiomeDefinitionListPacket(),
                    Registries.CREATIVE.createCreativeContentPacket(), Registries.RECIPE.getCraftingPacket())) {
                channel.writeAndFlush(BedrockPacketWrapper.create(0, 0, 0, packet, null));
                final BedrockBatchWrapper batch = channel.readOutbound();
                if (batch == null) {
                    throw new IllegalStateException("Missing login batch for " + packet.getPacketType());
                }
                try {
                    final var raw = batch.getUncompressed();
                    if (raw.readableBytes() <= ProxyLink.MAX_UNCOMPRESSED_BATCH_BYTES) {
                        compression.getCompression(batch).encode(context, raw).release();
                    }
                } finally {
                    batch.release();
                }
            }
        } finally {
            channel.finishAndReleaseAll();
        }
    }
}
