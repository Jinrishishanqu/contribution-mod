import cn.contribution.raid.world.RaidLayout;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.Arrays;

/** Compare allocations on one planning thread. Excludes Minecraft, rendering and the tick loop. */
class BlueprintProbe {
    private static long fingerprint(RaidLayout map) {
        long value = 1;
        for (int i = 0; i < map.volume(); i++) {
            var id = map.material(i);
            value = value * 31 + (id == null ? 0 : id.hashCode());
        }
        for (var start : map.entries(true))
            for (int i = 0; i < 3; i++)
                value = value * 31 + map.egress().distance(i, start.x(), start.z());
        return value;
    }

    public static void main(String[] args) {
        int count = args.length == 0 ? 24 : Integer.parseInt(args[0]);
        var themes = RaidLayout.Theme.values();
        var bean = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
        if (bean == null || !bean.isThreadAllocatedMemorySupported())
            throw new IllegalStateException("Use the project JDK for allocation counters");
        if (!bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);
        long[][] bytes = new long[themes.length][count], us = new long[themes.length][count];
        long[] ids = new long[themes.length];
        for (int round = -8; round < count; round++) {
            for (var theme : themes) {
                long before = bean.getCurrentThreadAllocatedBytes();
                long start = System.nanoTime();
                RaidLayout map = RaidLayout.create(theme, 591005L + round);
                long elapsed = System.nanoTime() - start;
                long size = bean.getCurrentThreadAllocatedBytes() - before;
                if (round >= 0) {
                    int i = theme.ordinal();
                    us[i][round] = elapsed / 1000;
                    bytes[i][round] = size;
                    ids[i] = 31 * ids[i] + fingerprint(map);
                }
            }
        }
        System.out.println("theme,samples,median_bytes,median_us,p95_us,layout_and_distances");
        for (var theme : themes) {
            int i = theme.ordinal();
            Arrays.sort(bytes[i]);
            Arrays.sort(us[i]);
            System.out.printf(
                    "%s,%d,%d,%d,%d,%016x%n",
                    theme, count, bytes[i][count / 2], us[i][count / 2],
                    us[i][count * 95 / 100], ids[i]);
        }
    }
}
