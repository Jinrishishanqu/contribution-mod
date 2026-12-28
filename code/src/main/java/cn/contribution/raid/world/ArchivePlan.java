package cn.contribution.raid.world;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Random;

/**
 * A fixed-size floor of paired, cardinal sockets. Prune corridors in shuffled order only if no
 * single room becomes a chokepoint. Four centre doors and the gallery landings are mandatory.
 */
final class ArchivePlan {
    static final int SIZE = 5, ROOMS = SIZE * SIZE;
    private final int[] ports = new int[ROOMS];
    private final int[] queue = new int[ROOMS];

    private record Edge(int from, int to, int direction) {}

    ArchivePlan(Random random) {
        var removable = new ArrayList<Edge>();
        for (int index = 0; index < ROOMS; index++) {
            int x = index % SIZE, z = index / SIZE;
            if (x < SIZE - 1) link(removable, new Edge(index, index + 1, 1), false);
            if (z < SIZE - 1)
                link(
                        removable,
                        new Edge(index, index + SIZE, 2),
                        (z == 0 || z == SIZE - 2) && (x == 1 || x == SIZE - 2));
        }
        // A greedy order can stall at 33 edges. Retry in a new order from the complete
        // graph, never weakening the two-exit or short-escape requirements.
        var full = ports.clone();
        for (int tryNo = 0; tryNo < 8; tryNo++) {
            if (tryNo > 0) System.arraycopy(full, 0, ports, 0, ROOMS);
            Collections.shuffle(removable, random);
            int budget = 9 + random.nextInt(4), required = budget - 8;
            for (var edge : removable) {
                if (budget == 0) break;
                toggle(edge);
                if (shortEscape() && connectedAfterLoss()) budget--;
                else toggle(edge);
            }
            if (budget <= required) return;
        }
        // The fixed fallback is also a legal graph and is exercised in the structure checks.
        System.arraycopy(full, 0, ports, 0, ROOMS);
        for (int i : new int[] {2, 5, 8}) toggle(new Edge(i, i + 1, 1));
        for (int i : new int[] {8, 11, 13, 14, 17}) toggle(new Edge(i, i + SIZE, 2));
        if (!shortEscape() || !connectedAfterLoss())
            throw new IllegalStateException("Broken archive fallback");
    }

    private void link(ArrayList<Edge> edges, Edge edge, boolean required) {
        toggle(edge);
        if (!required && edge.from != ROOMS / 2 && edge.to != ROOMS / 2) edges.add(edge);
    }

    private void toggle(Edge e) {
        ports[e.from] ^= 1 << e.direction;
        ports[e.to] ^= 1 << ((e.direction + 2) & 3);
    }

    // Direction bits in N E S W order, reciprocal on the other side of every wall.
    boolean open(int x, int z, int dir) {
        return (ports[x + SIZE * z] & (1 << dir)) != 0;
    }

    private static final int[] STEP = {-SIZE, 1, SIZE, -1};

    // Even at the far side of the archive there must be a short route back to the public desk.
    private boolean shortEscape() {
        int seen = 1 << 1, end = 1, cursor = 0;
        queue[0] = 1;
        for (int depth = 0; depth < 7 && end < ROOMS; depth++) {
            int level = end;
            while (cursor < level) {
                int current = queue[cursor++];
                for (int dir = 0; dir < 4; dir++) {
                    if ((ports[current] & (1 << dir)) == 0) continue;
                    int dest = current + STEP[dir];
                    if ((seen & (1 << dest)) == 0) {
                        seen |= 1 << dest;
                        queue[end++] = dest;
                    }
                }
            }
        }
        return end == ROOMS;
    }

    private boolean connectedAfterLoss() {
        for (int mask : ports) if (Integer.bitCount(mask) < 2) return false;
        for (int blocked = 0; blocked < ROOMS; blocked++) {
            queue[0] = blocked == 0 ? 1 : 0;
            int seen = 1 << blocked | 1 << queue[0], end = 1;
            for (int start = 0; start < end; start++) {
                int current = queue[start];
                for (int dir = 0; dir < 4; dir++) {
                    if ((ports[current] & (1 << dir)) == 0) continue;
                    int dest = current + STEP[dir];
                    if ((seen & (1 << dest)) == 0) {
                        seen |= 1 << dest;
                        queue[end++] = dest;
                    }
                }
            }
            if (end != ROOMS - 1) return false;
        }
        return true;
    }
}
