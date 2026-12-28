package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout;

import java.util.Arrays;
import java.util.BitSet;

/** Look for orphaned roof panels, cut staircases and detached supports in the placed block grid. */
public final class RaidSupportChecks {
    private final RaidLayout map;
    private final int width, plane;
    private final BitSet seen;
    private int[] queue = new int[4096];

    private RaidSupportChecks(RaidLayout map) {
        this.map = map;
        width = map.width();
        plane = map.plane();
        seen = new BitSet(map.volume());
    }

    private int find(int start) {
        queue[0] = start;
        seen.set(start);
        int tail = 1;
        boolean anchored = false;
        for (int head = 0; head < tail; head++) {
            int p = queue[head];
            if (p < 2 * plane) anchored = true;
            int col = p % plane;
            int x = col % width, z = col / width;
            // Diagonally stepped roofs and slab arches are intentional in block architecture.
            for (int dy = -1; dy <= 1; dy++)
                for (int dz = -1; dz <= 1; dz++)
                    for (int dx = -1; dx <= 1; dx++) {
                        if (x + dx < 0 || x + dx >= width || z + dz < 0 || z + dz >= map.depth())
                            continue;
                        int q = p + dx + dz * width + dy * plane;
                        if (q < plane
                                || q >= map.volume()
                                || seen.get(q)
                                || map.material(q) == null) continue;
                        seen.set(q);
                        if (tail == queue.length) queue = Arrays.copyOf(queue, tail * 2);
                        queue[tail++] = q;
                    }
        }
        return anchored ? 0 : tail;
    }

    private int scan(boolean log) {
        int detached = 0, count = 0, biggest = 0;
        StringBuilder examples = new StringBuilder();
        for (int p = plane; p < map.volume(); p++) {
            if (map.material(p) == null || seen.get(p)) continue;
            int size = find(p);
            if (size == 0) continue;
            count++;
            detached += size;
            if (size > biggest || size >= 7 && examples.length() < 360)
                examples.append(" ")
                        .append(size)
                        .append("x")
                        .append(map.material(p))
                        .append("(")
                        .append(p % width - map.radiusX())
                        .append(",")
                        .append(p / plane)
                        .append(",")
                        .append((p % plane) / width - map.radiusZ())
                        .append(")");
            biggest = Math.max(size, biggest);
        }
        if (log || biggest > 0)
            System.out.println(
                    map.theme()
                            + " "
                            + map.seed()
                            + " floating "
                            + detached
                            + " in "
                            + count
                            + " groups, max "
                            + biggest
                            + examples);
        return biggest;
    }

    public static void main(String[] args) {
        int seeds = args.length > 0 ? Integer.parseInt(args[0]) : 8;
        for (var theme : RaidLayout.Theme.values()) {
            int max = 0;
            for (int i = 0; i < seeds; i++) {
                var check = new RaidSupportChecks(RaidLayout.create(theme, 5923031L * (i + 1)));
                max = Math.max(max, check.scan(i < 2));
            }
            if (seeds > 2) System.out.println(theme + " max=" + max);
            if (max > 0)
                throw new AssertionError("Orphan roof or fixture: " + theme + " largest " + max);
        }
    }
}
