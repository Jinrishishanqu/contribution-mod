package cn.contribution.industry;

import cn.contribution.config.ServerConfig;
import cn.contribution.raid.world.RaidLayout;

import com.sun.management.ThreadMXBean;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.function.LongSupplier;

/** Opt-in. Run in a fresh JVM. No world, network or external database is opened. */
public final class EngineeringBenchmark {
    private static final ThreadMXBean THREAD = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static final RaidLayout.Theme[] THEMES = RaidLayout.Theme.values();
    private static final int EVENTS = 1_000_000;
    private static volatile long consumed;
    private static final int WARMUP = 4, SAMPLES = 9;

    public static void main(String[] args) throws Exception {
        if (!THREAD.isThreadAllocatedMemorySupported() || !THREAD.isThreadAllocatedMemoryEnabled())
            throw new IllegalStateException("Use a JDK with thread allocation tracking enabled");
        var snapshot = new RuleSnapshot();
        snapshot.events.putAll(GameEventRules.loadBuiltIn().entries());
        // A follower reads the day from its published epoch. Set that up only in this test JVM.
        var active = RuleManager.class.getDeclaredField("active");
        var day = RuleManager.class.getDeclaredField("activeDay");
        active.setAccessible(true);
        day.setAccessible(true);
        active.set(null, new RuleEpochStore().remember(snapshot));
        day.setLong(null, 0L);
        var service =
                new StatisticsService(
                        null,
                        new ServerConfig(),
                        Files.createTempDirectory(
                                Path.of(System.getProperty("benchmark.root", "build")),
                                "engineering-"),
                        snapshot);
        try {
            sample(
                    "machines",
                    EVENTS,
                    () -> {
                        for (int i = 0; i < EVENTS; i++) {
                            String id =
                                    (i & 7) == 0
                                            ? "contribution:process/furnace/fuel"
                                            : "contribution:process/furnace/material_output";
                            service.gameEvent(null, id, 1, null);
                        }
                        return service.isDrained() ? 0 : 1;
                    });
            var field = StatisticsService.class.getDeclaredField("measured");
            field.setAccessible(true);
            var counters = ((CounterBuffer<?>) field.get(service)).snapshot();
            long total = counters.values().stream().mapToLong(Long::longValue).sum();
            if (total != (WARMUP + SAMPLES) * (long) EVENTS || counters.size() != 2)
                throw new AssertionError("Unexpected observation counts " + counters);
            System.out.println("machines total=" + total);
        } finally {
            service.close();
        }
        sample(
                "plan",
                THEMES.length,
                () -> {
                    long hash = 1;
                    for (var theme : THEMES) {
                        var map = RaidLayout.create(theme, 49031L);
                        hash =
                                31 * hash
                                        + map.volume()
                                        + map.sites().size()
                                        + map.material(0, 0, 0).hashCode();
                    }
                    return hash;
                });
        var maps = Arrays.stream(THEMES).map(theme -> RaidLayout.create(theme, 49031L)).toList();
        sample(
                "read",
                maps.size(),
                () -> {
                    long hash = 1;
                    for (var map : maps)
                        for (int y = 0; y < RaidLayout.HEIGHT; y++)
                            for (int z = -map.radiusZ(); z <= map.radiusZ(); z++)
                                for (int x = -map.radiusX(); x <= map.radiusX(); x++) {
                                    String id = map.material(x, y, z);
                                    hash = 31 * hash + (id == null ? 0 : id.hashCode());
                                }
                    return hash;
                });
    }

    private static void sample(String name, int operations, LongSupplier action) {
        long[] time = new long[SAMPLES], bytes = new long[SAMPLES];
        for (int i = -WARMUP; i < SAMPLES; i++) {
            long before = THREAD.getCurrentThreadAllocatedBytes();
            long start = System.nanoTime();
            long result = action.getAsLong();
            long elapsed = System.nanoTime() - start;
            long allocated = THREAD.getCurrentThreadAllocatedBytes() - before;
            if (i >= 0) {
                time[i] = elapsed;
                bytes[i] = allocated;
            }
            consumed = result;
        }
        Arrays.sort(time);
        Arrays.sort(bytes);
        System.out.printf(
                java.util.Locale.ROOT,
                "%s ns/op=%.2f bytes/op=%.2f checksum=%d%n",
                name,
                (double) time[SAMPLES / 2] / operations,
                (double) bytes[SAMPLES / 2] / operations,
                consumed);
    }
}
