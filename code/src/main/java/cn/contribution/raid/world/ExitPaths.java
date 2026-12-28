package cn.contribution.raid.world;

import cn.contribution.raid.world.RaidLayout.Spot;

/**
 * Three reverse breadth-first searches while planning, no path search per player tick. Solid cells
 * are conservative: closed panels stay closed in this model, elevated shortcuts are optional.
 */
public final class ExitPaths {
    private final int rx, rz, width;
    private final short[][] steps;
    private final int[] offsets;
    private final Spot[] ends;

    ExitPaths(RaidLayout map) {
        rx = map.radiusX();
        rz = map.radiusZ();
        width = map.width();
        offsets = new int[] {-width, 1, width, -1};
        ends = new Spot[3];
        int[] queue = new int[map.plane()];
        steps = new short[3][map.plane()];
        for (int i = 0; i < queue.length; i++) {
            if (map.material(i + map.plane()) != null || map.material(i + 2 * map.plane()) != null)
                steps[0][i] = -2;
            else steps[0][i] = -1;
        }
        for (int i = 1; i < steps.length; i++)
            System.arraycopy(steps[0], 0, steps[i], 0, queue.length);
        for (int gate = 0; gate < 3; gate++) {
            Spot at = ends[gate] = map.exit(gate).at();
            short[] dist = steps[gate];
            int first = index(at.x(), at.z());
            if (dist[first] != -1) throw new IllegalStateException("Obstructed gate " + at);
            queue[0] = first;
            dist[first] = 0;
            int end = 1;
            for (int cursor = 0; cursor < end; cursor++) {
                int cell = queue[cursor];
                for (int offset : offsets) {
                    int next = cell + offset;
                    if (dist[next] == -1) {
                        dist[next] = (short) (dist[cell] + 1);
                        queue[end++] = next;
                    }
                }
            }
            for (var landing : map.entries(true)) requirePath(dist, landing);
            for (var landing : map.entries(false)) requirePath(dist, landing);
            for (var post : map.outposts()) requirePath(dist, post.at());
            for (var post : map.posts()) requirePath(dist, post);
            requirePath(dist, map.boss());
        }
    }

    private void requirePath(short[] dist, Spot pos) {
        if (dist[index(pos.x(), pos.z())] < 0)
            throw new IllegalStateException("Unreachable " + pos);
    }

    private int index(int x, int z) {
        return (z + rz) * width + x + rx;
    }

    /** A rooftop or a newly opened shortcut may have no entry. Use a nearby valid floor cell. */
    private int ground(short[] dist, int x, int z) {
        if (Math.abs(x) >= rx || Math.abs(z) >= rz) return -1;
        int at = index(x, z);
        if (dist[at] >= 0) return at;
        for (int r = 1; r <= 4; r++) {
            int best = -1;
            for (int a = -r; a <= r; a++)
                for (int b = -r; b <= r; b++) {
                    if (Math.abs(a) + Math.abs(b) != r
                            || Math.abs(x + a) >= rx
                            || Math.abs(z + b) >= rz) continue;
                    int pos = index(x + a, z + b);
                    if (dist[pos] >= 0 && (best < 0 || dist[pos] < dist[best])) best = pos;
                }
            if (best >= 0) return best;
        }
        return -1;
    }

    public int distance(int gate, double x, double z) {
        short[] dist = steps[gate];
        int u = (int) Math.round(x), v = (int) Math.round(z);
        int pos = ground(dist, u, v);
        if (pos < 0) return Math.abs(ends[gate].x() - u) + Math.abs(ends[gate].z() - v);
        return dist[pos] + Math.abs(pos % width - rx - u) + Math.abs(pos / width - rz - v);
    }

    /** Point to the next unobstructed bend. A physical compass still tracks the exit itself. */
    public Spot turn(int gate, double x, double z) {
        short[] dist = steps[gate];
        int u = (int) Math.round(x), v = (int) Math.round(z);
        int at = ground(dist, u, v);
        if (at < 0 || dist[at] <= 4) return ends[gate];
        int start = at;
        int forward = 0;
        for (int step = 0; step < 24 && dist[at] > 0; step++) {
            int next = -1;
            if (forward != 0 && dist[at + forward] == dist[at] - 1) next = at + forward;
            else
                for (int off : offsets)
                    if (dist[at + off] == dist[at] - 1) {
                        next = at + off;
                        break;
                    }
            if (next < 0 || !straight(dist, start, next)) break;
            forward = next - at;
            at = next;
        }
        return new Spot(at % width - rx, at / width - rz);
    }

    private boolean straight(short[] dist, int start, int end) {
        int dx = end % width - start % width, dz = end / width - start / width;
        int count = Math.max(Math.abs(dx), Math.abs(dz));
        int previous = start;
        for (int n = 1; n <= count; n++) {
            int cell =
                    start
                            + Math.round((float) (n * dx) / count)
                            + width * Math.round((float) (n * dz) / count);
            if (dist[cell] < 0) return false;
            if (Math.abs(cell - previous) != 1 && Math.abs(cell - previous) != width) {
                if (dist[previous + Integer.signum(dx)] < 0
                        || dist[previous + width * Integer.signum(dz)] < 0) return false;
            }
            previous = cell;
        }
        return true;
    }
}
