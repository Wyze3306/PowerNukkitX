package org.powernukkitx.network;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import org.cloudburstmc.protocol.bedrock.netty.BedrockBatchWrapper;
import org.cloudburstmc.protocol.bedrock.netty.BedrockPacketWrapper;
import org.cloudburstmc.protocol.bedrock.netty.codec.packet.BedrockPacketCodec;
import org.cloudburstmc.protocol.bedrock.packet.PlayerListPacket;
import org.cloudburstmc.protocol.bedrock.data.payload.list.PlayerListEntry;
import org.cloudburstmc.protocol.common.util.VarInts;
import org.jetbrains.annotations.ApiStatus;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;

/**
 * Drop-in replacement for the protocol library's {@code BedrockBatchEncoder} that writes a batch
 * into one buffer instead of a composite of two buffers per packet.
 * <p>
 * The batch bytes are the same: every packet in queue order, each prefixed with its length as an
 * unsigned varint. What changes is the cost of building them. The composite took a fresh header
 * buffer for every packet and was copied into a contiguous buffer again by the compressor, which
 * needs one; here the packets are copied once, into a buffer sized up front.
 */
@ApiStatus.Internal
public final class FlatBatchEncoder extends ChannelOutboundHandlerAdapter {
    private static final int MAX_VARINT_BYTES = 5;

    private final Queue<BedrockPacketWrapper> messages = new ArrayDeque<>();
    private final int packetLimit;
    private final int byteLimit;
    private int pendingBytes;

    public FlatBatchEncoder() {
        this(Integer.MAX_VALUE, Integer.MAX_VALUE);
    }

    FlatBatchEncoder(int packetLimit, int byteLimit) {
        this.packetLimit = packetLimit;
        this.byteLimit = byteLimit;
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
        if (!(msg instanceof BedrockPacketWrapper wrapper)) {
            super.write(ctx, msg, promise);
            return;
        }
        final ByteBuf packet = wrapper.getPacketBuffer();
        final int framedBytes = MAX_VARINT_BYTES + (packet != null ? packet.readableBytes() : 0);
        if (framedBytes > this.byteLimit && wrapper.getPacket() instanceof PlayerListPacket list
            && list.getEntries().size() > 1) {
            try {
                BedrockPacketCodec codec = ctx.pipeline().get(BedrockPacketCodec.class);
                this.splitPlayerList(ctx, codec, wrapper, list.getEntries());
            } finally {
                wrapper.release();
            }
        } else {
            this.enqueue(ctx, wrapper, framedBytes);
        }
        promise.trySuccess();
    }

    private void enqueue(ChannelHandlerContext ctx, BedrockPacketWrapper wrapper, int framedBytes) {
        if (!this.messages.isEmpty() && framedBytes > this.byteLimit - this.pendingBytes) {
            try {
                this.writeBatch(ctx);
            } catch (Throwable failure) {
                wrapper.release();
                throw failure;
            }
        }
        this.messages.add(wrapper);
        this.pendingBytes += framedBytes;
        if (this.messages.size() == this.packetLimit || this.pendingBytes >= this.byteLimit) {
            this.writeBatch(ctx);
        }
    }

    private void splitPlayerList(ChannelHandlerContext ctx, BedrockPacketCodec codec,
                                 BedrockPacketWrapper original, List<PlayerListEntry> entries) throws Exception {
        int middle = entries.size() / 2;
        this.enqueuePlayerList(ctx, codec, original, entries.subList(0, middle));
        this.enqueuePlayerList(ctx, codec, original, entries.subList(middle, entries.size()));
    }

    private void enqueuePlayerList(ChannelHandlerContext ctx, BedrockPacketCodec codec,
                                   BedrockPacketWrapper original, List<PlayerListEntry> entries) throws Exception {
        // The original packet has passed plugin hooks. Encode its entries with the negotiated codec.
        PlayerListPacket list = new PlayerListPacket();
        list.getEntries().addAll(entries);
        BedrockPacketWrapper part = BedrockPacketWrapper.create(original.getPacketId(), original.getSenderSubClientId(),
            original.getTargetSubClientId(), list, null);
        try {
            original.getFlags().forEach(part::setFlag);
            ByteBuf encoded = ctx.alloc().ioBuffer();
            part.setPacketBuffer(encoded);
            codec.encodeHeader(encoded, part);
            codec.getCodec().tryEncode(codec.getHelper(), encoded, list);
            int framedBytes = MAX_VARINT_BYTES + encoded.readableBytes();
            if (framedBytes <= this.byteLimit || entries.size() == 1) {
                this.enqueue(ctx, part.retain(), framedBytes);
                return;
            }
        } finally {
            part.release();
        }
        this.splitPlayerList(ctx, codec, original, entries);
    }

    @Override
    public void flush(ChannelHandlerContext ctx) throws Exception {
        if (!this.messages.isEmpty()) {
            this.writeBatch(ctx);
        }
        super.flush(ctx);
    }

    private void writeBatch(ChannelHandlerContext ctx) {
        final ByteBuf buf = ctx.alloc().ioBuffer(this.pendingBytes);
        this.pendingBytes = 0;
        final BedrockBatchWrapper batch = BedrockBatchWrapper.newInstance();
        try {
            BedrockPacketWrapper packet;
            while ((packet = this.messages.poll()) != null) {
                try {
                    final ByteBuf message = packet.getPacketBuffer();
                    if (message == null) {
                        throw new IllegalArgumentException("BedrockPacket is not encoded");
                    }
                    VarInts.writeUnsignedInt(buf, message.readableBytes());
                    buf.writeBytes(message, message.readerIndex(), message.readableBytes());
                    batch.addPacket(packet.retain());
                } finally {
                    packet.release();
                }
            }

            batch.setUncompressed(buf.retain());
            ctx.write(batch.retain());
        } finally {
            buf.release();
            batch.release();
        }
    }

    @Override
    public void handlerRemoved(ChannelHandlerContext ctx) throws Exception {
        BedrockPacketWrapper message;
        while ((message = this.messages.poll()) != null) {
            message.release();
        }
        this.pendingBytes = 0;
        super.handlerRemoved(ctx);
    }
}
