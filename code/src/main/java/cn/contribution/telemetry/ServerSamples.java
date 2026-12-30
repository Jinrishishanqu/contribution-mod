package cn.contribution.telemetry;

import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.industry.StatisticsService;
import cn.contribution.industry.activity.ActivityGroup;
import cn.contribution.network.VersionCompatibility;

import net.minecraft.server.MinecraftServer;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

/** Whole Fabric tick and this mod's end-of-tick callback are measured separately. */
public final class ServerSamples {
    private static final long MINUTE = TimeUnit.MINUTES.toNanos(1);
    private static final AtomicLong jobs = new AtomicLong(),
            errors = new AtomicLong(),
            rejected = new AtomicLong(),
            waitUs = new AtomicLong(),
            runUs = new AtomicLong(),
            maxWaitUs = new AtomicLong(),
            maxRunUs = new AtomicLong();
    private static long start, window, ticks, busy, peak, over50, over100, over250, mod, modPeak;
    private static int onlineMax;
    private static final TickTimes wholeTick = new TickTimes();
    private static final TickTimes callback = new TickTimes();

    private ServerSamples() {}

    public static void start(Path data, ServerConfig config) {
        var version = VersionCompatibility.local();
        Telemetry.start(
                data.resolve("telemetry/server"),
                version.modVersion(),
                version.gameVersion(),
                config.mainServer);
        if (!Telemetry.enabled()) return;
        reset(System.nanoTime());
        resetDb();
        var rewards = config.rewards;
        String cycle =
                Arrays.stream(rewards.dailyCycleRewards)
                        .mapToObj(Integer::toString)
                        .collect(Collectors.joining("+"));
        Telemetry.event(
                "economy_rules",
                null,
                "embedded",
                config.database.mode.equals("embedded"),
                "checkin_seconds",
                rewards.dailyRequiredSeconds,
                "cycle",
                cycle.length() > 128 ? "custom" : cycle,
                "reward_interval_s",
                rewards.developmentIntervalSeconds,
                "db_threads",
                config.databaseThreads,
                "queue_capacity",
                config.databaseQueueCapacity);
        for (var group : ActivityGroup.values()) {
            Telemetry.event(
                    "score_rules",
                    null,
                    "group",
                    group.name().toLowerCase(java.util.Locale.ROOT),
                    "full_points",
                    group.limit(),
                    "rate_units",
                    group.twentieths(),
                    "hour_cap",
                    group.hourlyCap(),
                    "day_cap",
                    group.dailyCap());
        }
    }

    public static void beginTick(MinecraftServer server) {
        if (Telemetry.enabled()) start = System.nanoTime();
    }

    public static void finishTick(
            MinecraftServer server,
            long callbackStart,
            DatabaseService db,
            StatisticsService stats) {
        if (!Telemetry.enabled() || start == 0) return;
        long now = System.nanoTime(), elapsed = now - start, task = now - callbackStart;
        ticks++;
        busy += elapsed;
        wholeTick.record(elapsed);
        callback.record(task);
        peak = Math.max(peak, elapsed);
        mod += task;
        modPeak = Math.max(modPeak, task);
        if (elapsed > 50_000_000L) over50++;
        if (elapsed > 100_000_000L) over100++;
        if (elapsed > 250_000_000L) over250++;
        onlineMax = Math.max(onlineMax, server.getPlayerList().getPlayerCount());
        start = 0;
        if (now - window >= MINUTE) flush(server, db, stats);
    }

    public static void flush(MinecraftServer server, DatabaseService db, StatisticsService stats) {
        if (!Telemetry.enabled() || ticks == 0 || db == null) return;
        long now = System.nanoTime();
        var load = db.load();
        Telemetry.event(
                "performance",
                null,
                "elapsed_ms",
                (now - window) / 1_000_000,
                "ticks",
                ticks,
                "tick_us",
                busy / 1000,
                "max_tick_us",
                peak / 1000,
                "over_50_ms",
                over50,
                "over_100_ms",
                over100,
                "over_250_ms",
                over250,
                "callback_us",
                mod / 1000,
                "max_callback_us",
                modPeak / 1000,
                "online",
                server.getPlayerList().getPlayerCount(),
                "max_online",
                onlineMax,
                "tick_p95_le_us",
                wholeTick.p95UpperMicros(),
                "callback_p95_le_us",
                callback.p95UpperMicros(),
                "database",
                db.state().name(),
                "db_active",
                load.active(),
                "db_queued",
                load.queued(),
                "jobs",
                jobs.getAndSet(0),
                "failures",
                errors.getAndSet(0),
                "rejected",
                rejected.getAndSet(0),
                "wait_us",
                waitUs.getAndSet(0),
                "max_wait_us",
                maxWaitUs.getAndSet(0),
                "db_us",
                runUs.getAndSet(0),
                "max_db_us",
                maxRunUs.getAndSet(0));
        if (stats != null) stats.recordHealth();
        reset(now);
    }

    public static void databaseTask(long queued, long began, boolean failed) {
        if (queued == 0 || !Telemetry.enabled()) return;
        long run = (System.nanoTime() - began) / 1000;
        long wait = (began - queued) / 1000;
        jobs.incrementAndGet();
        if (failed) errors.incrementAndGet();
        waitUs.addAndGet(wait);
        runUs.addAndGet(run);
        maxWaitUs.accumulateAndGet(wait, Math::max);
        maxRunUs.accumulateAndGet(run, Math::max);
    }

    public static void rejected() {
        if (Telemetry.enabled()) rejected.incrementAndGet();
    }

    private static void reset(long now) {
        window = now;
        start = ticks = busy = peak = over50 = over100 = over250 = mod = modPeak = 0;
        wholeTick.clear();
        callback.clear();
        onlineMax = 0;
    }

    private static void resetDb() {
        jobs.set(0);
        errors.set(0);
        rejected.set(0);
        waitUs.set(0);
        runUs.set(0);
        maxWaitUs.set(0);
        maxRunUs.set(0);
    }
}
