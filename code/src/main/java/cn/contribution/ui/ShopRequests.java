package cn.contribution.ui;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Both presentations of the shop share a single latest request per player. */
public final class ShopRequests {
    private final AtomicLong sequence = new AtomicLong();

    private record State(long request, int catalog, int admin) {}

    private final ConcurrentHashMap<UUID, State> pending = new ConcurrentHashMap<>();

    public long begin(UUID player) {
        long id = sequence.incrementAndGet();
        pending.compute(
                player,
                (key, old) ->
                        old == null ? new State(id, 0, 0) : new State(id, old.catalog, old.admin));
        return id;
    }

    public boolean current(UUID player, long id) {
        State latest = pending.get(player);
        return latest != null && latest.request == id;
    }

    public void rememberPage(UUID player, int page, boolean admin) {
        pending.computeIfPresent(
                player,
                (key, old) ->
                        admin
                                ? new State(old.request, old.catalog, page)
                                : new State(old.request, page, old.admin));
    }

    public int page(UUID player, boolean admin) {
        State state = pending.get(player);
        return state == null ? 0 : admin ? state.admin : state.catalog;
    }

    public void forget(UUID player) {
        pending.remove(player);
    }

    public void clear() {
        // Keep the sequence so a late callback cannot match a new login's first request.
        pending.clear();
    }
}
