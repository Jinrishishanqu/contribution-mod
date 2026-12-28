package cn.contribution.raid.world;

import java.util.ArrayDeque;
import java.util.function.Consumer;

/** One server-thread queue. The builder that consumed the budget goes behind the others. */
public final class RaidConstruction {
    public static final long BUDGET_NS = 2_000_000L;

    /** Main-thread scheduling target, shared by all active jobs. No work in the survival world. */
    public static long budget(long averageTickNanos) {
        if (averageTickNanos >= 40_000_000L) return 1_000_000L;
        if (averageTickNanos >= 32_000_000L) return BUDGET_NS;
        if (averageTickNanos >= 24_000_000L) return 4_000_000L;
        return 6_000_000L;
    }

    public boolean pending() {
        return !pending.isEmpty();
    }

    private record Job(RaidGround ground, Consumer<RuntimeException> failed) {}

    private final ArrayDeque<Job> pending = new ArrayDeque<>(RaidGround.MAX_ARENAS);

    public void submit(RaidGround ground, Consumer<RuntimeException> failed) {
        pending.addLast(new Job(ground, failed));
    }

    public void advance(long deadline) {
        // A pending chunk future must not block other arenas, nor trigger busy retries this tick.
        for (int left = pending.size(); left > 0 && System.nanoTime() - deadline < 0; left--) {
            var job = pending.removeFirst();
            if (job.ground.closed()) continue;
            try {
                job.ground.advance(deadline);
                if (!job.ground.ready()) pending.addLast(job);
            } catch (RuntimeException failure) {
                job.failed.accept(failure);
            }
        }
    }
}
