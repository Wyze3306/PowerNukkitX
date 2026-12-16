package org.powernukkitx.inventory;

import org.cloudburstmc.protocol.bedrock.data.payload.experiment.ExperimentToggle;
import org.powernukkitx.Player;
import org.powernukkitx.Server;
import org.powernukkitx.event.player.PlayerSwapOffhandEvent;
import org.powernukkitx.item.Item;

/**
 * The {@code offhand_parity} experiment of Bedrock (1.26.70+): any item can be held and used from the off-hand, and
 * the client swaps hands itself (key F). The client then says, for every use, which hand it used
 * ({@code HandSlot} of the item use transactions). Off: the hand is ignored, the way it always was.
 */
public final class OffhandParity {

    private static volatile Boolean enabled;

    private OffhandParity() {}

    /** Whether {@code gameplay.experiments} of {@code pnx.yml} turns on the off-hand experiment. */
    public static boolean enabled(Server server) {
        Boolean on = enabled;
        if (on == null) {
            on = false;
            for (ExperimentToggle toggle : server.getExperiments()) {
                if (toggle.isEnabled() && toggle.getName().toLowerCase(java.util.Locale.ROOT).contains("offhand")) {
                    on = true;
                    break;
                }
            }
            enabled = on;
        }
        return on;
    }

    /**
     * Swaps the held hotbar item and the off-hand item, once per tick at most: the client may say it twice for the
     * same key press (input flag and player action).
     */
    public static void swap(Player player) {
        if (!player.spawned || !player.isAlive() || player.isSpectator()) return;
        int tick = player.getServer().getTick();
        if (player.lastOffhandSwapTick == tick) return;
        player.lastOffhandSwapTick = tick;
        HumanInventory inventory = player.getInventory();
        HumanOffHandInventory offhand = player.getOffhandInventory();
        if (inventory == null || offhand == null) return;
        int slot = inventory.getHeldItemIndex();
        Item main = inventory.getItem(slot);
        Item off = offhand.getItem(0);
        PlayerSwapOffhandEvent event = new PlayerSwapOffhandEvent(player, main.clone(), off.clone());
        player.getServer().getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            inventory.sendSlot(slot, player);
            offhand.sendContents(player);
            return;
        }
        inventory.setItem(slot, off);
        offhand.setItem(0, main);
        inventory.sendSlot(slot, player);
        offhand.sendContents(player);
    }
}
