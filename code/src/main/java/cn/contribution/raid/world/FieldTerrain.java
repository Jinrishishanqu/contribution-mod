package cn.contribution.raid.world;

import java.util.Random;

/**
 * The macro barriers are laid down before the small cover. A plot can interrupt a barrier but it
 * cannot block the entrance to a building, a group landing or an extraction pad.
 */
final class FieldTerrain extends MapBrush {
    private static final String DARK = "polished_deepslate",
            BRASS = "waxed_cut_copper",
            ICE = "packed_ice";
    private final PlotGrid grid;
    private final int rx, rz, phase;
    private final int[] meander;

    FieldTerrain(RaidLayout l, PlotGrid grid) {
        super(l, new Random(l.seed() ^ 0x715E3543ADL));
        this.grid = grid;
        rx = grid.rx;
        rz = grid.rz;
        phase = rng.nextInt(24);
        meander = new int[2 * Math.max(rx, rz) + 1];
        for (int i = 0; i < meander.length; i++)
            meander[i] =
                    (int) Math.round(9 * Math.sin((i + phase) * .067) + 6 * Math.cos(i * .125));
    }

    void build() {
        for (int z = -rz; z <= rz; z++)
            for (int x = -rx; x <= rx; x++) {
                at(x, 0, z, surface(x, z));
                if (Math.abs(x) == rx || Math.abs(z) == rz) perimeter(x, z);
            }
        switch (theme) {
            case DEPOT -> railYard();
            case FROST -> driftIce();
            case FORGE -> bulkheads();
            case GROVE -> canopy();
            case DUNE -> ravine();
            case REEF -> circles();
            case BLOOM -> canal();
            case ARCHIVE -> galleries();
        }
        // Protect both the geometry and a walking margin around the newly built terrain.
        for (int z = 3 - rz; z <= rz - 3; z++)
            for (int x = 3 - rx; x <= rx - 3; x++) {
                if (l.material(x, 1, z) != null || l.material(x, 5, z) != null)
                    grid.claim(x - 2, z - 2, x + 2, z + 2);
            }
        new FieldCover(l, grid, rng).scatter();
    }

    private void perimeter(int x, int z) {
        int t = Math.abs(x) == rx ? z : x;
        boolean light = t % 16 == 0;
        column(x, z, light ? 8 : 5, theme.wall);
        if (t % 16 != 0 && Math.abs(t) % 16 > 1 && Math.abs(t) % 16 < 15) {
            if (theme == RaidLayout.Theme.FROST || theme == RaidLayout.Theme.REEF)
                box(x, 2, z, x, 4, z, "light_blue_stained_glass");
            if (theme == RaidLayout.Theme.GROVE) box(x, 4, z, x, 6, z, "jungle_leaves");
        }
        if (light) at(x, 7, z, LIGHT);
        at(x, light ? 8 : 5, z, theme.paint);
    }

    private int river(int x) {
        return -x / 4 + meander[x + rx];
    }

    private String surface(int x, int z) {
        int a = Math.abs(x), b = Math.abs(z);
        int d = x * x + z * z;
        return switch (theme) {
            case DEPOT -> {
                int lane = Math.abs(Math.floorMod(z - 6, 32) - 16);
                if (lane == 1) yield "iron_block";
                if (lane <= 2) yield x % 3 == 0 ? WOOD : "tuff";
                if (lane == 4 && x % 6 < 3) yield "yellow_concrete";
                yield (a % 32 <= 3 || lane < 7) ? "smooth_stone" : "polished_andesite";
            }
            case FROST -> {
                int lane = Math.min(Math.abs(z - 58), Math.abs(z + 64));
                if (lane <= 3 || Math.abs(x - 80) <= 2) yield lane == 3 ? "dark_oak_planks" : WOOD;
                int strip = Math.abs(z - meander[x + rx] - x / 6);
                if (strip < 11 || Math.abs(strip - 74) < 7) yield "blue_ice";
                yield strip % 46 < 17 ? ICE : "snow_block";
            }
            case FORGE -> {
                int u = Math.min(a, Math.abs(a - 74));
                yield u <= 4
                        ? u == 4 && z % 8 < 5 ? theme.paint : "polished_basalt"
                        : b % 16 == 0 ? "polished_blackstone_bricks" : "smooth_basalt";
            }
            case GROVE -> {
                int u = Math.abs(x - meander[z + rz]);
                if (u % 61 <= 3 || Math.abs(z - meander[x + rx]) % 71 <= 3) yield "rooted_dirt";
                yield (u + z) % 8 == 0 ? "coarse_dirt" : "moss_block";
            }
            case DUNE -> {
                int u = Math.abs(x - meander[z + rz] - z / 4);
                if (u < 9) yield u < 6 ? "terracotta" : "orange_terracotta";
                yield (z + meander[x + rx] + x / 4) % 21 == 0 ? "sandstone" : "smooth_sandstone";
            }
            case REEF -> {
                int r = (int) Math.sqrt(d);
                if (Math.abs(r - 76) <= 3 || Math.abs(r - 114) <= 4) yield "cyan_stained_glass";
                yield r % 12 < 2 ? "prismarine_bricks" : "prismarine";
            }
            case BLOOM -> {
                int bank = Math.abs(z - river(x));
                if (bank <= 6) yield bank == 6 ? "dark_oak_planks" : "blue_stained_glass";
                yield a % 32 < 4 || b % 32 < 4 ? "stone_bricks" : "andesite";
            }
            case ARCHIVE -> {
                int k = Math.min(a % 32, b % 32);
                if (k < 2) yield "blue_terracotta";
                yield k == 3 ? BRASS : "tuff_bricks";
            }
        };
    }

    /**
     * Horizontal sidings with staggered gaps between freight cars and two cross-yard footbridges.
     */
    private void railYard() {
        for (int z = -106; z < rz - 8; z += 32) {
            int x = 7 - rx + rng.nextInt(13);
            while (x < rx - 26) {
                int length = 12 + rng.nextInt(12);
                String color = rng.nextBoolean() ? "orange_terracotta" : "waxed_oxidized_copper";
                int begin = 0;
                for (int i = 0; i <= length; i++) {
                    if (i < length && grid.clear(x + i, z, 0, 3)) continue;
                    if (i - begin >= 9) wagon(x + begin, z, i - begin, color);
                    begin = i + 1;
                }
                x += length + 6 + rng.nextInt(11);
            }
        }
        for (int s : SIDES) overpass(80 * s, 54, s > 0, 19);
    }

    private void wagon(int x, int z, int length, String color) {
        for (int i = 0; i < length; i++) {
            // A level through-door stays open on both sides of each car.
            if (Math.abs(i - length / 2) > 2)
                for (int k : SIDES) {
                    at(x + i, 1, z + k, DARK);
                    at(x + i, 1, z + k * 2, DARK);
                    box(x + i, 2, z + k * 2, x + i, 4, z + k * 2, i % 5 == 0 ? DARK : color);
                    if (i == 1 || i == length - 2) at(x + i, 2, z + k, LIGHT);
                }
            box(x + i, 5, z - 2, x + i, 5, z + 2, "smooth_stone_slab");
        }
    }

    private void overpass(int x, int z, boolean ew, int r) {
        if (!grid.clear(x, z, ew ? r + 1 : 3, ew ? 3 : r + 1)) return;
        // Remove only generated industrial scenery at the stair foot.
        for (int i = -r; i <= r; i++) {
            int a = x + (ew ? i : 0), b = z + (ew ? 0 : i);
            if (Math.abs(i) > r - 6) box(a - 1, 1, b - 1, a + 1, 9, b + 1, null);
            else box(a - 1, 5, b - 1, a + 1, 10, b + 1, null);
        }
        bridge(x, z, ew, r, "waxed_copper_grate", "polished_blackstone_slab");
        for (int s : SIDES) lamp(x + (ew ? 0 : s * 2), z + (ew ? s * 2 : 0), 6, DARK);
    }

    /**
     * Long jagged floes divide the gulf. The two timber causeways and intermittent cuts stay clear.
     */
    private void driftIce() {
        for (int lane : new int[] {-103, -22, 21, 96}) {
            for (int x = 7 - rx; x <= rx - 7; x++) {
                int z = lane + meander[x + rx] + x / 12;
                if (Math.floorMod(x + lane + phase, 46) < 10 || Math.abs(x - 80) < 6) continue;
                int h = 3 + Math.abs(meander[x + rx]) % 6;
                for (int k = -4; k <= 4; k++) {
                    int v = z + k;
                    if (Math.abs(v) > rz - 5
                            || Math.abs(v - 58) < 6
                            || Math.abs(v + 64) < 6
                            || grid.held(x, v)) continue;
                    int y = Math.max(1, h - (Math.abs(k) * 2));
                    column(x, v, y, k == 0 ? "blue_ice" : ICE);
                    at(x, y, v, "snow_block");
                }
            }
        }
        for (int z : new int[] {58, -64})
            for (int x = 8 - rx; x < rx - 7; x += 13)
                for (int s : SIDES) if (!grid.held(x, z + 4 * s)) lamp(x, z + 4 * s, 4, BEAM);
    }

    /** Each northbound bulkhead has a different set of gaps, breaking continuous sight lines. */
    private void bulkheads() {
        for (int z : new int[] {-115, -57, 4, 49, 112}) {
            int shift = rng.nextInt(-14, 15);
            for (int x = 5 - rx; x < rx - 4; x++) {
                int offset = Math.floorMod(x + shift, 56) - 28;
                int gap = Math.abs(offset);
                if (!grid.clear(x, z, 0, 2)) continue;
                // A reserved parcel may cut off one or both jambs. Keep the floor-level gap.
                if (gap <= 4
                        && (Math.abs(x - offset) > rx - 10 || !grid.clear(x - offset, z, 5, 2)))
                    continue;
                int h = 8;
                if (gap > 4)
                    box(x, 1, z - 1, x, h, z + 1, gap % 6 == 0 ? "polished_basalt" : theme.wall);
                else {
                    box(x, 5, z - 1, x, h, z + 1, DARK);
                    at(x, 0, z, "yellow_concrete");
                }
                for (int s : SIDES) {
                    at(x, 6, z + s, BRASS);
                    if (gap == 5) box(x, 1, z + s, x, 4, z + s, theme.paint);
                    if (gap == 0) at(x, 5, z + s, WARM);
                }
            }
            // The walkway crosses alongside a damper, clear its roof around the bridge.
            for (int x : new int[] {-84, 0, 84}) overpass(x, z, false, 17);
        }
    }

    private void canopy() {
        // Independent elevated paths along the forest flanks, with alternating tree supports.
        for (int x : new int[] {-126, -69, 69, 126}) {
            for (int z : new int[] {-99, -32, 34, 101}) {
                if (!grid.clear(x, z, 4, 27)) continue;
                bridge(x, z, false, 26, "jungle_planks", "jungle_fence_ns");
                for (int k : new int[] {-16, 0, 16}) {
                    int a = x + (k == 0 ? 3 : -3);
                    column(a, z + k, 11, "jungle_log");
                    disk(a, 11, z + k, 4, "jungle_leaves");
                    disk(a, 12, z + k, 3, "flowering_azalea_leaves");
                    box(x, 4, z + k, a, 4, z + k, "jungle_log");
                    at(a, 8, z + k, WARM);
                }
            }
        }
    }

    private void ravine() {
        // A winding dry river breaks up lines of fire. Sloping rims can be crossed on foot.
        for (int z = 8 - rz; z <= rz - 8; z++) {
            int centre = meander[z + rz] + z / 4;
            for (int s : SIDES) {
                if (Math.floorMod(z + phase * s, 54) < 10) continue;
                int h = 4 + Math.abs(meander[z + rz]) / 3;
                for (int k = -7; k <= 7; k++) {
                    int x = centre + (21 + k) * s;
                    if (grid.held(x, z)) continue;
                    int height = Math.max(1, h - Math.abs(k));
                    column(x, z, height, "sandstone");
                    at(x, height, z, height % 4 == 1 ? "red_sandstone" : "smooth_sandstone");
                    if (height >= 5) at(x, 4, z, "orange_terracotta");
                }
            }
        }
    }

    private void circles() {
        for (int r : new int[] {85, 102, 127}) {
            double turn = rng.nextDouble() * Math.PI;
            int exits = r == 102 ? 5 : 7;
            for (int x = -r - 1; x <= r + 1; x++)
                for (int z = -r - 1; z <= r + 1; z++) {
                    int d = x * x + z * z;
                    if (d < (r - 1) * (r - 1) || d > (r + 1) * (r + 1) || grid.held(x, z)) continue;
                    double t = Math.abs(Math.sin(exits * .5 * (Math.atan2(z, x) + turn)));
                    // Open sky above a cut: plots can intersect a gate along the tangent.
                    if (t < .17) {
                        at(x, 0, z, "cyan_stained_glass");
                    } else if (t < .23) {
                        column(x, z, 8, "prismarine_bricks");
                        at(x, 5, z, LIGHT);
                        at(x, 9, z, "prismarine_slab");
                    } else {
                        column(x, z, 6, theme.wall);
                        at(x, 7, z, "prismarine_slab");
                    }
                }
        }
    }

    private void canal() {
        for (int x = 5 - rx; x < rx - 4; x++) {
            int middle = river(x);
            int bridge = Math.abs(Math.floorMod(x + phase, 45) - 22);
            for (int k = -7; k <= 7; k++) {
                int z = middle + k;
                if (grid.held(x, z)) continue;
                if (bridge < 4) at(x, 0, z, WOOD);
                else if (Math.abs(k) == 6) {
                    at(x, 1, z, "stone_bricks");
                    if (x % 9 == 0) lamp(x, z, 4, BEAM);
                }
            }
        }
        // Covered streets alternate with open cross alleys.
        for (int x = -128; x <= 128; x += 32) {
            int start = -120;
            for (int z = -120; z <= 120; z++) {
                if (z < 120
                        && Math.abs(z - river(x)) >= 12
                        && grid.clear(x, z, 3, 0)
                        && Math.abs(z) % 32 > 5) continue;
                if (z - start >= 5) awning(x, start, z - 1);
                start = z + 1;
            }
        }
    }

    private void awning(int x, int start, int end) {
        box(x - 3, 5, start, x + 3, 5, end, "dark_oak_slab@top");
        for (int z = start; z <= end; z++) {
            if (z != end && (z - start) % 9 != 0) continue;
            for (int s : SIDES) column(x + 3 * s, z, 5, BEAM);
            box(x - 2, 5, z, x + 2, 5, z, "dark_oak_planks");
            at(x, 4, z, WARM);
        }
    }

    private void galleries() {
        for (int z = -126; z <= 126; z += 18) {
            int shift = rng.nextInt(14);
            for (int x = -119; x <= 119; x++) {
                if (!grid.clear(x, z, 0, 1)) continue;
                int offset = Math.floorMod(x + shift, 29) - 14;
                int arch = Math.abs(offset);
                if (arch <= 2 && (Math.abs(x - offset) > 116 || !grid.clear(x - offset, z, 3, 1)))
                    continue;
                if (arch > 2) {
                    box(x, 1, z, x, 5, z, arch % 6 == 0 ? BEAM : "bookshelf");
                    if (arch == 3) at(x, 3, z, LIGHT);
                } else {
                    at(x, 5, z, "smooth_quartz");
                    at(x, 0, z, "blue_terracotta");
                }
                at(x, 6, z, BRASS);
            }
        }
    }
}
