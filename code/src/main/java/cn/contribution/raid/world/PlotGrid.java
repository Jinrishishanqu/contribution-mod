package cn.contribution.raid.world;

import cn.contribution.raid.world.RaidLayout.Spot;

import java.util.BitSet;
import java.util.List;
import java.util.Random;

/** Reservations are generation-only. The one-block-per-bit mask includes headroom over paths. */
final class PlotGrid {
    private final RaidLayout map;
    private final BitSet used;
    final int rx, rz;

    PlotGrid(RaidLayout map) {
        this.map = map;
        rx = map.radiusX();
        rz = map.radiusZ();
        used = new BitSet(map.plane());
    }

    void claim(int x, int z, int a, int b) {
        for (int k = Math.min(z, b); k <= Math.max(z, b); k++)
            used.set(map.offset(Math.min(x, a), 0, k), map.offset(Math.max(x, a), 0, k) + 1);
    }

    void claim(Spot p, int radius) {
        claim(p.x() - radius, p.z() - radius, p.x() + radius, p.z() + radius);
    }

    boolean held(int x, int z) {
        return used.get(map.offset(x, 0, z));
    }

    boolean clear(int x, int z, int w, int d) {
        if (Math.abs(x) + w > rx - 4 || Math.abs(z) + d > rz - 4) return false;
        for (int k = z - d; k <= z + d; k++) {
            int start = map.offset(x - w, 0, k);
            int next = used.nextSetBit(start);
            if (next >= 0 && next <= start + 2 * w) return false;
        }
        return true;
    }

    /**
     * A best-of-sample placement spreads resources without filling every parcel of a regular grid.
     */
    Spot settlement(Random random, List<Spot> centers) {
        int best = -1, px = 0, pz = 0;
        for (int trial = 0; trial < 120; trial++) {
            int x = random.nextInt(-rx + 17, rx - 16), z = random.nextInt(-rz + 17, rz - 16);
            if (!clear(x, z, 12, 12)) continue;
            int score = Integer.MAX_VALUE;
            for (var p : centers) {
                int dx = p.x() - x, dz = p.z() - z;
                score = Math.min(score, dx * dx + dz * dz);
            }
            if (score > best) {
                best = score;
                px = x;
                pz = z;
            }
        }
        if (best < 0) {
            for (int z = 15 - rz; z <= rz - 15; z++)
                for (int x = 15 - rx; x <= rx - 15; x++)
                    if (clear(x, z, 11, 11)) return new Spot(x, z);
            throw new IllegalStateException("No settlement plot " + map.theme() + "/" + map.seed());
        }
        return new Spot(px, pz);
    }
}
