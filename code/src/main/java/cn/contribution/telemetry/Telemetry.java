package cn.contribution.telemetry;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Local server observations. Accept only fixed codes or validated game identifiers as strings. */
public final class Telemetry {
    private static volatile ObservationLog current;
    private static final ThreadLocal<Batch> PENDING = ThreadLocal.withInitial(Batch::new);

    private static final class Batch {
        ObservationLog log;
        final ArrayList<ObservationLog.Row> rows = new ArrayList<>();
        int overflow;

        void clear() {
            log = null;
            rows.clear();
            overflow = 0;
        }
    }

    private Telemetry() {}

    public static synchronized void start(
            Path root, String modVersion, String minecraftVersion, boolean mainServer) {
        stop();
        current = ObservationLog.open(root, "server", modVersion, minecraftVersion);
        event("server_role", null, "main", mainServer);
    }

    public static synchronized void stop() {
        var log = current;
        current = null;
        if (log != null) log.close();
    }

    public static boolean enabled() {
        var log = current;
        return log != null && log.active();
    }

    public static String status() {
        var log = current;
        return log == null
                ? "观测未启用，请检查世界目录 contribution/telemetry/server/settings.json"
                : log.status();
    }

    public static CompletableFuture<Path> export() {
        var log = current;
        return log == null
                ? CompletableFuture.failedFuture(new IllegalStateException("Disabled"))
                : log.export();
    }

    public static void event(String kind, UUID player, Object... fields) {
        var log = current;
        if (log != null && log.active())
            log.record(new ObservationLog.Row(System.currentTimeMillis(), kind, player, fields));
    }

    /** Scope lives on one JDBC executor thread. A rollback must discard all observations. */
    public static void beginTransaction() {
        var log = current;
        if (log == null || !log.active()) return;
        var batch = PENDING.get();
        batch.clear();
        batch.log = log;
    }

    public static void endTransaction(boolean committed) {
        Batch batch = PENDING.get();
        try {
            if (!committed || batch.log == null || batch.log != current) return;
            if (batch.overflow != 0) batch.log.drop(batch.overflow);
            for (int i = 0; i < batch.rows.size(); i++) batch.log.record(batch.rows.get(i));
        } finally {
            batch.clear();
        }
    }

    public static void committed(String kind, UUID player, Object... fields) {
        if (!enabled()) return;
        Batch batch = PENDING.get();
        if (batch.log == null || batch.log != current) return;
        if (batch.rows.size() >= 2048) {
            batch.overflow++;
            return;
        }
        batch.rows.add(new ObservationLog.Row(System.currentTimeMillis(), kind, player, fields));
    }

    /** The only additive source for balance changes. Domain detail events are not extra credits. */
    public static void wallet(UUID player, String type, long delta, long incomeDelta, long after) {
        wallet(player, type, delta, incomeDelta, after, type);
    }

    public static void wallet(
            UUID player, String type, long delta, long incomeDelta, long after, String flow) {
        committed(
                "wallet",
                player,
                "type",
                type,
                "flow",
                flow,
                "delta",
                delta,
                "income_delta",
                incomeDelta,
                "balance",
                after);
    }
}
