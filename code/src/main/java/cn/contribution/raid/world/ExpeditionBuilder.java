package cn.contribution.raid.world;

import static cn.contribution.raid.world.RaidLayout.Kind.*;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Shared safety envelope, station placement and transition bands. Individual landscapes own their
 * routes.
 */
abstract class ExpeditionBuilder extends MapBrush {
    final int flip;
    private final ArrayList<String> sectors = new ArrayList<>();

    ExpeditionBuilder(RaidLayout l, Random rng, String... rooms) {
        super(l, rng);
        flip = rng.nextBoolean() ? 1 : -1;
        sectors.addAll(List.of(rooms));
        Collections.shuffle(sectors, rng);
    }

    final void build() {
        int r = l.radius();
        for (int x = -r; x <= r; x++)
            for (int z = -r; z <= r; z++) {
                at(x, 0, z, floor(x, z));
                if (Math.abs(x) == r || Math.abs(z) == r) {
                    int span = Math.abs(x) == r ? z : x;
                    int h = span % 9 == 0 ? 8 : 5;
                    box(x, 1, z, x, h, z, theme.wall);
                    at(x, h, z, theme.paint);
                    if (h == 8) at(x, 7, z, LIGHT);
                    if (airy()) box(x, 2, z, x, 4, z, "light_blue_stained_glass");
                }
            }
        landscape();
        for (int s : SIDES)
            for (int b : SIDES) {
                service(s, b);
                reinforcement(s, b);
            }
    }

    void service(int s, int b) {
        trail(44 * s, 13 * b, true);
        trail(15 * s, 34 * b, false);
    }

    void reinforcement(int s, int b) {
        l.post(s * 18, b * 12);
    }

    final void trail(int x, int z, boolean first) {
        at(x, 1, z, "barrel");
        at(x, 0, z, "white_concrete");
        l.site(
                new RaidLayout.Site(
                        new RaidLayout.Spot(x, z),
                        CACHE,
                        first ? "巡检箱" : "运输箱",
                        0,
                        1,
                        first ? RaidLayout.CacheRole.PATROL : RaidLayout.CacheRole.TRANSPORT));
    }

    abstract String floor(int x, int z);

    abstract void landscape();

    boolean airy() {
        return false;
    }

    final void power(int s, int x, int z) {
        power(s, x, z, 1);
    }

    final void power(int s, int x, int z, int h) {
        String name = s < 0 ? "西配电室" : "东配电室";
        l.zone(x, z, name);
        l.site(
                new RaidLayout.Site(
                        new RaidLayout.Spot(x, z),
                        POWER,
                        h == 1 ? name : name + " · 上层",
                        s < 0 ? 1 : 2,
                        h,
                        RaidLayout.CacheRole.STANDARD));
        at(x, h, z, "lodestone");
        for (int i : SIDES) {
            at(x + i, h - 1, z, "yellow_concrete");
            cache(x + 3 * i, z + 3 * i, 1, "配电箱");
        }
        l.sentry(x + 2, z - 2);
    }

    final void core(String title, int dx, int dz) {
        core(title, 0, 0, dx, dz);
    }

    final void core(String title, int cx, int cz, int dx, int dz) {
        l.zone(cx, cz, title);
        at(cx, 1, cz, "crying_obsidian");
        l.site(cx, cz, CORE, "停机核心", 2);
        for (int x : SIDES) for (int z : SIDES) cache(cx + dx * x, cz + dz * z, 2, "主控柜");
    }

    /** Each district has an open entrance and a second, breakable shortcut. */
    final String district(int x, int z, int door, int side) {
        var name = sectors.removeFirst();
        l.zone(x, z, name);
        int sign = rng.nextBoolean() ? 1 : -1;
        cache(x - 3 * sign, z - 2, 0, name + "物资");
        int shelf = x + 3 * sign;
        at(shelf, 1, z + 2, "barrel");
        at(shelf, 0, z + 2, "yellow_concrete");
        l.site(
                new RaidLayout.Site(
                        new RaidLayout.Spot(shelf, z + 2),
                        CACHE,
                        name + "藏品",
                        1,
                        1,
                        RaidLayout.CacheRole.COLLECTION));
        cache(x + 2 * sign, z - 3, 1, name + "备件");
        l.post(x, z + 1);
        for (int i = -1; i <= 1; i++) {
            int a = x + i, b = z + door * side;
            box(a, 1, b, a, 2, b, "spruce_planks");
            l.site(a, b, SHUTTER, "临时封板", 0);
        }
        return name;
    }

    final void loft(int x, int z) {
        at(x, 6, z, "barrel");
        l.site(x, z, LOFT, "高架储物箱", 1);
    }
}
