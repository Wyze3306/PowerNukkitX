package org.powernukkitx.network.proxy;

import org.cloudburstmc.nbt.NbtList;
import org.cloudburstmc.nbt.NbtMap;
import org.cloudburstmc.nbt.NbtUtils;
import org.cloudburstmc.protocol.bedrock.data.ServerBlockProperty;
import org.powernukkitx.block.customblock.CustomBlockDefinition;
import org.powernukkitx.nbt.tag.CompoundTag;
import org.powernukkitx.nbt.tag.ListTag;
import org.powernukkitx.nbt.tag.Tag;

import java.io.IOException;
import java.io.OutputStream;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

final class ProxyBlockPalette {
    private final List<ServerBlockProperty> baseline;
    private final int vanillaCount;
    // Publish the delta key and the full digest as one immutable pair across Netty event loops.
    private volatile Variant variant;

    private record Variant(byte[] difference, byte[] fingerprint) {
    }

    ProxyBlockPalette(List<ServerBlockProperty> vanilla, List<CustomBlockDefinition> custom) {
        this.vanillaCount = vanilla.size();
        var properties = new ArrayList<>(vanilla);
        for (var definition : custom) {
            properties.add(definition.toNetwork());
        }
        // NBT arrays can be mutated through aliases. Never share them between sessions.
        this.baseline = properties.stream().allMatch(block -> immutable(block.getProperties()))
            ? List.copyOf(properties) : List.of();
    }

    private static boolean immutable(Object value) {
        return switch (value) {
            case NbtMap map -> map.values().stream().allMatch(ProxyBlockPalette::immutable);
            case NbtList<?> list -> list.stream().allMatch(ProxyBlockPalette::immutable);
            default -> !value.getClass().isArray();
        };
    }

    void appendCustom(List<ServerBlockProperty> target, List<CustomBlockDefinition> custom) {
        for (int i = 0; i < custom.size(); i++) {
            var definition = custom.get(i);
            int index = this.vanillaCount + i;
            if (index < this.baseline.size()) {
                var cached = this.baseline.get(index);
                if (cached.getName().equals(definition.identifier()) && matches(definition.nbt(), cached.getProperties())) {
                    target.add(cached);
                    continue;
                }
            }
            target.add(definition.toNetwork());
        }
    }

    // The source tags are mutable. Map equality ignores key order, which affects the wire digest.
    private static boolean matches(Tag current, Object cached) {
        if (current.getClass() == CompoundTag.class && cached instanceof NbtMap map) {
            var entries = ((CompoundTag) current).getEntrySet();
            if (entries.size() != map.size()) {
                return false;
            }
            var expected = map.entrySet().iterator();
            for (var entry : entries) {
                var next = expected.next();
                if (!entry.getKey().equals(next.getKey()) || !matches(entry.getValue(), next.getValue())) {
                    return false;
                }
            }
            return true;
        }
        if (current.getClass() == ListTag.class && cached instanceof NbtList<?> list) {
            var source = (ListTag<?>) current;
            if (source.size() != list.size() || source.type != list.getType().getId()) {
                return false;
            }
            for (int i = 0; i < source.size(); i++) {
                if (!matches(source.get(i), list.get(i))) {
                    return false;
                }
            }
            return true;
        }
        if (cached instanceof NbtMap || cached instanceof NbtList<?>) {
            return false;
        }
        // Preserve the wire representation of floating-point values, including NaN payloads.
        Object value = current.toNetwork();
        if (cached instanceof Float expected && value instanceof Float actual) {
            return Float.floatToRawIntBits(expected) == Float.floatToRawIntBits(actual);
        }
        if (cached instanceof Double expected && value instanceof Double actual) {
            return Double.doubleToRawLongBits(expected) == Double.doubleToRawLongBits(actual);
        }
        return cached.equals(value);
    }

    byte[] fingerprint(List<ServerBlockProperty> sent) throws IOException {
        // A plugin can translate, reorder or replace blocks in PacketSendEvent. Only skip
        // entries that are still the exact immutable objects at their original positions.
        Variant previous = this.variant;
        if (previous != null && sent.size() == this.baseline.size()) {
            var differences = ProxyLink.sha256();
            try (var stream = new DigestOutputStream(OutputStream.nullOutputStream(), differences);
                 var nbt = NbtUtils.createNetworkWriter(stream)) {
                for (int i = 0; i < sent.size(); i++) {
                    if (sent.get(i) != this.baseline.get(i)) {
                        updateIndex(differences, i);
                        nbt.writeTag(tag(sent.get(i)));
                    }
                }
            }
            if (MessageDigest.isEqual(previous.difference(), differences.digest())) {
                return previous.fingerprint().clone();
            }
        }

        // Derive both digests from the same bytes on a miss. Only the full SHA-256 goes on the wire.
        var full = ProxyLink.sha256();
        var differences = ProxyLink.sha256();
        boolean cacheable = sent.size() == this.baseline.size();
        try (var stream = new DigestOutputStream(OutputStream.nullOutputStream(), full);
             var changes = new DigestOutputStream(stream, differences);
             var nbt = NbtUtils.createNetworkWriter(changes)) {
            for (int i = 0; i < sent.size(); i++) {
                var block = sent.get(i);
                boolean changed = cacheable && block != this.baseline.get(i);
                changes.on(changed);
                if (changed) {
                    updateIndex(differences, i);
                }
                nbt.writeTag(tag(block));
            }
        }
        byte[] fingerprint = full.digest();
        if (cacheable) {
            this.variant = new Variant(differences.digest(), fingerprint.clone());
        }
        return fingerprint;
    }

    private static NbtMap tag(ServerBlockProperty block) {
        return NbtMap.builder().putString("name", block.getName()).putCompound("properties", block.getProperties()).build();
    }

    private static void updateIndex(MessageDigest digest, int index) {
        digest.update((byte) (index >>> 24));
        digest.update((byte) (index >>> 16));
        digest.update((byte) (index >>> 8));
        digest.update((byte) index);
    }
}
