package org.powernukkitx.level.format.palette;

import io.netty.buffer.ByteBuf;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The block state an outdated palette entry upgrades to, by the entry's exact stored bytes. A world saved by an older
 * version keeps its old entries until each chunk is written again, and every read ran them through the whole chain of
 * block state updaters again: the largest share of reading such a chunk (seen on Linesia prod, 2026-12). Only entries
 * that resolve to a registered state are kept; the same bytes always upgrade to the same state.
 */
@ApiStatus.Internal
public final class UpgradedPaletteEntries {
    /** Heap budget; once spent, entries are upgraded as before instead of evicting. */
    static final long MAX_BYTES = 4L * 1024 * 1024;
    private static final int ENTRY_OVERHEAD = 96;
    private static final ConcurrentHashMap<Key, Object> CACHE = new ConcurrentHashMap<>();
    private static final AtomicLong USED_BYTES = new AtomicLong();

    private UpgradedPaletteEntries() {
    }

    /** @return the end of the entry at {@code start}, or -1 if it cannot be cached */
    static int entryEnd(ByteBuf buf, int start) {
        return PaletteEntryHashCache.scanTagEnd(buf, start);
    }

    static @Nullable Object get(ByteBuf buf, int start, int end) {
        return CACHE.get(new Key(read(buf, start, end)));
    }

    static void put(ByteBuf buf, int start, int end, Object state) {
        final byte[] bytes = read(buf, start, end);
        final long cost = bytes.length + ENTRY_OVERHEAD;
        if (USED_BYTES.addAndGet(cost) > MAX_BYTES) {
            USED_BYTES.addAndGet(-cost);
            return;
        }
        if (CACHE.putIfAbsent(new Key(bytes), state) != null) {
            USED_BYTES.addAndGet(-cost);
        }
    }

    public static int size() {
        return CACHE.size();
    }

    /** For tests and benchmarks: not atomic against reads in progress. */
    public static void clear() {
        CACHE.clear();
        USED_BYTES.set(0);
    }

    private static byte[] read(ByteBuf buf, int start, int end) {
        final byte[] bytes = new byte[end - start];
        buf.getBytes(start, bytes);
        return bytes;
    }

    private record Key(byte[] bytes) {
        @Override
        public boolean equals(Object o) {
            return o instanceof Key k && Arrays.equals(bytes, k.bytes);
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(bytes);
        }
    }
}
