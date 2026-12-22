package org.powernukkitx.network.proxy;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.LengthFieldBasedFrameDecoder;
import io.netty.handler.codec.LengthFieldPrepender;
import io.netty.handler.codec.MessageToMessageEncoder;
import io.netty.util.AttributeKey;
import io.netty.util.ReferenceCountUtil;
import org.cloudburstmc.protocol.bedrock.netty.BedrockBatchWrapper;
import org.cloudburstmc.protocol.bedrock.netty.BedrockPacketWrapper;
import org.cloudburstmc.protocol.bedrock.netty.codec.packet.BedrockPacketCodec;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacketType;
import org.cloudburstmc.protocol.bedrock.packet.LevelChunkPacket;
import org.cloudburstmc.protocol.bedrock.packet.StartGamePacket;
import org.cloudburstmc.protocol.bedrock.util.ChainValidationResult;
import org.jose4j.jwt.JwtClaims;
import org.jose4j.jwt.consumer.JwtContext;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.powernukkitx.Player;
import org.powernukkitx.registry.Registries;
import org.powernukkitx.resourcepacks.ResourcePack;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class ProxyLink extends ChannelInboundHandlerAdapter {
    /** Maximum packet count accepted by the proxy's Bedrock batch decoder. */
    public static final int MAX_BATCH_PACKETS = 4096;
    /** Leaves room for DEFLATE or Snappy overhead within NetherNet's 255 segments of 10,000 bytes. */
    public static final int MAX_UNCOMPRESSED_BATCH_BYTES = 2 * 1024 * 1024;
    private static final AttributeKey<ProxyLink> KEY = AttributeKey.valueOf("pnx.linesiaProxy");
    private static final int CHALLENGE = 1;
    private static final int PROOF = 2;
    private static final int ADMIT = 3;
    private static final int BATCH = 4;
    private static final int RELEASE = 5;
    private static final int RELEASED = 6;
    private static final int PING = 7;
    private static final int WORLD = 8;
    private static final int INSPECT = 9;
    private static final int PROFILE = 10;
    private static final int PACK_FILES = 11;
    private static final int RESUME_WORLD = 12;
    private static final int COMPACT_WORLD_REQUEST = Integer.MIN_VALUE;
    private static final int MAX_PROFILE = 512;
    private static final EnumSet<BedrockPacketType> CONTROL_PACKETS = EnumSet.of(
        BedrockPacketType.NETWORK_SETTINGS, BedrockPacketType.PLAY_STATUS, BedrockPacketType.DISCONNECT,
        BedrockPacketType.RESOURCE_PACKS_INFO, BedrockPacketType.RESOURCE_PACK_STACK,
        BedrockPacketType.START_GAME, BedrockPacketType.ITEM_REGISTRY, BedrockPacketType.TRANSFER,
        BedrockPacketType.CHANGE_DIMENSION, BedrockPacketType.SET_DISPLAY_OBJECTIVE,
        BedrockPacketType.REMOVE_OBJECTIVE, BedrockPacketType.BOSS_EVENT, BedrockPacketType.MOB_EFFECT
    );
    private static final long MIN_ENTITY_ID = 1L << 51;
    private static final long MAX_ENTITY_ID = (1L << 52) - 1;
    private static final int MAX_FRAME = 8 * 1024 * 1024 + 1;
    private static final SecureRandom RANDOM = new SecureRandom();
    private final ChannelHandler bedrock;
    private final ProxyBlockPalette blockPalette;
    private final byte[] key;
    private final ThreadPoolExecutor transferValidation;
    private final byte[] serverNonce = new byte[32];
    private byte[] proxyNonce;
    private InetSocketAddress address;
    private byte[] publicKey;
    private String xuid;
    private ChainValidationResult.IdentityClaims resumeProfile;
    private boolean saved;
    private long entityId;
    private volatile long ping;
    private volatile boolean releasing;
    private volatile Player player;
    private volatile TransferTerrain transferTerrain;
    private volatile long transferLoginFinishedNanos;

    private static final class TransferTerrain {
        private static final int ALL_NEIGHBORS = (1 << 9) - 1;
        private static final long PRIORITY_NANOS = TimeUnit.SECONDS.toNanos(2);
        private final int levelId;
        private final int dimension;
        private final int chunkX;
        private final int chunkZ;
        private volatile int published;

        private TransferTerrain(Player player) {
            this.levelId = player.getLevel().getId();
            this.dimension = player.getLevel().getDimension();
            this.chunkX = player.getChunkX();
            this.chunkZ = player.getChunkZ();
        }

        private boolean matchesLanding(Player player) {
            return player.getLevel().getId() == this.levelId
                && player.getChunkX() == this.chunkX && player.getChunkZ() == this.chunkZ;
        }

        private void record(LevelChunkPacket chunk) {
            int x = chunk.getChunkX() - this.chunkX + 1;
            int z = chunk.getChunkZ() - this.chunkZ + 1;
            if (x >= 0 && x < 3 && z >= 0 && z < 3 && chunk.getDimension().getValue() == this.dimension) {
                this.published |= 1 << (x * 3 + z);
            }
        }
    }

    private ProxyLink(ChannelHandler bedrock, byte[] key, ThreadPoolExecutor transferValidation,
                      ProxyBlockPalette blockPalette) {
        this.blockPalette = blockPalette;
        this.bedrock = bedrock;
        this.key = key;
        this.transferValidation = transferValidation;
    }

    /** Binds the authenticated backend listener to IPv4 loopback on the requested port. */
    public static Channel bind(EventLoopGroup group, ChannelHandler bedrock, int port, byte[] key) {
        var blockPalette = new ProxyBlockPalette(Registries.BLOCK.getDataDrivenProperties(),
            Registries.BLOCK.getCustomBlockDefinitionList());
        AtomicInteger connections = new AtomicInteger();
        int workers = Math.clamp(Runtime.getRuntime().availableProcessors() / 2, 1, 4);
        var transferValidation = new ThreadPoolExecutor(workers, workers, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(32), task -> {
                Thread thread = new Thread(task, "Proxy Login Worker");
                thread.setDaemon(true);
                return thread;
            });
        transferValidation.allowCoreThreadTimeOut(true);

        Channel listener = new ServerBootstrap().group(group).channel(NioServerSocketChannel.class)
            .childOption(ChannelOption.TCP_NODELAY, true)
            .childHandler(new ChannelInitializer<>() {
                @Override
                protected void initChannel(Channel channel) {
                    channel.closeFuture().addListener(future -> connections.decrementAndGet());
                    if (connections.incrementAndGet() > 2048) {
                        channel.close();
                        return;
                    }
                    ProxyLink link = new ProxyLink(bedrock, key, transferValidation, blockPalette);
                    channel.pipeline()
                        .addLast(new LengthFieldBasedFrameDecoder(MAX_FRAME + 4, 0, 4, 0, 4))
                        .addLast(new LengthFieldPrepender(4))
                        .addLast("linesia-proxy", link);
                }
            }).bind(new InetSocketAddress("127.0.0.1", port)).syncUninterruptibly().channel();
        listener.closeFuture().addListener(future -> transferValidation.shutdown());
        return listener;
    }

    /** Returns the authenticated link associated with a backend channel, if present. */
    public static @Nullable ProxyLink get(Channel channel) {
        return channel.attr(KEY).get();
    }

    /** Returns the address from the validated admission message. */
    public InetSocketAddress address() {
        return this.address;
    }

    /** Returns the ID reserved for the player by the proxy. */
    public long entityId() {
        return this.entityId;
    }

    /** Returns the most recently reported client RTT in milliseconds, or -1. */
    public long ping() {
        return this.ping;
    }

    /** Checks whether the signed game identity agrees with the authenticated NetherNet admission. */
    public boolean matches(String xuid, byte[] encodedKey) {
        return this.xuid.equals(xuid) && MessageDigest.isEqual(this.publicKey, encodedKey);
    }

    /** Returns the client key carried by the authenticated NetherNet admission. */
    public PublicKey clientKey() throws GeneralSecurityException {
        return KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(this.publicKey));
    }

    /** Returns the previously validated game identity when this admission is a handoff. */
    public @Nullable ChainValidationResult.IdentityClaims resumeProfile() {
        return this.resumeProfile;
    }

    /**
     * Schedules the client JWT validation for a transfer independently of world computation.
     *
     * @param validation the validation that reports its result on the session event loop
     * @return whether the dedicated executor accepted the work. Initial logins and overflow can use
     *         the normal compute pool.
     */
    @ApiStatus.Internal
    public boolean submitTransferValidation(@NotNull Runnable validation) {
        if (this.resumeProfile == null) {
            return false;
        }
        try {
            this.transferValidation.execute(validation);
            return true;
        } catch (RejectedExecutionException ignored) {
            return false;
        }
    }

    /** Lets the proxy carry the validated game identity to the next backend. */
    public void sendProfile(Channel channel, ChainValidationResult.IdentityClaims claims) {
        if (this.resumeProfile != null) {
            return;
        }
        var identity = claims.extraData;
        ByteBuf frame = channel.alloc().buffer(128, MAX_PROFILE + 1);
        frame.writeByte(PROFILE);
        frame.writeLong(identity.identity.getMostSignificantBits());
        frame.writeLong(identity.identity.getLeastSignificantBits());
        writeText(frame, identity.displayName);
        writeText(frame, identity.titleId);
        writeText(frame, identity.minecraftId);
        channel.pipeline().context(this).writeAndFlush(frame);
    }

    private static void writeText(ByteBuf frame, @Nullable String value) {
        byte[] text = value == null ? new byte[0] : value.getBytes(StandardCharsets.UTF_8);
        frame.writeShort(text.length).writeBytes(text);
    }

    private static String readText(ByteBuf data) {
        return data.readCharSequence(data.readUnsignedShort(), StandardCharsets.UTF_8).toString();
    }

    private ChainValidationResult.IdentityClaims readProfile(ByteBuf data) {
        UUID uuid = new UUID(data.readLong(), data.readLong());
        String name = readText(data);
        String titleId = readText(data);
        String minecraftId = readText(data);
        if (data.isReadable()) {
            throw new IllegalArgumentException("Unexpected bytes in the transferred profile");
        }
        String publicKey = Base64.getEncoder().encodeToString(this.publicKey);
        if (!minecraftId.isEmpty()) {
            JwtClaims claims = new JwtClaims();
            claims.setStringClaim("cpk", publicKey);
            claims.setStringClaim("xid", this.xuid);
            claims.setStringClaim("xname", name);
            claims.setStringClaim("mid", minecraftId);
            return new ChainValidationResult(true, new JwtContext(null, claims, List.of())).identityClaims();
        }
        Map<String, Object> extra = new HashMap<>(Map.of("identity", uuid.toString(), "displayName", name, "XUID", this.xuid));
        if (!titleId.isEmpty()) {
            extra.put("titleId", titleId);
        }
        return new ChainValidationResult(true, Map.of("identityPublicKey", publicKey, "extraData", extra)).identityClaims();
    }

    /** Records the player that can be released through the backend link. */
    public void setPlayer(Player player) {
        this.player = player;
    }

    /** Returns whether the player is leaving through a proxy handoff. */
    public boolean isReleasing() {
        return this.releasing;
    }

    /** Marks this handoff's synchronous player data write as successful. */
    public void markSaved() {
        this.saved = true;
    }

    /** Runs the final save and reports whether it committed. */
    public boolean saveForRelease(Runnable save) {
        // A quit listener may have saved already while the player was still being torn down.
        this.saved = false;
        save.run();
        return this.saved;
    }

    /** Acknowledges teardown following a successful save, then closes the backend link. */
    public void finishRelease(Channel channel, boolean savedAndClosed) {
        ChannelHandlerContext ctx = channel.pipeline().context(this);
        if (savedAndClosed && ctx != null) {
            ctx.writeAndFlush(ctx.alloc().buffer(1).writeByte(RELEASED)).addListener(future -> channel.close());
        } else {
            channel.close();
        }
    }

    @Override
    public void channelActive(ChannelHandlerContext ctx) {
        var deadline = ctx.executor().schedule(() -> {
            if (this.address == null) {
                ctx.close();
            }
        }, 3, TimeUnit.SECONDS);
        ctx.channel().closeFuture().addListener(future -> deadline.cancel(false));
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object message) throws Exception {
        ByteBuf data = (ByteBuf) message;
        try {
            int type = data.readUnsignedByte();
            if (this.address == null) {
                this.authenticate(ctx, type, data);
                return;
            }
            if (type == BATCH && !this.releasing && data.isReadable()) {
                ctx.fireChannelRead(data.retainedSlice());
            } else if (type == PING && data.readableBytes() == 4) {
                int value = data.readInt();
                if (value == COMPACT_WORLD_REQUEST && this.resumeProfile != null && this.player == null) {
                    if (ctx.pipeline().get(CompactWorldEncoder.class) == null) {
                        ctx.pipeline().addAfter(BedrockPacketCodec.NAME, null, new CompactWorldEncoder());
                    }
                } else {
                    this.ping = Math.max(-1, value);
                }
            } else if (type == RELEASE && !this.releasing && !data.isReadable() && this.player != null) {
                this.releasing = true;
                this.player.requestProxyTransferClose();
            } else {
                ctx.close();
            }
        } finally {
            ReferenceCountUtil.release(data);
        }
    }

    /** Returns whether the destination has queued the complete 3-by-3 area around the landing chunk. */
    public boolean transferTerrainReady(Player player) {
        TransferTerrain terrain = this.transferTerrain;
        return terrain != null && terrain.published == TransferTerrain.ALL_NEIGHBORS && terrain.matchesLanding(player);
    }

    /** Starts the post-login terrain priority window once the initial packets have been sent. */
    public void finishTransferLogin() {
        this.transferLoginFinishedNanos = System.nanoTime();
    }

    /** Prioritizes landing chunks during login and for a bounded period afterward. */
    public boolean prioritizeTransferTerrain(Player player) {
        if (this.resumeProfile == null) {
            return false;
        }
        TransferTerrain terrain = this.transferTerrain;
        long loginFinished = this.transferLoginFinishedNanos;
        return (terrain == null || terrain.matchesLanding(player))
            && (loginFinished == 0 || System.nanoTime() - loginFinished < TransferTerrain.PRIORITY_NANOS);
    }

    /** Adds the proxy frame type without changing the Bedrock batch bytes. */
    public ByteBuf frameBatch(ChannelHandlerContext ctx, BedrockBatchWrapper batch) {
        final ByteBuf bytes = batch.getCompressed();
        if (bytes.readableBytes() >= MAX_FRAME) {
            throw new IllegalArgumentException("Bedrock batch exceeds the proxy frame limit");
        }
        boolean inspect = batch.getPackets().isEmpty();
        TransferTerrain terrain = this.transferTerrain;
        for (BedrockPacketWrapper wrapper : batch.getPackets()) {
            var packet = wrapper.getPacket();
            inspect |= packet == null || CONTROL_PACKETS.contains(packet.getPacketType());
            if (packet instanceof StartGamePacket start) {
                ctx.pipeline().context(this).writeAndFlush(this.worldFrame(ctx.channel(), start, false));
            }
            // Count only chunks that reached the outbound codec, after packet events.
            if (terrain != null && terrain.published != TransferTerrain.ALL_NEIGHBORS && packet instanceof LevelChunkPacket chunk) {
                terrain.record(chunk);
            }
        }
        return ctx.alloc().compositeBuffer(2).addComponents(true,
            ctx.alloc().buffer(1).writeByte(inspect ? INSPECT : BATCH), bytes.retainedSlice());
    }

    /** Sends the fingerprint of the local pack archives in stack order. */
    public void sendPackFiles(Channel channel, ResourcePack[] packs) {
        final MessageDigest digest = sha256();
        for (ResourcePack pack : packs) {
            byte[] hash = pack.getSha256();
            digest.update((byte) hash.length);
            digest.update(hash);
        }
        channel.pipeline().context(this).writeAndFlush(channel.alloc().buffer(33)
            .writeByte(PACK_FILES).writeBytes(digest.digest()));
    }

    private final class CompactWorldEncoder extends MessageToMessageEncoder<BedrockPacketWrapper> {
        @Override
        public boolean acceptOutboundMessage(Object message) {
            return message instanceof BedrockPacketWrapper wrapper && wrapper.getPacket() instanceof StartGamePacket;
        }

        @Override
        protected void encode(ChannelHandlerContext ctx, BedrockPacketWrapper wrapper, List<Object> out) {
            // The player has already run PacketSendEvent. Fingerprint the definitions and IDs
            // that the backend would have advertised in its first StartGame packet.
            out.add(ProxyLink.this.worldFrame(ctx.channel(), (StartGamePacket) wrapper.getPacket(), true));
            ctx.pipeline().remove(this);
        }
    }

    /** Appends current custom blocks in registry order before the packet send event. */
    @ApiStatus.Internal
    public void appendCustomBlocks(@NotNull StartGamePacket packet) {
        this.blockPalette.appendCustom(packet.getBlockProperties(), Registries.BLOCK.getCustomBlockDefinitionList());
    }

    private ByteBuf worldFrame(Channel channel, StartGamePacket packet, boolean compact) {
        if (this.resumeProfile != null && this.player != null) {
            this.transferTerrain = new TransferTerrain(this.player);
        }
        byte[] fingerprint;
        try {
            fingerprint = this.blockPalette.fingerprint(packet.getBlockProperties());
        } catch (IOException e) {
            channel.close();
            throw new IllegalStateException("Cannot fingerprint the block registry", e);
        }
        var spawn = packet.getPosition();
        ByteBuf frame = channel.alloc().buffer(compact ? 62 : 46).writeByte(compact ? RESUME_WORLD : WORLD);
        if (compact) {
            frame.writeLong(packet.getEntityID()).writeLong(packet.getRuntimeID());
        }
        return frame.writeByte(packet.getSettings().getSpawnSettings().getDimension().getValue())
            .writeFloatLE(spawn.getX()).writeFloatLE(spawn.getY()).writeFloatLE(spawn.getZ())
            .writeBytes(fingerprint);
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        ctx.close();
    }

    private void authenticate(ChannelHandlerContext ctx, int type, ByteBuf data) throws Exception {
        if (this.proxyNonce == null && type == CHALLENGE && data.readableBytes() == 32) {
            this.proxyNonce = new byte[32];
            data.readBytes(this.proxyNonce);
            RANDOM.nextBytes(this.serverNonce);
            ctx.writeAndFlush(ctx.alloc().buffer(65).writeByte(PROOF).writeBytes(this.serverNonce)
                .writeBytes(this.sign("backend", new byte[0])));
            return;
        }
        if (this.proxyNonce == null || type != ADMIT || data.readableBytes() < 32 || data.readableBytes() > 256 + MAX_PROFILE) {
            ctx.close();
            return;
        }
        byte[] tag = new byte[32];
        data.readBytes(tag);
        byte[] payload = new byte[data.readableBytes()];
        data.getBytes(data.readerIndex(), payload);
        if (!MessageDigest.isEqual(tag, this.sign("proxy", payload)) || data.readUnsignedByte() != 1) {
            ctx.close();
            return;
        }
        this.entityId = data.readLong();
        this.ping = data.readInt();
        int port = data.readUnsignedShort();
        int ipSize = data.readUnsignedByte();
        if (this.entityId < MIN_ENTITY_ID || this.entityId > MAX_ENTITY_ID || ipSize != 4 && ipSize != 16) {
            ctx.close();
            return;
        }
        byte[] ip = new byte[ipSize];
        data.readBytes(ip);
        int xuidSize = data.readUnsignedByte();
        if (xuidSize == 0 || xuidSize > 20 || data.readableBytes() < xuidSize + 120
            || data.readableBytes() > xuidSize + 120 + MAX_PROFILE) {
            ctx.close();
            return;
        }
        this.xuid = data.readCharSequence(xuidSize, StandardCharsets.US_ASCII).toString();
        if (Long.parseUnsignedLong(this.xuid) == 0) {
            ctx.close();
            return;
        }
        this.publicKey = new byte[120];
        data.readBytes(this.publicKey);
        if (data.isReadable()) {
            this.resumeProfile = this.readProfile(data);
        }
        this.address = new InetSocketAddress(InetAddress.getByAddress(ip), port);
        ctx.channel().attr(KEY).set(this);
        ctx.pipeline().addLast(this.bedrock);
        ctx.fireChannelActive();
    }

    static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    private byte[] sign(String role, byte[] payload) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(this.key, "HmacSHA256"));
        mac.update(("LinesiaProxy/1 " + role + "\0").getBytes(StandardCharsets.US_ASCII));
        mac.update(this.proxyNonce);
        mac.update(this.serverNonce);
        return mac.doFinal(payload);
    }
}
