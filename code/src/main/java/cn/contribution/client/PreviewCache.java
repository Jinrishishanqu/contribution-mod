package cn.contribution.client;

import java.util.LinkedHashMap;
import java.util.function.Function;

/** One connection, client thread only. Full catalogs do not invalidate every visible item. */
final class PreviewCache<T> {
    private final int capacity;
    private final LinkedHashMap<String, T> items = new LinkedHashMap<>(16, 0.75f, true);

    PreviewCache(int capacity) {
        if (capacity < 1) throw new IllegalArgumentException("Empty preview cache");
        this.capacity = capacity;
    }

    T get(String key, Function<String, T> decode) {
        var item = items.computeIfAbsent(key, decode);
        if (items.size() > capacity) items.pollFirstEntry();
        return item;
    }

    void clear() {
        items.clear();
    }
}
