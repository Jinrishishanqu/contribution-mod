package cn.contribution.raid.world;

import cn.contribution.raid.world.RaidLayout.Spot;

/** Deliberate sightlines and collision features in a 15 by 15 pocket at the boss's home. */
final class EncounterGround {
    private final RaidLayout map;
    private final Spot origin;

    private EncounterGround(RaidLayout map) {
        this.map = map;
        origin = map.boss();
    }

    static void build(RaidLayout map) {
        new EncounterGround(map).shape();
    }

    private void shape() {
        switch (map.theme()) {
            case DEPOT -> {
                // Two solid buffers. The north/south track is still clear for an unbroken rush.
                for (int sign : MapBrush.SIDES) {
                    for (int k = -1; k <= 1; k++) {
                        stack(
                                sign * 5,
                                k,
                                "black_concrete",
                                k == 0 ? "black_concrete" : "yellow_concrete",
                                "waxed_cut_copper");
                        for (int x = 1; x < 5; x++)
                            floor(x * sign, k, k == 0 ? "black_concrete" : "yellow_terracotta");
                    }
                }
            }
            case BLOOM -> {
                // Offset the screens so a player can break sight from either approach.
                for (int sign : MapBrush.SIDES) {
                    int z = sign * 3;
                    for (int x = 2; x <= 4; x++)
                        stack(sign * x, z, "dark_oak_planks", "white_terracotta", "cherry_planks");
                    stack(
                            2 * sign,
                            z + sign,
                            "dark_oak_planks",
                            "red_terracotta",
                            "dark_oak_planks");
                }
            }
            case FROST -> {
                // Dry crossways split the ice. The encounter's live trap uses a separate outline.
                for (int x = -6; x <= 6; x++)
                    for (int z = -6; z <= 6; z++) {
                        if (Math.abs(x) < 2 || Math.abs(z) < 2 || Math.abs(x) + Math.abs(z) > 9)
                            continue;
                        floor(x, z, Math.abs(x) == 4 ? "spruce_planks" : "blue_ice");
                    }
            }
            case FORGE -> {
                for (int i : MapBrush.SIDES) {
                    for (int z = -4; z <= 3; z++)
                        floor(2 * i, z, (z & 1) == 0 ? "waxed_cut_copper" : "polished_blackstone");
                    stack(i * 3, -4, "polished_blackstone", "waxed_cut_copper", "shroomlight");
                }
            }
            case GROVE -> {
                // Keep the center of the trunk open for a return trip to a sprout.
                for (int x = -2; x <= 2; x++)
                    for (int z = -5; z <= 4; z++)
                        if (Math.abs(x) == 2 || Math.floorMod(x + z, 4) == 0)
                            floor(x, z, Math.abs(x) == 2 ? "rooted_dirt" : "moss_block");
            }
            case DUNE -> {
                // Offset pillars allow a short arc around the shield. Never seal the side aisles.
                for (int i : MapBrush.SIDES) {
                    stack(i * 3, -3 * i, "cut_sandstone", "smooth_sandstone", "chiseled_sandstone");
                    for (int z = -4; z <= 4; z++) floor(i * 2, z, "smooth_red_sandstone");
                }
            }
            case REEF -> {
                for (int x = -7; x <= 7; x++)
                    for (int z = -7; z <= 7; z++) {
                        int square = x * x + z * z;
                        if (square < 4) floor(x, z, "pearlescent_froglight");
                        else if (square >= 42 && square <= 49) floor(x, z, "dark_prismarine");
                    }
            }
            case ARCHIVE -> {
                // Straight aisles for lining up a reflected cross, diagonal lanes for evasion.
                for (int i = -6; i <= 6; i++) {
                    floor(i, 0, "waxed_cut_copper");
                    floor(0, i, "waxed_cut_copper");
                    if (i != 0) {
                        floor(i, i, "polished_diorite");
                        floor(i, -i, "polished_diorite");
                    }
                }
            }
        }
    }

    private void floor(int dx, int dz, String material) {
        var p = origin.plus(dx, dz);
        if (map.sites().containsKey(p) || map.material(p.x(), 1, p.z()) != null) return;
        var old = map.material(p.x(), 0, p.z());
        if (old != null && !old.equals("magma_block") && !old.startsWith("waxed_chiseled_copper"))
            map.set(p.x(), 0, p.z(), material);
    }

    private void stack(int dx, int dz, String foot, String middle, String top) {
        var p = origin.plus(dx, dz);
        if (map.sites().containsKey(p) || map.material(p.x(), 0, p.z()) == null) return;
        for (int y = 1; y <= 3; y++) if (map.material(p.x(), y, p.z()) != null) return;
        map.set(p.x(), 1, p.z(), foot);
        map.set(p.x(), 2, p.z(), middle);
        map.set(p.x(), 3, p.z(), top);
    }
}
