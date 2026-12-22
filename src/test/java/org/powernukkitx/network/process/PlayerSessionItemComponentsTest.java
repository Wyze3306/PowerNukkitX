package org.powernukkitx.network.process;

import org.cloudburstmc.nbt.NbtMap;
import org.cloudburstmc.nbt.NbtUtils;
import org.junit.jupiter.api.Test;
import org.powernukkitx.item.customitem.CustomItemDefinition;
import org.powernukkitx.nbt.tag.CompoundTag;
import org.powernukkitx.network.protocol.GameProtocol;
import org.powernukkitx.registry.ItemRegistry;
import org.powernukkitx.registry.ItemRuntimeIdRegistry.ItemData;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class PlayerSessionItemComponentsTest {

    @Test
    void vanillaComponentsKeepTheirNetworkEncoding() throws IOException {
        try (var input = Objects.requireNonNull(ItemRegistry.class.getClassLoader()
                 .getResourceAsStream("gamedata/kaooot/item_components.nbt"));
             var reader = NbtUtils.createGZIPReader(input)) {
            final NbtMap vanilla = (NbtMap) reader.readTag();
            assertFalse(vanilla.isEmpty());
            for (String identifier : vanilla.keySet()) {
                final NbtMap raw = vanilla.getCompound(identifier).getCompound("components");
                final NbtMap expected = new CompoundTag()
                    .putCompound("components", CompoundTag.fromNetwork(raw)).toNetwork();
                final NbtMap actual = LoginItemPaletteCache.itemComponents(identifier, vanilla, Map.of());
                assertArrayEquals(encode(expected), encode(actual), identifier);
            }
        }
    }

    @Test
    void customComponentsUseTheCurrentDefinition() {
        final String identifier = "linesia:test_item";
        final CompoundTag definition = new CompoundTag().putString("name", "before");
        final var custom = Map.of(identifier, new CustomItemDefinition(identifier, definition));

        final NbtMap first = LoginItemPaletteCache.itemComponents(identifier, NbtMap.EMPTY, custom);
        definition.putString("name", "after");
        assertEquals("before", first.getString("name"));
        assertEquals("after", LoginItemPaletteCache.itemComponents(identifier, NbtMap.EMPTY, custom).getString("name"));
        assertEquals(NbtMap.EMPTY, LoginItemPaletteCache.itemComponents("linesia:absent", NbtMap.EMPTY, custom));
    }

    @Test
    void proxyPaletteReuseTracksProtocolAndRuntimeData() {
        final var cache = new LoginItemPaletteCache();
        final var items = new ArrayList<>(List.of(new ItemData("minecraft:apple", 887, 1, true)));
        final var first = cache.resolve(GameProtocol.NATIVE, items, NbtMap.EMPTY, Map.of(), true);
        assertSame(first, cache.resolve(GameProtocol.NATIVE, List.copyOf(items), NbtMap.EMPTY, Map.of(), true));
        assertNotSame(first, cache.resolve(GameProtocol.NATIVE, items, NbtMap.EMPTY, Map.of(), false));

        final var legacy = cache.resolve(GameProtocol.V1_26_60, items, NbtMap.EMPTY, Map.of(), true);
        assertNotSame(first, legacy);
        assertEquals(886, legacy.definitions().getFirst().getRuntimeId());
        assertSame(legacy.definitions().getFirst(), legacy.registry().getDefinition(886));

        items.set(0, new ItemData("minecraft:apple", 1800, 1, true));
        final var changed = cache.resolve(GameProtocol.NATIVE, items, NbtMap.EMPTY, Map.of(), true);
        assertNotSame(first, changed);
        assertNull(changed.registry().getDefinition(887));
        assertSame(changed.definitions().getFirst(), changed.registry().getDefinition(1800));

        final NbtMap components = NbtMap.builder().putString("marker", "reloaded").build();
        final NbtMap vanilla = NbtMap.builder().putCompound("minecraft:apple",
            NbtMap.builder().putCompound("components", components).build()).build();
        final var reloaded = cache.resolve(GameProtocol.NATIVE, items, vanilla, Map.of(), true);
        assertNotSame(changed, reloaded);
        assertEquals(components, reloaded.definitions().getFirst().getComponentData().getCompound("components"));
    }

    @Test
    void proxyPaletteReadsCustomComponentsOnEveryLogin() {
        final String identifier = "linesia:test_item";
        final var items = List.of(new ItemData("minecraft:apple", 887, 1, true),
            new ItemData(identifier, 10000, 0, true));
        for (GameProtocol protocol : List.of(GameProtocol.NATIVE, GameProtocol.V1_26_60)) {
            final var cache = new LoginItemPaletteCache();
            final var base = cache.resolve(protocol, items, NbtMap.EMPTY, Map.of(), true);
            final CompoundTag definition = new CompoundTag().putString("name", "before");
            final var custom = Map.of(identifier, new CustomItemDefinition(identifier, definition));
            final var first = cache.resolve(protocol, items, NbtMap.EMPTY, custom, true);
            definition.putString("name", "after");
            final var second = cache.resolve(protocol, items, NbtMap.EMPTY, custom, true);
            final var direct = cache.resolve(protocol, items, NbtMap.EMPTY, custom, false);

            assertSame(base.definitions().getFirst(), first.definitions().getFirst());
            assertSame(first.definitions().getFirst(), second.definitions().getFirst());
            assertEquals(direct.definitions(), second.definitions());
            assertEquals("before", first.definitions().getLast().getComponentData().getString("name"));
            assertEquals("after", second.definitions().getLast().getComponentData().getString("name"));
            assertSame(second.definitions().getLast(), second.registry().getDefinition(10000));
        }
    }

    @Test
    void proxyPaletteOrderIsIndependentOfRegistryIterationOrder() {
        final var items = List.of(new ItemData("minecraft:apple", 887, 1, true),
            new ItemData("linesia:test_item", 10000, 0, true));
        for (GameProtocol protocol : GameProtocol.all()) {
            final var cold = new LoginItemPaletteCache();
            final var restored = new LoginItemPaletteCache();
            final var first = cold.resolve(protocol, items, NbtMap.EMPTY, Map.of(), true);
            final var second = restored.resolve(protocol, items.reversed(), NbtMap.EMPTY, Map.of(), true);

            assertEquals(first.definitions(), second.definitions());
        }
    }

    private static byte[] encode(NbtMap components) throws IOException {
        final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (var writer = NbtUtils.createNetworkWriter(buffer)) {
            writer.writeTag(components);
        }
        return buffer.toByteArray();
    }
}
