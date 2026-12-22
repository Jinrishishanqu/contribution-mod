package cn.contribution.industry;

import cn.contribution.industry.activity.ActivityRule;
import cn.contribution.industry.activity.ActivityRules;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;

/**
 * Manual, single-thread CPU microbenchmark for the incremental personal scoring path. Excludes
 * startup, existing construction statistics, Minecraft events and persistence. No timing thresholds
 * or test-suite dependency.
 */
public final class ActivityBenchmark {
    private static final int WARMUPS = 3;
    private static final int ROUNDS = 7;
    private static final int ACTIONS = 131_072;
    private static final long SAMPLE_NS = 125_000_000L;
    private static final UUID PLAYER = new UUID(123, 456);
    private static volatile long checksum;

    private ActivityBenchmark() {}

    private record PositionKey(Object dimension, UUID player, long pos, Object action) {}

    private enum Scenario {
        MINE_LOOKUP,
        PLACE_LOOKUP,
        DISTINCT_POSITIONS,
        FIXED_POSITION
    }

    public static void main(String[] args) {
        ThreadMXBean clock = ManagementFactory.getThreadMXBean();
        if (!clock.isCurrentThreadCpuTimeSupported()) {
            System.out.println("Thread CPU time unavailable. No elapsed-time fallback.");
            return;
        }
        boolean enable = !clock.isThreadCpuTimeEnabled();
        if (enable) clock.setThreadCpuTimeEnabled(true);
        try {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            ActivityRules.bootstrap();
            BlockState[] states = {
                Blocks.STONE.defaultBlockState(), Blocks.HOPPER.defaultBlockState(),
                Blocks.NETHERRACK.defaultBlockState(), Blocks.REPEATER.defaultBlockState(),
                Blocks.REDSTONE_WIRE.defaultBlockState(), Blocks.OBSERVER.defaultBlockState(),
                Blocks.COBBLESTONE.defaultBlockState(), Blocks.PISTON.defaultBlockState()
            };
            System.out.printf(
                    Locale.ROOT,
                    "Thread CPU ns/op. JVM %s, %s %s. %d warm-up + %d measured rounds, %d"
                            + " actions/batch.%n",
                    Runtime.version(),
                    System.getProperty("os.name"),
                    System.getProperty("os.arch"),
                    WARMUPS,
                    ROUNDS,
                    ACTIONS);
            for (Scenario scenario : Scenario.values()) measure(clock, states, scenario);
            System.out.println(
                    "Includes the 1200-tick cache, expiry and buffer for the two position cases."
                            + " Excludes server, previous dedup, SQL, journaling and other threads."
                            + " Checksum "
                            + checksum);
        } finally {
            if (enable) clock.setThreadCpuTimeEnabled(false);
        }
    }

    private static void measure(ThreadMXBean clock, BlockState[] states, Scenario scenario) {
        double[] costs = new double[ROUNDS];
        long accepted = 0;
        for (int round = -WARMUPS; round < ROUNDS; round++) {
            long start = clock.getCurrentThreadCpuTime();
            long elapsed;
            int batches = 0;
            do {
                accepted =
                        switch (scenario) {
                            case MINE_LOOKUP -> lookup(states, true);
                            case PLACE_LOOKUP -> lookup(states, false);
                            case DISTINCT_POSITIONS -> simulate(states, false);
                            case FIXED_POSITION -> simulate(states, true);
                        };
                batches++;
                elapsed = clock.getCurrentThreadCpuTime() - start;
                // Amortize coarse CPU counters on platforms such as Windows.
            } while (elapsed < SAMPLE_NS && batches < 4096);
            if (elapsed <= 0) throw new IllegalStateException("Thread CPU timer did not advance");
            if (round >= 0) costs[round] = (double) elapsed / ((long) batches * ACTIONS);
        }
        Arrays.sort(costs);
        System.out.printf(
                Locale.ROOT,
                "%-20s median %.1f ns/op, range %.1f..%.1f, accepted %d/%d%n",
                scenario,
                costs[ROUNDS / 2],
                costs[0],
                costs[ROUNDS - 1],
                accepted,
                ACTIONS);
    }

    private static int lookup(BlockState[] states, boolean mine) {
        long total = 0;
        for (int i = 0; i < ACTIONS; i++) {
            BlockState state = states[i & 7];
            ActivityRule rule = mine ? ActivityRules.mine(state) : ActivityRules.place(state);
            total += rule.unitValue();
        }
        checksum += total;
        return ACTIONS;
    }

    private static int simulate(BlockState[] states, boolean fixed) {
        var recent = new ExpiringDedup<PositionKey>(50_000, 1200);
        var buffer = new CounterBuffer<ActivityLedger.Key>();
        int accepted = 0;
        for (int i = 0; i < ACTIONS; i++) {
            // A synthetic burst of 16 attempts/tick keeps the rolling set below 50,000 entries.
            int tick = i >>> 4;
            if ((i & 15) == 0 && tick % 20 == 0) recent.expire(tick);
            int index = fixed ? 0 : i;
            long pos = BlockPos.asLong(index & 511, 64, index >>> 9);
            var action =
                    (index & 1) == 0 ? IndustryMatcher.Action.MINE : IndustryMatcher.Action.PLACE;
            if (!recent.accept(new PositionKey(Level.OVERWORLD, PLAYER, pos, action), tick))
                continue;
            BlockState state = states[index & 7];
            ActivityRule rule;
            if (action == IndustryMatcher.Action.MINE) {
                rule = ActivityRules.premium(state);
                if (rule == null) rule = ActivityRules.mine(state);
            } else {
                rule = ActivityRules.place(state);
            }
            var key =
                    new ActivityLedger.Key(
                            PLAYER, System.currentTimeMillis() / 3_600_000L, rule, 1L);
            if (!buffer.containsKey(key) && buffer.size() >= 50_000) continue;
            buffer.add(key, 1);
            accepted++;
        }
        // Consume the actual counters; the small snapshot is once per batch, never per action.
        for (long value : buffer.snapshot().values()) checksum += value;
        return accepted;
    }
}
