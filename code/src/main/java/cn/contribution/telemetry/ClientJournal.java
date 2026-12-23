package cn.contribution.telemetry;

import cn.contribution.network.VersionCompatibility;

import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

/** Separate from the integrated server's journal. This writer never receives a player ID. */
public final class ClientJournal {
    private static volatile ObservationLog current;

    private ClientJournal() {}

    public static synchronized void start(Path root) {
        stop();
        var version = VersionCompatibility.local();
        current = ObservationLog.open(root, "client", version.modVersion(), version.gameVersion());
    }

    public static boolean enabled() {
        var log = current;
        return log != null && log.active();
    }

    public static void event(String kind, Object... fields) {
        var log = current;
        if (log != null && log.active())
            log.record(new ObservationLog.Row(System.currentTimeMillis(), kind, null, fields));
    }

    public static CompletableFuture<Path> export() {
        var log = current;
        return log == null
                ? CompletableFuture.failedFuture(new IllegalStateException("Disabled"))
                : log.export();
    }

    public static synchronized void stop() {
        var log = current;
        current = null;
        if (log != null) log.close();
    }
}
