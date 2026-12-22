package org.powernukkitx.network.process.handler;

import org.cloudburstmc.protocol.bedrock.packet.CommandRequestPacket;
import org.cloudburstmc.protocol.bedrock.packet.SettingsCommandPacket;
import org.powernukkitx.PlayerHandle;
import org.powernukkitx.Server;
import org.powernukkitx.network.process.PacketHandler;
import org.powernukkitx.network.process.PlayerSessionHolder;

/**
 * Commands the client runs from its settings screen. They follow the same path as a typed command:
 * same limit, same event for plugins.
 *
 * @author Kaooot
 */
public class SettingsCommandHandler implements PacketHandler<SettingsCommandPacket> {

    @Override
    public void handle(SettingsCommandPacket packet, PlayerSessionHolder holder, Server server) {
        final PlayerHandle playerHandle = holder.getPlayerHandle();
        final String command = packet.getCommand();
        if (playerHandle == null || command == null || command.isBlank()) {
            return;
        }
        CommandRequestHandler.run(playerHandle, command.charAt(0) == '/' ? command : "/" + command);
    }
}
