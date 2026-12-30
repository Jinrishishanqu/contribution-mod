package cn.contribution.stock;

import java.util.List;
import java.util.UUID;

/** Server-thread roster, invalidated by connections and reconciled every 60 game seconds. */
final class OnlinePlayerSnapshot {
    private List<UUID> ids = List.of();
    private boolean dirty = true;
    private int nextReconcileTick;

    boolean needsRefresh(int tick) {
        return dirty || tick - nextReconcileTick >= 0;
    }

    void replace(List<UUID> current, int tick) {
        ids = List.copyOf(current);
        dirty = false;
        nextReconcileTick = tick + 1200;
    }

    void invalidate() {
        dirty = true;
    }

    List<UUID> ids() {
        return ids;
    }
}
