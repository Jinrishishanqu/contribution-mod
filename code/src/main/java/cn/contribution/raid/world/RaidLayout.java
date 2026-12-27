package cn.contribution.raid.world;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Pure floor plan. Coordinates are offset from a slot's centre, with floor level at y=0. */
public final class RaidLayout {
    public static final int HEIGHT = 19;
    public static final int RADIUS = 53;
    public static final int PATROL_X = 44;

    /** Keep the direct sight line to the desks free for players already in the hub. */
    public static final List<Spot> ARRIVALS =
            List.of(
                    new Spot(0, 4),
                    new Spot(-2, 4),
                    new Spot(2, 4),
                    new Spot(-4, 4),
                    new Spot(4, 4),
                    new Spot(0, 6),
                    new Spot(-2, 6),
                    new Spot(2, 6),
                    new Spot(-4, 6),
                    new Spot(4, 6),
                    new Spot(0, 8),
                    new Spot(-2, 8),
                    new Spot(2, 8),
                    new Spot(-4, 8),
                    new Spot(4, 8));

    public static final List<Spot> ENTRIES =
            List.of(
                    new Spot(-41, 43),
                    new Spot(41, -43),
                    new Spot(-41, -43),
                    new Spot(41, 43),
                    new Spot(-47, 8),
                    new Spot(47, -8));

    public static final List<Spot> COOPERATIVE =
            List.of(
                    ENTRIES.getFirst(),
                    new Spot(-43, 43),
                    new Spot(-39, 43),
                    new Spot(-41, 45),
                    new Spot(-43, 45),
                    new Spot(-39, 45));

    public enum Theme {
        DEPOT(
                "分拣中心",
                "orange_concrete",
                "waxed_oxidized_cut_copper",
                "polished_andesite",
                "barrel"),
        FROST("霜港冷库", "light_blue_concrete", "prismarine_bricks", "smooth_stone", "blue_ice"),
        FORGE(
                "熔芯铸造厂",
                "red_concrete",
                "polished_blackstone_bricks",
                "polished_basalt",
                "blast_furnace");
        public final String title, paint, wall, ground, icon;

        Theme(String title, String paint, String wall, String ground, String icon) {
            this.title = title;
            this.paint = paint;
            this.wall = wall;
            this.ground = ground;
            this.icon = icon;
        }

        public String control() {
            return switch (this) {
                case DEPOT -> "输送带";
                case FROST -> "供暖站";
                case FORGE -> "冷却泵";
            };
        }

        public String effect() {
            return switch (this) {
                case DEPOT -> "在本侧黄黑输送带上疾行";
                case FROST -> "停用本侧冰面迟缓区域";
                case FORGE -> "冷却本侧全部地面岩浆块";
            };
        }

        public static String title(String key) {
            for (var t : values()) if (t.name().equalsIgnoreCase(key)) return t.title;
            return key;
        }
    }

    public enum Kind {
        DESK,
        CACHE,
        POWER,
        CORE,
        EXIT,
        CONTROL,
        LOFT,
        SHUTTER
    }

    public record Spot(int x, int z) {
        public Spot plus(int a, int b) {
            return new Spot(x + a, z + b);
        }

        public double distance(double px, double pz) {
            return Math.hypot(px - x, pz - z);
        }
    }

    public record Site(Spot at, Kind kind, String name, int value) {
        public boolean patrolCache() {
            return kind == Kind.CACHE && Math.abs(at.x()) == PATROL_X;
        }

        public boolean outdoorCache() {
            return patrolCache()
                    || kind == Kind.CACHE
                            && value == 0
                            && Math.abs(at.x()) == 15
                            && Math.abs(at.z()) == 34;
        }
    }

    public record Sector(Spot at, String name) {}

    private final int radius;
    private final int width;
    private final String[] blocks;
    private final Map<Spot, Site> sites = new LinkedHashMap<>();
    private final List<Spot> posts = new ArrayList<>();
    private final List<Sector> zones = new ArrayList<>();
    private final Theme theme;
    private final long seed;

    private RaidLayout(int radius, Theme theme, long seed) {
        this.radius = radius;
        this.width = radius * 2 + 1;
        this.blocks = new String[width * width * HEIGHT];
        this.theme = theme;
        this.seed = seed;
    }

    public static RaidLayout lobby() {
        var l = new RaidLayout(16, Theme.DEPOT, 0);
        new DepotBuilder(l).lobby();
        return l;
    }

    public static RaidLayout create(Theme theme, long seed) {
        var l = new RaidLayout(RADIUS, theme, seed);
        new DepotBuilder(l).field(new Random(seed));
        return l;
    }

    public Theme theme() {
        return theme;
    }

    public long seed() {
        return seed;
    }

    public int radius() {
        return radius;
    }

    public int width() {
        return width;
    }

    public int volume() {
        return blocks.length;
    }

    public Map<Spot, Site> sites() {
        return Collections.unmodifiableMap(sites);
    }

    public List<Spot> posts() {
        return Collections.unmodifiableList(posts);
    }

    public List<Sector> zones() {
        return Collections.unmodifiableList(zones);
    }

    public String region(double x, double z) {
        for (var zone : zones) if (zone.at().distance(x, z) < 13) return zone.name();
        return "环场通道";
    }

    public String material(int i) {
        return blocks[i];
    }

    public int offset(int x, int y, int z) {
        if (Math.abs(x) > radius || Math.abs(z) > radius || y < 0 || y >= HEIGHT)
            throw new IllegalArgumentException(x + "/" + y + "/" + z);
        return (y * width + z + radius) * width + x + radius;
    }

    public String material(int x, int y, int z) {
        return blocks[offset(x, y, z)];
    }

    void set(int x, int y, int z, String id) {
        blocks[offset(x, y, z)] = id;
    }

    void site(int x, int z, Kind k, String title, int value) {
        Spot p = new Spot(x, z);
        if (sites.put(p, new Site(p, k, title, value)) != null)
            throw new IllegalStateException("Overlapping station " + p);
    }

    void post(int x, int z) {
        posts.add(new Spot(x, z));
    }

    void zone(int x, int z, String s) {
        zones.add(new Sector(new Spot(x, z), s));
    }
}
