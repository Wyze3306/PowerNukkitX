package org.powernukkitx.event.player;

import org.powernukkitx.Player;
import org.powernukkitx.event.Cancellable;
import org.powernukkitx.event.HandlerList;
import org.powernukkitx.item.Item;

/**
 * The player asked to swap the item of the held hotbar slot with the off-hand item (key F, the left face button of a
 * controller, the Shield button of touch). Only sent when the server turns on the {@code offhand_parity} experiment.
 * Cancelled: both slots are sent back to the player as they are.
 */
public class PlayerSwapOffhandEvent extends PlayerEvent implements Cancellable {

    private static final HandlerList handlers = new HandlerList();

    public static HandlerList getHandlers() {
        return handlers;
    }

    private final Item mainHandItem;
    private final Item offhandItem;

    public PlayerSwapOffhandEvent(Player player, Item mainHandItem, Item offhandItem) {
        this.player = player;
        this.mainHandItem = mainHandItem;
        this.offhandItem = offhandItem;
    }

    /** The item that goes to the off-hand. */
    public Item getMainHandItem() {
        return mainHandItem;
    }

    /** The item that goes to the held hotbar slot. */
    public Item getOffhandItem() {
        return offhandItem;
    }
}
