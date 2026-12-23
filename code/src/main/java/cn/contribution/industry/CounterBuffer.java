package cn.contribution.industry;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Server-thread accumulator; only detached batch snapshots box primitive counts. */
final class CounterBuffer<K> {
    private static final class Counter {
        long value;
    }

    private final Map<K, Counter> counters = new HashMap<>();

    void add(K key, long amount) {
        add(key, amount, true);
    }

    boolean add(K key, long amount, boolean allowNew) {
        Counter counter =
                allowNew
                        ? counters.computeIfAbsent(key, unused -> new Counter())
                        : counters.get(key);
        if (counter == null) return false;
        counter.value = StatisticMath.add(counter.value, amount);
        return true;
    }

    // The global and per-player views describe one action. Reserve both keys or neither.
    <P> boolean addPair(K key, CounterBuffer<P> players, P playerKey, long amount, int slots) {
        if (slots < 2) {
            int required = counters.containsKey(key) ? 0 : 1;
            if (!players.counters.containsKey(playerKey)) required++;
            if (required > slots) return false;
        }
        add(key, amount);
        players.add(playerKey, amount);
        return true;
    }

    int size() {
        return counters.size();
    }

    boolean isEmpty() {
        return counters.isEmpty();
    }

    Set<K> keySet() {
        return counters.keySet();
    }

    Map<K, Long> snapshot() {
        Map<K, Long> copy = HashMap.newHashMap(counters.size());
        counters.forEach((key, counter) -> copy.put(key, counter.value));
        return copy;
    }

    void clear() {
        counters.clear();
    }
}
