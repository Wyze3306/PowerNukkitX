package org.powernukkitx;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/** Orders writes for one player when the scheduler and a proxy handoff share the database. */
final class PlayerDataWrites {
    private final ConcurrentHashMap<UUID, PendingWrites> players = new ConcurrentHashMap<>();

    Write submit(UUID player, Supplier<Runnable> prepareSave) {
        PendingWrites pending = retain(player);
        // Reserve the sequence before copying the data so a delayed snapshot keeps its place.
        long sequence = pending.submitted.incrementAndGet();
        try {
            return new Write(player, prepareSave.get(), pending, sequence);
        } catch (RuntimeException | Error error) {
            retire(player);
            throw error;
        }
    }

    void commit(UUID player, Runnable save) {
        PendingWrites pending = retain(player);
        try {
            synchronized (pending) {
                long sequence = pending.submitted.incrementAndGet();
                save.run();
                pending.completed = sequence;
            }
        } finally {
            retire(player);
        }
    }

    private PendingWrites retain(UUID player) {
        return players.compute(player, (id, current) -> {
            PendingWrites pending = current == null ? new PendingWrites() : current;
            pending.outstanding++;
            return pending;
        });
    }

    private void retire(UUID player) {
        players.computeIfPresent(player, (id, current) -> --current.outstanding == 0 ? null : current);
    }

    private static final class PendingWrites {
        // Keep this slot while a scheduled or active write can still reference it.
        private int outstanding;
        private final AtomicLong submitted = new AtomicLong();
        private long completed;
    }

    final class Write implements Runnable {
        private final UUID player;
        private final Runnable save;
        private final AtomicBoolean claimed = new AtomicBoolean();
        private final PendingWrites pending;
        private final long sequence;

        private Write(UUID player, Runnable save, PendingWrites pending, long sequence) {
            this.player = player;
            this.save = save;
            this.pending = pending;
            this.sequence = sequence;
        }

        @Override
        public void run() {
            if (!claimed.compareAndSet(false, true)) {
                return;
            }
            try {
                synchronized (pending) {
                    if (sequence > pending.completed) {
                        save.run();
                        pending.completed = sequence;
                    }
                }
            } finally {
                retire(player);
            }
        }

        void discard() {
            if (claimed.compareAndSet(false, true)) {
                retire(player);
            }
        }
    }
}
