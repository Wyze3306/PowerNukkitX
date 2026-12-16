package org.powernukkitx.inventory;

import org.cloudburstmc.protocol.bedrock.data.payload.experiment.ExperimentToggle;
import org.powernukkitx.Player;
import org.powernukkitx.Server;
import org.powernukkitx.block.Block;
import org.powernukkitx.block.BlockChiseledCopperBase;
import org.powernukkitx.block.BlockCopperBase;
import org.powernukkitx.block.BlockDirt;
import org.powernukkitx.block.BlockDirtWithRoots;
import org.powernukkitx.block.BlockDoubleSlabCopperBase;
import org.powernukkitx.block.BlockLog;
import org.powernukkitx.block.BlockMossBlock;
import org.powernukkitx.block.BlockMycelium;
import org.powernukkitx.block.BlockNetherrack;
import org.powernukkitx.block.BlockNylium;
import org.powernukkitx.block.BlockPumpkin;
import org.powernukkitx.block.BlockSlabCopperBase;
import org.powernukkitx.block.BlockSnow;
import org.powernukkitx.block.BlockStairsCopperBase;
import org.powernukkitx.block.BlockTnt;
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
     * Whether a click on {@code target} with a block in the off-hand would do something else than place it. Blocks
     * that only react to a tool, bone meal or flint (grass, dirt, snow, logs, TNT, copper, moss…) do nothing with a
     * plain block: the block is placed against them, as in vanilla. The others (frame, flower pot, composter,
     * containers, doors…) are not clicked from the off-hand: many of them write their result to the main hand.
     */
    public static boolean reactsToClick(Block target) {
        if (!target.canBeActivated()) return false;
        return !(target instanceof BlockDirt || target instanceof BlockDirtWithRoots || target instanceof BlockMycelium
            || target instanceof BlockNylium || target instanceof BlockNetherrack || target instanceof BlockMossBlock
            || target instanceof BlockLog || target instanceof BlockPumpkin || target instanceof BlockSnow
            || target instanceof BlockTnt || target instanceof BlockCopperBase || target instanceof BlockChiseledCopperBase
            || target instanceof BlockSlabCopperBase || target instanceof BlockStairsCopperBase
            || target instanceof BlockDoubleSlabCopperBase);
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
