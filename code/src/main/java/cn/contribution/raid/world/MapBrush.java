package cn.contribution.raid.world;

import static cn.contribution.raid.world.RaidLayout.Kind.*;

import java.util.List;
import java.util.Random;

/** Write only to a private floor plan, never to a live world or a Minecraft registry. */
abstract class MapBrush {
    static final String LIGHT = "sea_lantern",
            WARM = "shroomlight",
            GOLD = "gold_block",
            WOOD = "spruce_planks",
            BEAM = "stripped_spruce_log";
    static final List<Integer> SIDES = List.of(-1, 1);
    final RaidLayout l;
    final Random rng;
    final RaidLayout.Theme theme;

    MapBrush(RaidLayout l, Random rng) {
        this.l = l;
        this.rng = rng;
        theme = l.theme();
    }

    final void at(int x, int y, int z, String id) {
        l.set(x, y, z, id);
    }

    final void box(int x, int y, int z, int a, int b, int c, String id) {
        int right = Math.max(x, a), end = Math.max(z, c);
        for (int h = Math.min(y, b); h <= Math.max(y, b); h++)
            for (int k = Math.min(z, c); k <= end; k++)
                for (int i = Math.min(x, a); i <= right; i++) at(i, h, k, id);
    }

    final void column(int x, int z, int h, String material) {
        box(x, 1, z, x, h, z, material);
    }

    final void lamp(int x, int z, int h, String material) {
        column(x, z, h, material);
        at(x, h - 1, z, LIGHT);
        at(x, h, z, theme.paint);
    }

    final void disk(int x, int y, int z, int radius, String id) {
        for (int i = -radius; i <= radius; i++)
            for (int k = -radius; k <= radius; k++)
                if (i * i + k * k <= radius * radius + radius / 2) at(x + i, y, z + k, id);
    }

    final void cache(int x, int z, int tier, String name) {
        cache(x, z, tier, name, RaidLayout.CacheRole.STANDARD);
    }

    final void cache(int x, int z, int tier, String name, RaidLayout.CacheRole role) {
        cache(x, 1, z, tier, name, role);
    }

    final void cache(int x, int h, int z, int tier, String name, RaidLayout.CacheRole role) {
        at(x, h, z, "barrel");
        at(x, h - 1, z, tier == 2 ? GOLD : tier == 1 ? "yellow_concrete" : "white_concrete");
        l.site(new RaidLayout.Site(new RaidLayout.Spot(x, z), CACHE, name, tier, h, role));
    }

    final void control(int side, int x, int z) {
        at(x, 1, z, "target");
        at(x, 0, z, "emerald_block");
        l.site(x, z, CONTROL, (side < 0 ? "西侧" : "东侧") + theme.control(), side);
    }

    /** Draw continuous, drooping cord with lit accents. No falling or ticking blocks. */
    final void festoon(int x, int z, boolean ew, int span, int y, String thread, String shade) {
        for (int i = -span; i <= span; i++) {
            int u = x + (ew ? i : 0), v = z + (ew ? 0 : i);
            int h = y + (i * i * 3) / (span * span);
            at(u, h, v, thread);
            if ((i + span) % 4 == 0 && Math.abs(i) < span) {
                at(u, h - 1, v, shade);
                at(u, h - 2, v, WARM);
            }
        }
    }

    /** A full block rise per step, with access from either end. */
    final void bridge(int x, int z, boolean eastWest, int radius, String floor, String rail) {
        for (int i = -radius; i <= radius; i++) {
            int h = Math.min(5, radius + 1 - Math.abs(i));
            int a = x + (eastWest ? i : 0), b = z + (eastWest ? 0 : i);
            for (int k = -1; k <= 1; k++) {
                int dx = eastWest ? 0 : k, dz = eastWest ? k : 0;
                at(a + dx, h, b + dz, (i % 6 == 0 && k == 0) ? LIGHT : floor);
                if (k != 0 && h == 5 && Math.abs(i) > 1 && Math.abs(i) < radius - 5)
                    at(a + dx, h + 1, b + dz, rail);
            }
        }
    }

    final void exit(int x, int z, int cost, String name) {
        box(x - 2, 0, z - 2, x + 2, 0, z + 2, cost == 0 ? "lime_concrete" : theme.paint);
        box(x - 1, 0, z - 1, x + 1, 0, z + 1, "emerald_block");
        for (int i : SIDES) for (int k : SIDES) lamp(x + 2 * i, z + 2 * k, 5, theme.wall);
        box(x - 2, 6, z - 2, x + 2, 6, z + 2, theme.wall);
        box(x - 1, 6, z - 1, x + 1, 6, z + 1, "verdant_froglight");
        l.site(x, z, EXIT, name, cost);
    }
}
