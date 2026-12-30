package cn.contribution.industry;

import cn.contribution.config.ServerConfig;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;

/** Exercise the actual follower admission, epoch changes and shutdown journal without a world. */
final class MachineEventChecks {
    static void run(Path dir, RuleSnapshot rules) throws Exception {
        var active = RuleManager.class.getDeclaredField("active");
        var day = RuleManager.class.getDeclaredField("activeDay");
        var seen = RuleManager.class.getDeclaredField("observedDay");
        active.setAccessible(true);
        day.setAccessible(true);
        seen.setAccessible(true);
        var original = active.get(null);
        long oldDay = day.getLong(null), oldSeen = seen.getLong(null);
        var stats = new StatisticsService(null, new ServerConfig(), dir, rules);
        String event = "contribution:process/furnace/fuel";
        try {
            active.set(null, new RuleEpochStore().remember(rules));
            day.setLong(null, 9);
            seen.setLong(null, 9);
            for (int i = 0; i < 1000; i++) stats.gameEvent(null, event, 2, null);
            seen.setLong(null, 10);
            stats.gameEvent(null, event, 1, null);
            day.setLong(null, 10);
            stats.gameEvent(null, event, 7, null);
            if (stats.isDrainedThrough(9)) throw new AssertionError("Prior day closed early");
            stats.sealBatch();
            stats.gameEvent(null, event, 11, null);
            stats.gameEvent(null, event, 0, null);
            stats.gameEvent(null, event, -1, null);
            if (stats.isDrainedThrough(9))
                throw new AssertionError("Detached batch bypassed barrier");
        } finally {
            active.set(null, original);
            day.setLong(null, oldDay);
            seen.setLong(null, oldSeen);
            stats.close();
        }
        var totals = new HashMap<Long, Long>();
        try (var paths = Files.newDirectoryStream(dir, "*.bin")) {
            int count = 0;
            for (var file : paths) {
                count++;
                StatisticsService.readJournal(file)
                        .measured()
                        .forEach(
                                (key, value) -> {
                                    if (!key.actor().equals(MeasuredStatistics.WORLD)
                                            || !key.event().equals(event))
                                        throw new AssertionError("Unexpected machine key");
                                    totals.merge(key.day(), value, Long::sum);
                                });
            }
            if (count != 2 || !totals.equals(java.util.Map.of(9L, 2000L, 10L, 18L)))
                throw new AssertionError("Wrong journal totals " + totals);
        }
    }
}
