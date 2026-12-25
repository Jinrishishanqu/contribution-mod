package cn.contribution.landmark;

import cn.contribution.landmark.FacilityWatchStore.Box;
import cn.contribution.landmark.FacilityWatchStore.Region;
import cn.contribution.landmark.Landmark.Point;

import com.sun.management.ThreadMXBean;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;

/** Manual microbenchmark; no time thresholds in the test suite. */
public final class FacilityIndexBenchmark {
    private static final Identifier DIM = Identifier.parse("minecraft:overworld");
    private static volatile Object sink;
    private static volatile Region[] current;

    public static void main(String[] args) {
        for (int n : new int[] {1, 16, 128, 256}) {
            var regions = new ArrayList<Region>();
            var box =
                    new Box(
                            new Point("test", DIM.toString(), 0, 0, 0),
                            new Point("test", DIM.toString(), 15, 0, 15));
            for (int id = 1; id <= n; id++) regions.add(new Region(id, 1, true, box));
            measure(
                    "build-" + n,
                    Math.max(1, 256 / n),
                    () -> sink = new FacilityWatchIndex(regions));
            var index = new FacilityWatchIndex(regions);
            var hits = index.at(DIM, BlockPos.asLong(3, 0, 2));
            if (hits.length != n) throw new AssertionError("overlap");
            var buffer = new FacilityMonitor.Buffer();
            current = hits;
            // A volatile read keeps the JIT from folding the whole loop into one addition.
            measure("auto-" + n, 65536, () -> buffer.add(current, 0, null, null, null));
            var samples = buffer.drain().samples();
            long total = samples.stream().mapToLong(s -> Math.max(1, s.merged())).sum();
            if (total != 65536L * 12 * n) throw new AssertionError("lost events " + total);
        }
    }

    private static void measure(String name, int loops, Runnable action) {
        ThreadMXBean bean = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
        long[] nanos = new long[9], bytes = new long[9];
        for (int round = -3; round < 9; round++) {
            long start = bean.getCurrentThreadAllocatedBytes();
            long begin = System.nanoTime();
            for (int i = 0; i < loops; i++) action.run();
            long duration = System.nanoTime() - begin;
            if (round >= 0) {
                nanos[round] = duration;
                bytes[round] = bean.getCurrentThreadAllocatedBytes() - start;
            }
        }
        Arrays.sort(nanos);
        Arrays.sort(bytes);
        System.out.printf(
                Locale.ROOT,
                "%s %.2f ns/op %.1f bytes/op%n",
                name,
                nanos[4] / (double) loops,
                bytes[4] / (double) loops);
    }
}
