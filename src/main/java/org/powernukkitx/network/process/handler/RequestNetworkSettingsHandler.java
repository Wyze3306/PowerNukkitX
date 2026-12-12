package org.powernukkitx.network.process.handler;

import cn.powernukkitx.libdeflate.Libdeflate;
import org.powernukkitx.Server;
import org.powernukkitx.network.protocol.GameProtocol;
import org.powernukkitx.network.process.PacketHandler;
import org.powernukkitx.network.process.PlayerSessionHolder;
import org.powernukkitx.network.process.SessionState;
import org.powernukkitx.network.proxy.ProxyLink;
import org.powernukkitx.network.proxy.TransferCompressionStrategy;
import org.cloudburstmc.protocol.bedrock.BedrockServerSession;
import org.cloudburstmc.protocol.bedrock.data.DisconnectFailReason;
import org.cloudburstmc.protocol.bedrock.data.EncodingSettings;
import org.cloudburstmc.protocol.bedrock.data.PacketCompressionAlgorithm;
import org.cloudburstmc.protocol.bedrock.data.PlayStatus;
import org.cloudburstmc.protocol.bedrock.netty.initializer.BedrockChannelInitializer;
import org.cloudburstmc.protocol.bedrock.packet.NetworkSettingsPacket;
import org.cloudburstmc.protocol.bedrock.packet.RequestNetworkSettingsPacket;

import java.net.InetSocketAddress;

/**
 * @author Kaooot
 */
public class RequestNetworkSettingsHandler implements PacketHandler<RequestNetworkSettingsPacket> {

    @Override
    public void handle(RequestNetworkSettingsPacket packet, PlayerSessionHolder holder, Server server) {
        final int clientNetworkVersion = packet.getClientNetworkVersion();
        final GameProtocol protocol = GameProtocol.accepted(clientNetworkVersion,
            server.getSettings().networkSettings().multiVersion());
        final BedrockServerSession session = holder.getSession();

        if (protocol == null) {
            final boolean serverOutdated = clientNetworkVersion > GameProtocol.NATIVE.protocolVersion();
            holder.sendPlayStatus(
                    serverOutdated ?
                            PlayStatus.LOGIN_FAILED_SERVER_OLD : PlayStatus.LOGIN_FAILED_CLIENT_OLD
            );
            holder.disconnect(
                    serverOutdated ? DisconnectFailReason.OUTDATED_SERVER : DisconnectFailReason.OUTDATED_CLIENT
            );
            return;
        }

        if (!holder.getState().equals(SessionState.INITIAL)) {
            holder.disconnect(DisconnectFailReason.UNEXPECTED_PACKET);
            return;
        }

        if (this.addressBanCheck(server, session)) {
            return;
        }

        holder.setState(SessionState.REQUESTED_NETWORK_SETTINGS);

        // Before anything else is configured: switching the codec replaces the codec helper
        holder.setProtocol(protocol);
        if (session.getCodec() != protocol.codec()) {
            session.setCodec(protocol.codec());
        }

        final PacketCompressionAlgorithm algorithm = Server.getInstance().getSettings().networkSettings().snappy() ?
                PacketCompressionAlgorithm.SNAPPY : PacketCompressionAlgorithm.ZLIB;
        final NetworkSettingsPacket networkSettingsPacket = new NetworkSettingsPacket();
        networkSettingsPacket.setCompressionThreshold(1);
        networkSettingsPacket.setCompressionAlgorithm(algorithm);

        session.sendPacketImmediately(networkSettingsPacket);
        var peer = session.getPeer();
        ProxyLink proxy = ProxyLink.get(peer.getChannel());
        if (proxy != null && proxy.resumeProfile() != null && algorithm == PacketCompressionAlgorithm.ZLIB
            && Libdeflate.isAvailable()) {
            var strategy = BedrockChannelInitializer.getCompression(algorithm, peer.getRakVersion(), false);
            peer.setCompression(new TransferCompressionStrategy(strategy, protocol));
        } else {
            session.setCompression(algorithm);
        }

        if (server.getSettings().debugSettings().disableEncodingLimits()) {
            session.getPeer().getCodecHelper().setEncodingSettings(EncodingSettings.UNLIMITED);
        }

        holder.setState(SessionState.LOGIN);
    }

    private boolean addressBanCheck(Server server, BedrockServerSession session) {
        final String address = ((InetSocketAddress) session.getSocketAddress()).getAddress().getHostAddress();
        if (server.getIPBans().isBanned(address)) {
            final String reason = server.getIPBans().getEntires().get(address).getReason();
            session.close(!reason.isEmpty() ? "You are banned. Reason: " + reason : "You are banned");
            return true;
        }
        return false;
    }
}
