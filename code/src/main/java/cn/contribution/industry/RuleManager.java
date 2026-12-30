package cn.contribution.industry;

import cn.contribution.ContributionMod;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;

import net.minecraft.server.MinecraftServer;

import java.util.Arrays;

/**
 * Main-server publication of immutable rule epochs; all participants use the same database
 * snapshot.
 */
public final class RuleManager {
    private static volatile RuleEpochStore store = new RuleEpochStore();
    private static volatile RuleEpochStore.Version active;
    private static RuleEpochStore.Version candidate;
    private static long candidateDay;
    private static long activeDay = -1;
    private static boolean running;
    private static int nextAttempt;
    private static boolean historyReady;
    private static boolean mainServer;
    private static long observedDay;

    private RuleManager() {}

    public static long day(MinecraftServer server) {
        return mainServer
                ? Math.max(
                        0,
                        Math.floorDiv(server.overworld().getOverworldClockTime() - 2_000, 24_000))
                : observedDay;
    }

    public static void start(MinecraftServer server, ServerConfig config) {
        mainServer = config.mainServer;
        observedDay = 0;
        store = new RuleEpochStore();
        active = store.remember(RuleSnapshot.capture(server));
        activeDay = -1;
        historyReady = false;
        candidate = active;
        candidateDay = day(server) + 1;
        running = false;
        nextAttempt = 0;
    }

    public static RuleSnapshot current() {
        var current = active;
        return current == null ? null : current.snapshot();
    }

    public static boolean settlementWindow(MinecraftServer server) {
        long time = Math.floorMod(server.overworld().getOverworldClockTime(), 24_000L);
        return time >= 2_000 && time < 12_000;
    }

    public static boolean historyReady() {
        return historyReady;
    }

    public static void requestRecovery() {
        nextAttempt = 0;
    }

    public static String diagnosticState() {
        return "activeDay="
                + activeDay
                + " observedDay="
                + observedDay
                + " historyReady="
                + historyReady
                + " synchronizing="
                + running;
    }

    public static RuleSnapshot snapshot(byte[] hash) {
        return store.snapshot(hash);
    }

    public static boolean collecting(MinecraftServer server) {
        return collectingDay(server) >= 0;
    }

    /** Read the clock once for both admission and the dated aggregation key. */
    static long collectingDay(MinecraftServer server) {
        if (active == null) return -1;
        long today = day(server);
        return activeDay == today ? today : -1;
    }

    public static void stage(MinecraftServer server) {
        if (!mainServer) {
            ContributionMod.LOGGER.info(
                    "Secondary server follows the main-server industry snapshot");
            return;
        }
        try {
            var value = store.remember(RuleSnapshot.capture(server));
            if (!Arrays.equals(value.hash(), active.hash())) {
                candidate = value;
                candidateDay = day(server) + 1;
            } else candidate = null;
            ContributionMod.LOGGER.info(
                    "Industry rule reload validated; effective accounting day={}", candidateDay);
        } catch (RuntimeException error) {
            candidate = null;
            ContributionMod.LOGGER.error(
                    "Industry reload rejected; active snapshot retained: {}", error.getMessage());
        }
    }

    public static void tick(
            MinecraftServer server,
            DatabaseService database,
            ServerConfig config,
            StatisticsService statistics) {
        if (database == null || database.state() != DatabaseState.AVAILABLE) return;
        long today = day(server);
        var proposed = candidate != null && candidateDay <= today ? candidate : active;
        if ((mainServer && activeDay == today)
                || running
                || server.getTickCount() < nextAttempt
                || (mainServer
                        && historyReady
                        && !canActivate(statistics.isDrained(), active.hash(), proposed.hash())))
            return;
        running = true;
        nextAttempt = server.getTickCount() + 100;
        boolean loadHistory = !historyReady;
        RuleEpochStore session = store;
        database.transaction(
                        connection -> {
                            if (loadHistory) session.loadHistory(connection);
                            if (config.mainServer) session.publish(connection, today, proposed);
                            return session.latest(connection);
                        })
                .whenComplete(
                        (epoch, error) ->
                                server.execute(
                                        () -> {
                                            if (store != session) return;
                                            running = false;
                                            if (error != null) {
                                                if (server.getTickCount() % 1200 < 100)
                                                    ContributionMod.LOGGER.warn(
                                                            "Industry epoch synchronization is"
                                                                + " pending; collection remains on"
                                                                + " its confirmed epoch",
                                                            error);
                                                return;
                                            }
                                            historyReady = true;
                                            if (epoch != null) observe(epoch, statistics);
                                        }));
    }

    private static void observe(RuleEpochStore.Epoch epoch, StatisticsService statistics) {
        observedDay = epoch.day();
        if (activeDay == observedDay) return;
        var next = epoch.version();
        if (!canActivate(statistics.isDrained(), active.hash(), next.hash())) return;
        if (!Arrays.equals(active.hash(), next.hash()))
            statistics.activate(next.snapshot(), next.hash());
        active = next;
        activeDay = observedDay;
        if (candidate != null && Arrays.equals(candidate.hash(), next.hash())) candidate = null;
    }

    /** A date-only advance preserves dated batches; actual rule changes require a full drain. */
    static boolean canActivate(boolean drained, byte[] activeHash, byte[] nextHash) {
        return drained || Arrays.equals(activeHash, nextHash);
    }

    public static byte[] dayHash(java.sql.Connection connection, long day, byte[] fallback)
            throws java.sql.SQLException {
        try (var query =
                connection.prepareStatement(
                        "SELECT config_hash FROM contribution_rule_epoch WHERE game_day <= ? ORDER"
                                + " BY game_day DESC LIMIT 1")) {
            query.setLong(1, day);
            try (var row = query.executeQuery()) {
                return row.next() ? row.getBytes(1) : fallback;
            }
        }
    }

    public static long firstDay(java.sql.Connection connection) throws java.sql.SQLException {
        try (var query =
                        connection.prepareStatement(
                                "SELECT COALESCE(MIN(game_day), 0) FROM contribution_rule_epoch");
                var rows = query.executeQuery()) {
            rows.next();
            return rows.getLong(1);
        }
    }
}
