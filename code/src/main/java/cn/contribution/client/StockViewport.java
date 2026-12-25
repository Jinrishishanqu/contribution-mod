package cn.contribution.client;

import cn.contribution.stock.StockView.Listing;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.function.Function;

/**
 * A single page of prepared rows for one immutable dashboard and layout. Filtering and sorting
 * produce new lists over the same listing instances. Reuse their intersection, then drop everything
 * off screen (including old charts and tooltips).
 */
final class StockViewport<T> {
    private final int capacity;
    private final Function<Listing, T> prepare;
    private final ArrayList<T> slots;
    private final IdentityHashMap<Listing, T> previous;
    private List<Listing> rows = List.of();
    private int first = -1;

    StockViewport(int capacity, Function<Listing, T> prepare) {
        this.capacity = capacity;
        this.prepare = prepare;
        slots = new ArrayList<>(capacity);
        previous = new IdentityHashMap<>(capacity);
    }

    boolean update(List<Listing> next, int offset) {
        if (rows == next && first == offset) return false;
        for (int i = 0; i < slots.size(); i++) previous.put(rows.get(first + i), slots.get(i));
        slots.clear();
        rows = next;
        first = offset;
        int count = Math.min(capacity, rows.size() - first);
        for (int i = 0; i < count; i++) {
            var listing = rows.get(first + i);
            T row = previous.get(listing);
            slots.add(row != null ? row : prepare.apply(listing));
        }
        previous.clear();
        return true;
    }

    Listing listing(int slot) {
        return rows.get(first + slot);
    }

    T get(int slot) {
        return slots.get(slot);
    }

    int size() {
        return slots.size();
    }
}
