package cn.contribution.raid.world;

import java.util.Random;

/** Short-range cover and a deliberately different silhouette and spacing for each landscape. */
final class FieldCover extends MapBrush {
    private final PlotGrid grid;

    FieldCover(RaidLayout map, PlotGrid grid, Random rng) {
        super(map, rng);
        this.grid = grid;
    }

    void scatter() {
        int density =
                switch (theme) {
                    case GROVE -> 170;
                    case BLOOM, ARCHIVE -> 220;
                    case DEPOT, FORGE -> 250;
                    case REEF -> 280;
                    case FROST -> 340;
                    case DUNE -> 420;
                };
        int count = l.plane() / density;
        for (int trial = 0, placed = 0; placed < count && trial < count * 8; trial++) {
            int x = rng.nextInt(7 - grid.rx, grid.rx - 6),
                    z = rng.nextInt(7 - grid.rz, grid.rz - 6);
            boolean longSide = rng.nextBoolean();
            int a = longSide ? 4 : 2, b = longSide ? 2 : 4;
            if (!grid.clear(x, z, a + 1, b + 1)) continue;
            String ground = l.material(x, 0, z);
            if (ground.equals("blue_stained_glass")
                    || ground.equals("cyan_stained_glass")
                    || ground.equals("blue_ice")
                    || ground.equals("rooted_dirt")
                    || ground.equals("stone_bricks")
                    || ground.equals("spruce_planks")) continue;
            switch (theme) {
                case DEPOT -> cargo(x, z, a, b);
                case FROST -> floe(x, z, a, b);
                case FORGE -> vent(x, z);
                case GROVE -> wild(x, z);
                case DUNE -> ruin(x, z, a, b);
                case REEF -> coral(x, z);
                case BLOOM -> vendor(x, z, longSide);
                case ARCHIVE -> shelf(x, z, longSide);
            }
            grid.claim(x - a - 1, z - b - 1, x + a + 1, z + b + 1);
            placed++;
        }
    }

    private void cargo(int x, int z, int a, int b) {
        String paint =
                switch (rng.nextInt(4)) {
                    case 0 -> "orange_terracotta";
                    case 1 -> "waxed_oxidized_copper";
                    case 2 -> "blue_terracotta";
                    default -> "gray_concrete";
                };
        int h = rng.nextBoolean() ? 3 : 2;
        for (int s : SIDES) {
            box(x + s * (a - 1), 1, z - b + 1, x + s * (a - 1), h, z + b - 1, paint);
            box(x - a + 1, 1, z + s * (b - 1), x + a - 1, h, z + s * (b - 1), paint);
        }
        box(x - a + 1, h, z - b + 1, x + a - 1, h, z + b - 1, theme.wall);
        for (int i : SIDES)
            for (int k : SIDES) column(x + i * (a - 1), z + k * (b - 1), h, "polished_deepslate");
    }

    private void floe(int x, int z, int a, int b) {
        int height = rng.nextInt(3, 10);
        for (int i = 1 - a; i < a; i++)
            for (int k = 1 - b; k < b; k++) {
                int h = height - 2 * (Math.abs(i) + Math.abs(k)) - rng.nextInt(2);
                if (h < 1) continue;
                column(x + i, z + k, h, i == k ? "blue_ice" : "packed_ice");
                at(x + i, h, z + k, "snow_block");
            }
    }

    private void vent(int x, int z) {
        int h = rng.nextInt(4, 13);
        for (int s : SIDES) {
            box(x + s, 1, z, x + s, h - 1, z, "polished_basalt");
            box(x, 1, z + s, x, h - 1, z + s, theme.wall);
            at(x + s, 3, z, theme.paint);
        }
        disk(x, h, z, 1, "waxed_cut_copper");
        at(x, h, z, WARM);
        for (int i : SIDES) for (int k : SIDES) column(x + i, z + k, 2, theme.wall);
    }

    private void wild(int x, int z) {
        if (rng.nextInt(4) == 0) {
            disk(x, 1, z, 2, "moss_block");
            box(x - 1, 2, z, x + 1, 2, z, "azalea_leaves");
            return;
        }
        int h = rng.nextInt(8, 16);
        String foliage = rng.nextBoolean() ? "jungle_leaves" : "azalea_leaves";
        column(x, z, h, "jungle_log");
        for (int s : SIDES) {
            column(x + s, z, 2, "jungle_log");
            column(x, z + s, 1, "moss_block");
        }
        for (int k = -1; k <= 1; k++) disk(x, h + k, z, k == 0 ? 3 : 2, foliage);
        disk(x, h + 2, z, 1, "flowering_azalea_leaves");
        if (h % 4 == 0) at(x + 1, h - 2, z, WARM);
    }

    private void ruin(int x, int z, int a, int b) {
        int h = rng.nextInt(2, 8);
        for (int i = 1 - a; i < a; i++)
            for (int k = 1 - b; k < b; k++) {
                int u = h - Math.abs(i) - Math.abs(k) - rng.nextInt(2);
                if (u > 0) column(x + i, z + k, u, u > 3 ? "cut_sandstone" : "smooth_sandstone");
            }
        if (h > 4) {
            at(x, h, z, "chiseled_sandstone");
            at(x, h + 1, z, "red_sandstone_slab");
        }
    }

    private void coral(int x, int z) {
        String c =
                switch (rng.nextInt(3)) {
                    case 0 -> "orange_terracotta";
                    case 1 -> "pink_terracotta";
                    default -> "purple_terracotta";
                };
        column(x, z, 5, c);
        for (int s : SIDES) {
            int h = rng.nextInt(2, 6);
            box(x, h, z, x + 2 * s, h, z, c);
            box(x + 2 * s, h, z, x + 2 * s, h + 2, z, c);
            at(x + 2 * s, h + 2, z, h % 2 == 0 ? LIGHT : c);
            column(x, z + s, 2, "prismarine_bricks");
        }
    }

    private void vendor(int x, int z, boolean ew) {
        String cloth = rng.nextBoolean() ? "red_wool" : "orange_wool";
        for (int i = -3; i <= 3; i++) {
            int a = x + (ew ? i : 0), b = z + (ew ? 0 : i);
            int dx = ew ? 0 : 1, dz = ew ? 1 : 0;
            if (Math.abs(i) == 3) column(a, b, 4, BEAM);
            else at(a, 1, b, WOOD);
            box(a - dx, 4, b - dz, a + dx, 4, b + dz, i % 2 == 0 ? cloth : "white_wool");
            if (i == -2) at(a, 3, b, "lantern@hanging");
            if (i == 1) at(a, 2, b, "melon");
        }
    }

    private void shelf(int x, int z, boolean ew) {
        for (int i = -3; i <= 3; i++) {
            int a = x + (ew ? i : 0), b = z + (ew ? 0 : i);
            column(a, b, 3, Math.abs(i) == 3 ? "dark_oak_log" : "bookshelf");
            at(a, 4, b, "dark_oak_slab");
        }
    }
}
