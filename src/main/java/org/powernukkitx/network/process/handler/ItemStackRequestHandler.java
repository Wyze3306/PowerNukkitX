package org.powernukkitx.network.process.handler;

import org.cloudburstmc.protocol.bedrock.data.payload.inventory.net.ItemStackRequestId;
import org.powernukkitx.Player;
import org.powernukkitx.PlayerHandle;
import org.powernukkitx.Server;
import org.powernukkitx.event.inventory.ItemStackRequestActionEvent;
import org.powernukkitx.event.player.PlayerTransferItemEvent;
import org.powernukkitx.inventory.Inventory;
import org.powernukkitx.inventory.VirtualInventory;
import org.powernukkitx.inventory.fake.FakeInventory;
import org.powernukkitx.inventory.request.*;
import org.powernukkitx.item.Item;
import org.powernukkitx.network.process.PacketHandler;
import org.powernukkitx.network.process.PlayerSessionHolder;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import lombok.extern.slf4j.Slf4j;
import org.cloudburstmc.protocol.bedrock.data.inventory.ContainerEnumName;
import org.cloudburstmc.protocol.bedrock.data.inventory.itemstack.request.ItemStackRequestSlotInfo;
import org.cloudburstmc.protocol.bedrock.data.inventory.itemstack.request.action.DropAction;
import org.cloudburstmc.protocol.bedrock.data.inventory.itemstack.request.action.ItemStackRequestAction;
import org.cloudburstmc.protocol.bedrock.data.inventory.itemstack.request.action.ItemStackRequestActionType;
import org.cloudburstmc.protocol.bedrock.data.inventory.itemstack.request.action.SwapAction;
import org.cloudburstmc.protocol.bedrock.data.inventory.itemstack.request.action.TransferItemStackRequestAction;
import org.cloudburstmc.protocol.bedrock.data.inventory.itemstack.response.ItemStackNetResult;
import org.cloudburstmc.protocol.bedrock.data.inventory.itemstack.response.ItemStackResponseContainerInfo;
import org.cloudburstmc.protocol.bedrock.data.inventory.itemstack.response.ItemStackResponseInfo;
import org.cloudburstmc.protocol.bedrock.data.inventory.itemstack.response.ItemStackResponseSlotInfo;
import org.cloudburstmc.protocol.bedrock.packet.ItemStackRequestPacket;
import org.cloudburstmc.protocol.bedrock.packet.ItemStackResponsePacket;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * @author Kaooot
 */
@Slf4j
public class ItemStackRequestHandler implements PacketHandler<ItemStackRequestPacket> {

    /**
     * Actions handled in one request. The longest a client sends is a recipe-book craft, which lists
     * one consume per ingredient stack and one place per result stack.
     */
    static final int MAX_ACTIONS_PER_REQUEST = 256;

    static final EnumMap<ItemStackRequestActionType, ItemStackRequestActionProcessor<?>> PROCESSORS = new EnumMap<>(ItemStackRequestActionType.class);

    static {
        PROCESSORS.put(ItemStackRequestActionType.CONSUME, new ConsumeActionProcessor());
        PROCESSORS.put(ItemStackRequestActionType.CRAFT_CREATIVE, new CraftCreativeActionProcessor());
        PROCESSORS.put(ItemStackRequestActionType.CRAFT_RECIPE, new CraftRecipeActionProcessor());
        PROCESSORS.put(ItemStackRequestActionType.CRAFT_RESULTS, new CraftResultDeprecatedActionProcessor());
        PROCESSORS.put(ItemStackRequestActionType.CRAFT_RECIPE_AUTO, new CraftRecipeAutoProcessor());
        PROCESSORS.put(ItemStackRequestActionType.CREATE, new CreateActionProcessor());
        PROCESSORS.put(ItemStackRequestActionType.DESTROY, new DestroyActionProcessor());
        PROCESSORS.put(ItemStackRequestActionType.DROP, new DropActionProcessor());
        PROCESSORS.put(ItemStackRequestActionType.PLACE, new PlaceActionProcessor());
        PROCESSORS.put(ItemStackRequestActionType.SWAP, new SwapActionProcessor());
        PROCESSORS.put(ItemStackRequestActionType.TAKE, new TakeActionProcessor());
        PROCESSORS.put(ItemStackRequestActionType.CRAFT_RECIPE_OPTIONAL, new CraftRecipeOptionalProcessor());
        PROCESSORS.put(ItemStackRequestActionType.CRAFT_REPAIR_AND_DISENCHANT, new CraftGrindstoneActionProcessor());
        PROCESSORS.put(ItemStackRequestActionType.SCREEN_HUD_MINE_BLOCK, new MineBlockActionProcessor());
        PROCESSORS.put(ItemStackRequestActionType.CRAFT_LOOM, new CraftLoomActionProcessor());
        PROCESSORS.put(ItemStackRequestActionType.SCREEN_BEACON_PAYMENT, new BeaconPaymentActionProcessor());
    }

    @Override
    public void handle(ItemStackRequestPacket packet, PlayerSessionHolder holder, Server server) {
        final PlayerHandle playerHandle = holder.getPlayerHandle();
        Player player = playerHandle.player;

        if (!player.spawned || !player.isAlive()) {
            log.debug("Player {} tried to send an item stack request while not spawned or dead", playerHandle.getUsername());
            return;
        }

        if (packet.getRequests().size() > 128) {
            log.debug("Player {} sent too many item stack requests ({})", playerHandle.getUsername(), packet.getRequests().size());
            return;
        }

        handleRequests(packet, player);
    }

    private void handleRequests(ItemStackRequestPacket packet, Player player) {
        List<ItemStackResponseInfo> responses = new ObjectArrayList<>();

        for (var request : packet.getRequests()) {
            ItemStackRequestAction[] actions = request.getActions();
            ItemStackRequestContext context = new ItemStackRequestContext(request);
            ItemStackResponseInfo itemStackResponse = new ItemStackResponseInfo(ItemStackNetResult.SUCCESS, new ItemStackRequestId(request.getClientRequestId()), new ObjectArrayList<>());
            Map<ContainerEnumName, ItemStackResponseContainerInfo> responseContainerMap = new LinkedHashMap<>();
            Set<Inventory> affectedInventories = new LinkedHashSet<>();

            boolean failed = false;
            boolean desynced = false;
            boolean refused = false;
            if (actions.length > MAX_ACTIONS_PER_REQUEST) {
                log.debug("Player {} sent an item stack request with {} actions", player.getName(), actions.length);
                responses.add(new ItemStackResponseInfo(ItemStackNetResult.ERROR, new ItemStackRequestId(request.getClientRequestId()), new ObjectArrayList<>()));
                continue;
            }
            try {
                for (int index = 0; index < actions.length; index++) {
                    ItemStackRequestAction action = actions[index];
                    context.setCurrentActionIndex(index);

                    ItemStackRequestActionProcessor<ItemStackRequestAction> processor = (ItemStackRequestActionProcessor<ItemStackRequestAction>) PROCESSORS.get(action.getType());

                    if (processor == null) {
                        log.debug("Unhandled inventory action type {}", action.getType());
                        continue;
                    }

                    affectedInventories.addAll(resolveAffectedInventories(player, action));

                    ItemStackRequestActionEvent event = new ItemStackRequestActionEvent(player, action, context);
                    TransferItemEventCaller.call(event);
                    Server.getInstance().getPluginManager().callEvent(event);

                    Optional<Inventory> topWindow = player.getTopWindow();
                    if (topWindow.isPresent() && topWindow.get() instanceof FakeInventory fakeInventory) {
                        fakeInventory.handle(event);
                    } else if (topWindow.isPresent() && topWindow.get() instanceof VirtualInventory virtualInventory) {
                        try {
                            virtualInventory.handle(event);
                        } catch (IllegalArgumentException e) {
                            log.debug("Rejected item stack request action {} from {}", action.getType(), player.getName(), e);
                            event.setCancelled(true);
                        }
                    }

                    ActionResponse response;
                    boolean refusedByPlugin = true;
                    if (event.getResponse() != null) {
                        response = event.getResponse();
                    } else if (event.isCancelled()) {
                        response = context.error();
                    } else {
                        refusedByPlugin = false;
                        response = processor.handle(action, player, context);
                    }

                    if (response != null) {
                        if (!response.ok()) {
                            responses.add(new ItemStackResponseInfo(ItemStackNetResult.ERROR, new ItemStackRequestId(request.getClientRequestId()), new ObjectArrayList<>()));
                            // A processor refusal (stack net id, count, unknown recipe)
                            // means the client's view of the inventory is wrong. Without
                            // pushing the real contents back the gap never closes: every
                            // later request is refused for the same stale reason, and only
                            // a relog fixes it. A plugin refusal of the first action (a menu
                            // cancelling clicks) has nothing to resync; a later one leaves the
                            // earlier actions of the request applied, which the client rolls back.
                            refused = true;
                            desynced = !refusedByPlugin || index > 0;
                            break;
                        }

                        for (var container : response.containers()) {
                            responseContainerMap.compute(container.getFullContainerName().getContainerName(), (key, oldValue) -> {
                                if (oldValue == null) {
                                    return container;
                                } else {
                                    oldValue.getSlots().addAll(container.getSlots());
                                    return oldValue;
                                }
                            });
                        }
                    }
                }
            } catch (Exception e) {
                failed = true;
                log.debug("Failed to handle item stack request for player {}", player.getName(), e);
            }

            // A request can legitimately target a container the server has just
            // closed on its own (the click was already in flight). Letting the
            // exception escape would abort the whole packet without answering:
            // the client keeps its predicted item forever. Answer ERROR instead
            // so it rolls back, and push the real contents to settle the state.
            if (failed) {
                responses.add(new ItemStackResponseInfo(ItemStackNetResult.ERROR, new ItemStackRequestId(request.getClientRequestId()), new ObjectArrayList<>()));
            }

            if (failed || desynced) {
                player.sendAllInventories();
            }

            // The refusal already queued an ERROR for this request id. Falling
            // through would queue itemStackResponse too, which still carries
            // SUCCESS and the same id: the client sees its action confirmed,
            // keeps the state it predicted instead of rolling back, and from
            // then on every request on that slot is refused for a stack net id
            // the server never had — resent in a loop until the player relogs.
            if (failed || refused) {
                continue;
            }

            resyncInventories(player, affectedInventories);
            itemStackResponse.getContainers().addAll(responseContainerMap.values());
            responses.add(itemStackResponse);
        }

        for (var r : responses) {
            for (var c : r.getContainers()) {
                LinkedHashMap<Integer, ItemStackResponseSlotInfo> newItems = new LinkedHashMap<>();
                for (var i : c.getSlots()) {
                    newItems.put(Objects.hash(i.getSlot(), i.getRequestedSlot()), i);
                }
                c.getSlots().clear();
                c.getSlots().addAll(newItems.values());
            }
        }

        var itemStackResponsePacket = new ItemStackResponsePacket();
        itemStackResponsePacket.getResponses().addAll(responses);
        player.sendPacket(itemStackResponsePacket);
    }

    private static Set<Inventory> resolveAffectedInventories(Player player, ItemStackRequestAction action) {
        LinkedHashSet<Inventory> affected = new LinkedHashSet<>();

        try {
            ItemStackRequestSlotInfo source = null;
            ItemStackRequestSlotInfo destination = null;

            switch (action) {
                case TransferItemStackRequestAction transfer -> {
                    source = transfer.getSource();
                    destination = transfer.getDestination();
                }
                case SwapAction swap -> {
                    source = swap.getSource();
                    destination = swap.getDestination();
                }
                case DropAction drop -> source = drop.getSource();
                default -> {
                }
            }

            if (source != null) {
                Inventory sourceInventory = NetworkMapping.getInventory(
                    player,
                    source.getFullContainerName().getContainerName(),
                    source.getFullContainerName().getDynamicID()
                );
                if (sourceInventory != null) {
                    affected.add(sourceInventory);
                }
            }

            if (destination != null) {
                Inventory destinationInventory = NetworkMapping.getInventory(
                    player,
                    destination.getFullContainerName().getContainerName(),
                    destination.getFullContainerName().getDynamicID()
                );
                if (destinationInventory != null) {
                    affected.add(destinationInventory);
                }
            }
        } catch (Throwable t) {
            log.debug("Failed to resolve affected inventories for action {}", action.getType(), t);
        }

        return affected;
    }

    private static void resyncInventories(Player actor, Set<Inventory> inventories) {
        if (inventories == null || inventories.isEmpty()) return;

        for (Inventory inventory : inventories) {
            if (inventory == null) continue;

            try {
                InventoryObserverSync.syncOtherViewers(actor, inventory);
            } catch (Throwable t) {
                log.debug("Failed to resync inventory {}", inventory.getClass().getName(), t);
            }
        }
    }

    private static class TransferItemEventCaller {
        public static void call(ItemStackRequestActionEvent event) {
            ItemStackRequestAction action = event.getAction();

            TransferResult transferResult = handleAction(action);
            if (transferResult == null) return;

            Player player = event.getPlayer();
            Integer dynamicId = transferResult.source.getFullContainerName().getDynamicID();

            Inventory sourceInventory = NetworkMapping.getInventory(player, transferResult.source.getFullContainerName().getContainerName(), dynamicId);
            int sourceSlot = sourceInventory.fromNetworkSlot(transferResult.source.getSlot());

            Optional<Inventory> destinationInventory = transferResult.destination
                .map(destination -> NetworkMapping.getInventory(player, destination.getFullContainerName().getContainerName(), destination.getFullContainerName().getDynamicID()));

            Optional<Integer> destinationSlot = destinationInventory
                .flatMap(inventory -> transferResult.destination
                    .map(destination -> inventory.fromNetworkSlot(destination.getSlot())));

            Optional<Item> destinationItem = destinationSlot
                .flatMap(slot -> destinationInventory.flatMap(inventory -> Optional.of(inventory.getItem(slot))));

            PlayerTransferItemEvent transferEvent = new PlayerTransferItemEvent(
                player,
                transferResult.type,
                sourceInventory.getItem(sourceSlot),
                destinationItem.orElse(null),
                sourceSlot,
                destinationSlot.orElse(-1),
                sourceInventory,
                destinationInventory.orElse(null)
            );

            Server.getInstance().getPluginManager().callEvent(transferEvent);
            if (transferEvent.isCancelled()) {
                event.setCancelled(true);
            }
        }

        private static TransferResult handleAction(ItemStackRequestAction action) {
            return switch (action) {
                case TransferItemStackRequestAction transfer -> new TransferResult(
                    transfer.getSource(),
                    Optional.of(transfer.getDestination()),
                    PlayerTransferItemEvent.Type.TRANSFER
                );
                case SwapAction swap -> new TransferResult(
                    swap.getSource(),
                    Optional.of(swap.getDestination()),
                    PlayerTransferItemEvent.Type.SWAP
                );
                case DropAction drop -> new TransferResult(
                    drop.getSource(),
                    Optional.empty(),
                    PlayerTransferItemEvent.Type.DROP
                );
                default -> null;
            };
        }

        private record TransferResult(
            ItemStackRequestSlotInfo source,
            Optional<ItemStackRequestSlotInfo> destination,
            PlayerTransferItemEvent.Type type
        ) {
        }
    }
}
