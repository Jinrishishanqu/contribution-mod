package cn.contribution.stock;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class OnlinePlayerSnapshotChecks {
    public static void main(String[] args) {
        var cache = new OnlinePlayerSnapshot();
        check(cache.needsRefresh(0), "initial reconciliation");
        var player = UUID.randomUUID();
        var bot = UUID.randomUUID();
        var input = new ArrayList<>(List.of(player, bot));
        cache.replace(input, 0);
        input.clear();
        var captured = cache.ids();
        check(captured.equals(List.of(player, bot)), "notice roster preserves all online IDs");
        check(!cache.needsRefresh(1199) && cache.needsRefresh(1200), "minute fallback");
        cache.invalidate();
        check(cache.needsRefresh(1), "connection change bypasses timer");
        cache.replace(List.of(), 1);
        check(cache.ids().isEmpty(), "disconnect refresh");
        check(captured.equals(List.of(player, bot)), "in-flight snapshot is immutable");
        cache.replace(captured, Integer.MAX_VALUE - 100);
        check(!cache.needsRefresh(Integer.MAX_VALUE), "clock wrap does not cause a query storm");
        check(cache.needsRefresh(Integer.MIN_VALUE + 1099), "reconcile after wrap");
        System.out.println(
                "ONLINE_ROSTER_PASS: invalidation, fallback, all IDs, detached snapshots");
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
