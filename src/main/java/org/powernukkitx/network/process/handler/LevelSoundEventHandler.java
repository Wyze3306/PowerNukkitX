package org.powernukkitx.network.process.handler;

import org.powernukkitx.math.Vector3;
import org.cloudburstmc.protocol.bedrock.data.SoundEvent;
import org.cloudburstmc.math.vector.Vector3f;
import java.util.Objects;
import org.powernukkitx.Player;
import org.powernukkitx.Server;
import org.powernukkitx.network.process.PacketHandler;
import org.powernukkitx.network.process.PlayerSessionHolder;
import org.cloudburstmc.protocol.bedrock.packet.LevelSoundEventPacket;

/**
 * @author Kaooot
 */
public class LevelSoundEventHandler implements PacketHandler<LevelSoundEventPacket> {
    private static final int MAX_IDENTIFIER_LENGTH = 64;
    private static final double MAX_DISTANCE = 16;

    @Override
    public void handle(LevelSoundEventPacket packet, PlayerSessionHolder holder, Server server) {
        final Player player = holder.getPlayer();
        if (!player.spawned || !player.isAlive() || player.isSpectator()) {
            return;
        }
        final SoundEvent soundEvent = packet.getSoundEvent();
        final String identifier = Objects.requireNonNullElse(packet.getActorIdentifier(), "");
        if (soundEvent == null || soundEvent == SoundEvent.UNDEFINED || identifier.length() > MAX_IDENTIFIER_LENGTH) {
            return;
        }

        // Every viewer receives this packet: only what the sender may decide is copied, so it cannot
        // be heard everywhere, come from far away or name another entity
        final LevelSoundEventPacket sound = new LevelSoundEventPacket();
        sound.setSoundEvent(soundEvent);
        sound.setPosition(nearPlayer(packet.getPosition(), player));
        sound.setData(packet.getData());
        sound.setActorIdentifier(identifier);
        sound.setBaby(packet.isBaby());
        sound.setGlobal(false);
        sound.setActorUniqueId(player.getId());
        player.level.addChunkPacket(player.getChunkX(), player.getChunkZ(), sound);
    }

    private static Vector3f nearPlayer(Vector3f position, Player player) {
        if (position != null) {
            final double distance = player.distanceSquared(new Vector3(position.getX(), position.getY(), position.getZ()));
            // Not true either when a coordinate is not a number
            if (distance <= MAX_DISTANCE * MAX_DISTANCE) {
                return position;
            }
        }
        return Vector3f.from(player.x, player.y, player.z);
    }
}