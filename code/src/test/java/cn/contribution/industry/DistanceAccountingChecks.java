package cn.contribution.industry;

/** Exercises the 10-block threshold across multiple durable statistics batches. */
public final class DistanceAccountingChecks {
    private DistanceAccountingChecks() {}

    public static void main(String[] args) {
        checkCounterBuffer();
        checkCapacity();
        checkDedupExpiry();
        checkDedupAgainstWindow();
        checkRepeatedLookups();
        long threshold = 10_000_000L;
        DistanceAccumulator.Result first = DistanceAccumulator.add(0, 9_500_000, threshold);
        check(first.completeUnits() == 0 && first.remainder() == 9_500_000, "partial distance");
        DistanceAccumulator.Result second =
                DistanceAccumulator.add(first.remainder(), 1_000_000, threshold);
        check(
                second.completeUnits() == 1 && second.remainder() == 500_000,
                "cross-batch completion");
        DistanceAccumulator.Result third =
                DistanceAccumulator.add(second.remainder(), 20_000_000, threshold);
        check(third.completeUnits() == 2 && third.remainder() == 500_000, "multiple units");
        reject(-1, 1, threshold);
        check(
                DistanceAccumulator.add(threshold, 1, threshold).completeUnits() == 1,
                "smaller threshold after reload preserves old remainder");
        check(
                DistanceAccumulator.add(Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE)
                                .completeUnits()
                        == 2,
                "safe large values");
        reject(0, -1, threshold);
    }

    private static void checkDedupExpiry() {
        var dedup = new ExpiringDedup<String>(2, 20);
        check(dedup.accept("a", 0), "first event");
        check(dedup.accept("b", 1), "second event");
        check(!dedup.accept("a", 19), "sliding duplicate refresh");
        dedup.expire(21);
        check(dedup.accept("c", 21), "expired prefix removed despite refreshed older key");
        check(!dedup.accept("d", 21), "capacity remains fail closed");
        check(!dedup.accept("a", 38), "refreshed window preserved");
        dedup.expire(58);
        check(dedup.accept("d", 58), "exact expiry boundary");
        var wrap = new ExpiringDedup<String>(1, 20);
        check(wrap.accept("a", Integer.MAX_VALUE - 9), "before tick wrap");
        check(!wrap.accept("a", Integer.MIN_VALUE), "wrapped duplicate");
        wrap.expire(Integer.MIN_VALUE + 20);
        check(wrap.accept("b", Integer.MIN_VALUE + 20), "wrapped expiry");
        var burst = new ExpiringDedup<Integer>(512, 1200);
        for (int i = 0; i < 512; i++) check(burst.accept(i, 0), "initial burst");
        check(!burst.accept(0, 1199), "refresh oldest before sweep");
        burst.expire(1200, 256);
        for (int i = 512; i < 1023; i++)
            check(burst.accept(i, 1200), "expired backlog does not reject fresh positions");
        check(!burst.accept(1023, 1200), "no live entry may be evicted");
        check(!burst.accept(0, 1200), "refreshed cooldown retained");
    }

    // Deliberately slow reference: count every live key, independent of sweep timing.
    private static void checkDedupAgainstWindow() {
        var random = new java.util.Random(12);
        var window = new ExpiringDedup<Integer>(17, 20);
        int[] observed = new int[41];
        java.util.Arrays.fill(observed, -20);
        int tick = 0;
        for (int i = 0; i < 20_000; i++) {
            if (i % 4 == 0) tick++;
            if (i % 601 == 0) tick += 20;
            if (i % 7 == 0) window.expire(tick, random.nextInt(3));
            int key = random.nextInt(observed.length);
            int live = 0;
            for (int previous : observed) if (tick - previous < 20) live++;
            boolean duplicate = tick - observed[key] < 20;
            boolean allowed = !duplicate && live < 17;
            if (duplicate || allowed) observed[key] = tick;
            check(window.accept(key, tick) == allowed, "sliding expiry with partial sweeps");
        }
    }

    private static void checkCapacity() {
        var totals = new CounterBuffer<String>();
        var players = new CounterBuffer<Integer>();
        check(!totals.add("unseen", 1, false) && totals.isEmpty(), "full rejects new keys");
        check(!totals.addPair("day", players, 1, 8, 1), "no half reservation");
        check(totals.isEmpty() && players.isEmpty(), "no half credit");
        check(totals.addPair("day", players, 1, 8, 2), "reserve both");
        check(!totals.addPair("day", players, 2, 42, 0), "reject new player when full");
        check(!totals.addPair("next", players, 1, 42, 0), "reject new day when full");
        check(totals.addPair("day", players, 1, 2, 0), "existing pair grows when full");
        check(totals.addPair("day", players, 2, 3, 1), "one slot for player");
        check(totals.addPair("next", players, 1, 4, 1), "one slot for day");
        check(
                totals.snapshot().equals(java.util.Map.of("day", 13L, "next", 4L)),
                "global totals unchanged on rejection");
        check(
                players.snapshot().equals(java.util.Map.of(1, 14L, 2, 3L)),
                "player totals unchanged on rejection");
        check(
                totals.add("day", 1, false) && totals.snapshot().get("day") == 14,
                "existing single can grow when full");
    }

    private static final class Probe {
        int hashes;

        @Override
        public int hashCode() {
            hashes++;
            return 42;
        }
    }

    private static void checkRepeatedLookups() {
        var a = new Probe();
        var b = new Probe();
        var c = new Probe();
        var first = new CounterBuffer<Probe>();
        var second = new CounterBuffer<Probe>();
        var recent = new ExpiringDedup<Probe>(10, 20);
        first.addPair(a, second, b, 1, 2);
        recent.accept(c, 0);
        a.hashes = b.hashes = c.hashes = 0;
        for (int i = 1; i <= 10_000; i++) {
            first.addPair(a, second, b, 1, 2);
            check(!recent.accept(c, i), "repeated event");
        }
        check(
                a.hashes == 10_000 && b.hashes == 10_000 && c.hashes == 10_000,
                "one hash per repeated key in normal-capacity paths");
    }

    private static void reject(long remainder, long delta, long threshold) {
        try {
            DistanceAccumulator.add(remainder, delta, threshold);
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError("Invalid distance should be rejected");
    }

    private static void checkCounterBuffer() {
        CounterBuffer<String> buffer = new CounterBuffer<>();
        for (int i = 0; i < 100_000; i++) buffer.add("same-event", 1);
        check(buffer.size() == 1, "repeated events retain one counter");
        var batch = buffer.snapshot();
        check(batch.get("same-event") == 100_000, "all completed events accumulated");
        buffer.add("same-event", 64);
        check(batch.get("same-event") == 100_000, "batch detached from live updates");
        buffer.add("other-event", Long.MAX_VALUE);
        buffer.add("other-event", 1);
        check(buffer.snapshot().get("other-event") == Long.MAX_VALUE, "saturation retained");
        buffer.clear();
        check(buffer.isEmpty() && batch.size() == 1, "clear cannot mutate in-flight batch");
    }

    private static void check(boolean condition, String description) {
        if (!condition) {
            throw new AssertionError(description);
        }
    }
}
