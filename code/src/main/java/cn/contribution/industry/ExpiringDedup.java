package cn.contribution.industry;

import java.util.LinkedHashMap;

/** Server-thread confined, bounded sliding-window deduplication with expiry-ordered cleanup. */
final class ExpiringDedup<K> {
    // Access order is exactly the order of last observation. A duplicate moves its
    // existing entry to the end, without allocating a replacement node or boxed tick.
    private final LinkedHashMap<K, Stamp> seen = new LinkedHashMap<>(16, 0.75f, true);

    private static final class Stamp {
        int tick;

        Stamp(int tick) {
            this.tick = tick;
        }
    }

    private final int capacity;
    private final int window;

    ExpiringDedup(int capacity, int window) {
        this.capacity = capacity;
        this.window = window;
    }

    boolean accept(K key, int tick) {
        Stamp previous = seen.get(key);
        if (previous != null) {
            boolean eligible = tick - previous.tick >= window;
            previous.tick = tick;
            return eligible;
        }
        if (seen.size() >= capacity) {
            // A burst can leave expired entries behind the per-tick sweep budget.
            // Reclaim only one expired slot, never evict a live cooldown.
            if (!expireOne(tick)) return false;
        }
        seen.put(key, new Stamp(tick));
        return true;
    }

    void expire(int tick) {
        expire(tick, capacity);
    }

    void expire(int tick, int limit) {
        while (limit-- > 0 && expireOne(tick)) {}
    }

    private boolean expireOne(int tick) {
        if (seen.isEmpty()) return false;
        var stamps = seen.sequencedValues();
        if (tick - stamps.getFirst().tick < window) return false;
        stamps.removeFirst();
        return true;
    }
}
