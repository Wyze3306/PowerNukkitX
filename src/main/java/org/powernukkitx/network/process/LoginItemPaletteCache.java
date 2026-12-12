package org.powernukkitx.network.process;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import org.cloudburstmc.nbt.NbtMap;
import org.cloudburstmc.protocol.bedrock.data.definitions.ItemDefinition;
import org.cloudburstmc.protocol.bedrock.data.definitions.SimpleItemDefinition;
import org.cloudburstmc.protocol.bedrock.data.inventory.ItemVersion;
import org.cloudburstmc.protocol.common.DefinitionRegistry;
import org.cloudburstmc.protocol.common.SimpleDefinitionRegistry;
import org.powernukkitx.item.customitem.CustomItemDefinition;
import org.powernukkitx.network.protocol.GameProtocol;
import org.powernukkitx.network.protocol.legacy.LegacyTables;
import org.powernukkitx.registry.ItemRuntimeIdRegistry.ItemData;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class LoginItemPaletteCache {
    private final Map<GameProtocol, CachedPalette> proxyPalettes = new ConcurrentHashMap<>();

    Palette resolve(GameProtocol protocol, Collection<ItemData> runtimeData, NbtMap vanillaComponents,
                    Map<String, CustomItemDefinition> customItems, boolean proxySession) {
        if (!proxySession) {
            return build(protocol, runtimeData, vanillaComponents, customItems);
        }
        final List<ItemData> snapshot = List.copyOf(runtimeData);
        final CachedPalette cached = this.proxyPalettes.get(protocol);
        final Palette base;
        if (cached != null && cached.vanillaComponents() == vanillaComponents && cached.runtimeData().equals(snapshot)) {
            base = cached.palette();
        } else {
            // Backends can restore the same registry in different hash iteration orders.
            // Keep the packet bytes stable for the proxy's compatibility check.
            final List<ItemData> ordered = snapshot.stream().sorted(Comparator.comparingInt(ItemData::runtimeId)).toList();
            base = build(protocol, ordered, vanillaComponents, Map.of());
            this.proxyPalettes.put(protocol, new CachedPalette(snapshot, vanillaComponents, base));
        }

        if (customItems.isEmpty()) {
            return base;
        }

        // Custom definitions hold mutable NBT. Replace those entries in the cached wire order.
        final var legacy = protocol.isNative() ? null : LegacyTables.get().items();
        final List<ItemDefinition> definitions = new ObjectArrayList<>(base.definitions().size());
        for (ItemDefinition definition : base.definitions()) {
            final String identifier = definition.getIdentifier();
            final var custom = customItems.get(identifier);
            if (custom == null || vanillaComponents.containsKey(identifier)) {
                definitions.add(definition);
                continue;
            }
            final var updated = new SimpleItemDefinition(identifier, definition.getRuntimeId(),
                definition.getVersion(), definition.isComponentBased(), custom.nbt().toNetwork());
            definitions.add(legacy == null ? updated : legacy.downgradePaletteDefinition(updated));
        }
        return palette(definitions);
    }

    private static Palette build(GameProtocol protocol, Collection<ItemData> runtimeData, NbtMap vanillaComponents,
                                 Map<String, CustomItemDefinition> customItems) {
        final List<ItemDefinition> itemDefinitions = new ObjectArrayList<>(runtimeData.size());
        for (ItemData data : runtimeData) {
            itemDefinitions.add(new SimpleItemDefinition(data.identifier(), data.runtimeId(),
                ItemVersion.from(data.version()), data.componentBased(),
                itemComponents(data.identifier(), vanillaComponents, customItems)));
        }
        // The session's item definitions use the same IDs as the palette sent to its client.
        final List<ItemDefinition> clientDefinitions = protocol.isNative() ? itemDefinitions
            : LegacyTables.get().items().downgradePalette(itemDefinitions);
        return palette(clientDefinitions);
    }

    private static Palette palette(List<ItemDefinition> definitions) {
        final var registry = SimpleDefinitionRegistry.<ItemDefinition>builder().addAll(definitions).build();
        return new Palette(List.copyOf(definitions), registry);
    }

    static NbtMap itemComponents(String identifier, NbtMap vanilla, Map<String, CustomItemDefinition> customItems) {
        if (vanilla.containsKey(identifier)) {
            final NbtMap item = vanilla.getCompound(identifier);
            return NbtMap.builder().putCompound("components", item.getCompound("components")).build();
        }
        final var custom = customItems.get(identifier);
        return custom == null ? NbtMap.EMPTY : custom.nbt().toNetwork();
    }

    record Palette(List<ItemDefinition> definitions, DefinitionRegistry<ItemDefinition> registry) {
    }

    private record CachedPalette(List<ItemData> runtimeData, NbtMap vanillaComponents, Palette palette) {
    }
}
