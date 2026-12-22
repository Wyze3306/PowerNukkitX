package org.powernukkitx.network.proxy;

import org.cloudburstmc.nbt.NbtMap;
import org.cloudburstmc.nbt.NbtUtils;
import org.cloudburstmc.protocol.bedrock.data.ServerBlockProperty;
import org.junit.jupiter.api.Test;
import org.powernukkitx.block.customblock.CustomBlockDefinition;
import org.powernukkitx.nbt.tag.CompoundTag;
import org.powernukkitx.nbt.tag.IntTag;
import org.powernukkitx.nbt.tag.ListTag;
import org.powernukkitx.nbt.tag.Tag;

import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

class ProxyBlockPaletteTest {
    private static ServerBlockProperty block(String name) {
        return new ServerBlockProperty(name, NbtMap.builder().putString("display", name).build());
    }

    private static byte[] direct(List<ServerBlockProperty> blocks) throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var writer = NbtUtils.createNetworkWriter(bytes)) {
            for (var block : blocks) {
                writer.writeTag(NbtMap.builder().putString("name", block.getName())
                    .putCompound("properties", block.getProperties()).build());
            }
        }
        return MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray());
    }

    @Test
    void fingerprintsThePacketAfterTranslationsReorderingAndSizeChanges() throws Exception {
        var base = List.of(block("a"), block("b"), block("c"));
        var palette = new ProxyBlockPalette(base, List.of());
        var translated = block("translated");
        for (var blocks : List.of(base, List.of(translated, base.get(1), base.get(2)),
                List.of(base.get(0), translated, base.get(2)), base.reversed(), base.subList(1, 3),
                List.of(base.get(0), base.get(1), base.get(2), translated), base)) {
            var expected = direct(blocks);
            var first = palette.fingerprint(blocks);
            assertArrayEquals(expected, first);
            first[0]++;
            assertArrayEquals(expected, palette.fingerprint(blocks));
        }
    }

    @Test
    void checksNestedValuesTypesAndCompoundOrderOnEveryJoin() throws Exception {
        var sequence = new ListTag<IntTag>(Tag.TAG_Int);
        var properties = new CompoundTag().putList("states", sequence).putInt("age", 1);
        var custom = List.of(new CustomBlockDefinition("test", properties, null, false));
        var palette = new ProxyBlockPalette(List.of(), custom);
        var original = new ArrayList<ServerBlockProperty>();
        palette.appendCustom(original, custom);
        var second = new ArrayList<ServerBlockProperty>();
        palette.appendCustom(second, custom);
        assertSame(original.getFirst(), second.getFirst());
        assertArrayEquals(direct(original), palette.fingerprint(original));
        sequence.type = Tag.TAG_Byte;
        checkChanged(palette, custom, original);
        sequence.type = Tag.TAG_Int;
        sequence.add(new IntTag(4));
        checkChanged(palette, custom, original);
        sequence.remove(0);
        properties.remove("states");
        properties.putList("states", sequence);
        checkChanged(palette, custom, original);
    }

    private static void checkChanged(ProxyBlockPalette palette, List<CustomBlockDefinition> custom,
                                     List<ServerBlockProperty> original) throws Exception {
        var sent = new ArrayList<ServerBlockProperty>();
        palette.appendCustom(sent, custom);
        assertNotSame(original.getFirst(), sent.getFirst());
        assertArrayEquals(direct(List.of(custom.getFirst().toNetwork())), palette.fingerprint(sent));
    }

    @Test
    void mutableArraysAreNotSharedBetweenPackets() throws Exception {
        byte[] bytes = {1, 2};
        var nbt = new CompoundTag().putByteArray("data", bytes);
        var custom = List.of(new CustomBlockDefinition("test", nbt, null, false));
        var palette = new ProxyBlockPalette(List.of(), custom);
        var original = new ArrayList<ServerBlockProperty>();
        palette.appendCustom(original, custom);
        assertArrayEquals(direct(original), palette.fingerprint(original));
        bytes[1] = 3;
        checkChanged(palette, custom, original);
    }

    @Test
    void concurrentTranslationsDoNotMixFingerprints() throws Exception {
        var base = List.of(block("a"), block("b"));
        var palette = new ProxyBlockPalette(base, List.of());
        try (var pool = Executors.newFixedThreadPool(4)) {
            var tasks = IntStream.range(0, 60).mapToObj(index -> (Callable<Void>) () -> {
                var sent = new ArrayList<>(base);
                sent.set(index % 2, block("language" + index % 3));
                assertArrayEquals(direct(sent), palette.fingerprint(sent));
                return null;
            }).toList();
            for (var result : pool.invokeAll(tasks)) {
                result.get();
            }
        }
    }
}
