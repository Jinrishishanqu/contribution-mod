package cn.contribution.raid.world;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Pure floor plan. Coordinates are offset from a slot's centre, with floor level at y=0. */
public final class RaidLayout {
    public static final int HEIGHT = 19;
    static final int LANDMARK_RADIUS = 53;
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

    public static final List<Spot> ENTRIES = FieldPlan.of(Theme.DEPOT).drops();
    public static final List<Spot> COOPERATIVE = teamAt(ENTRIES.getFirst());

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
                "blast_furnace"),
        GROVE("雨冠遗庭", "lime_concrete", "mossy_stone_bricks", "moss_block", "flowering_azalea"),
        DUNE(
                "余晖王陵",
                "orange_terracotta",
                "cut_sandstone",
                "smooth_sandstone",
                "chiseled_sandstone"),
        REEF("镜潮环宫", "cyan_concrete", "dark_prismarine", "prismarine", "nautilus_shell"),
        BLOOM("绯灯古镇", "red_terracotta", "dark_oak_planks", "andesite", "cherry_sapling"),
        ARCHIVE("星轨书库", "purple_concrete", "polished_tuff", "tuff_bricks", "enchanted_book");
        public final String title, paint, wall, ground, icon;

        Theme(String title, String paint, String wall, String ground, String icon) {
            this.title = title;
            this.paint = paint;
            this.wall = wall;
            this.ground = ground;
            this.icon = icon;
        }

        public FieldPlan field() {
            return FieldPlan.of(this);
        }

        public List<Site> gates() {
            return field().gates();
        }

        public String control() {
            return switch (this) {
                case DEPOT -> "输送带";
                case FROST -> "供暖站";
                case FORGE -> "冷却泵";
                case GROVE -> "风种台";
                case DUNE -> "日轮锁";
                case REEF -> "引潮台";
                case BLOOM -> "巡夜灯";
                case ARCHIVE -> "索引台";
            };
        }

        public String effect() {
            return switch (this) {
                case DEPOT -> "在本侧黄黑输送带和黄陶货轨上疾行";
                case FROST -> "停用本侧冰面迟缓区域";
                case FORGE -> "冷却本侧岩浆，启泵减慢蓄热，双泵切断连击";
                case GROVE -> "本侧跳跃增强并缓降，电源在树桥上";
                case DUNE -> "打开本侧陵墙和外廊的金门";
                case REEF -> "本侧蓝玻璃潮道由减速转为加速";
                case BLOOM -> "本侧巷道内的近处守卫间歇发光";
                case ARCHIVE -> "给本侧未搜的物资桶点亮索引灯";
            };
        }

        public String approach() {
            return switch (this) {
                case DEPOT -> "分拣车间 · 运输箱";
                case FROST -> "横渡冰盆 · 登船夺桥";
                case FORGE -> "三线折返 · 破舱穿墙";
                case GROVE -> "树冠吊桥 · 林下绕行";
                case DUNE -> "阶梯陵墓 · 密道侧袭";
                case REEF -> "双环潮道 · 珊瑚掩体";
                case BLOOM -> "灯笼长街 · 屋顶伏击";
                case ARCHIVE -> "书墙拼接 · 白楣通行";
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
        TROPHY,
        LOFT,
        SHUTTER,
        SEAM
    }

    public record Spot(int x, int z) {
        public Spot plus(Spot offset) {
            return plus(offset.x, offset.z);
        }

        public Spot plus(int a, int b) {
            return new Spot(x + a, z + b);
        }

        public double distance(double px, double pz) {
            return Math.hypot(px - x, pz - z);
        }
    }

    public enum CacheRole {
        STANDARD,
        PATROL,
        TRANSPORT,
        SURVEY,
        COLLECTION,
        FIELD_KIT
    }

    public record Site(Spot at, Kind kind, String name, int value, int height, CacheRole role) {
        public Site(Spot at, Kind kind, String name, int value) {
            this(
                    at,
                    kind,
                    name,
                    value,
                    kind == Kind.LOFT ? 6 : kind == Kind.EXIT ? 0 : 1,
                    CacheRole.STANDARD);
        }

        public boolean raised() {
            return height > 1 && kind != Kind.LOFT;
        }

        public boolean surveyCache() {
            return role == CacheRole.SURVEY;
        }

        public boolean patrolCache() {
            return role == CacheRole.PATROL;
        }

        public boolean outdoorCache() {
            return patrolCache() || role == CacheRole.TRANSPORT || role == CacheRole.FIELD_KIT;
        }
    }

    public record Sector(Spot at, String name) {}

    public record Link(Spot from, Spot to) {
        public Link {
            if ((from.x() == to.x()) == (from.z() == to.z()))
                throw new IllegalArgumentException("Expected an axial street");
        }

        public boolean horizontal() {
            return from.z() == to.z();
        }

        public int length() {
            return Math.abs(to.x() - from.x()) + Math.abs(to.z() - from.z());
        }

        public Spot along(int distance) {
            return from.plus(
                    distance * Integer.signum(to.x() - from.x()),
                    distance * Integer.signum(to.z() - from.z()));
        }
    }

    private final List<Link> streets = new ArrayList<>();
    private final Map<Spot, Spot> folds = new LinkedHashMap<>();
    private final List<Spot> seals = new ArrayList<>();

    void connect(Link link) {
        streets.add(link);
    }

    void fold(Spot a, Spot b) {
        folds.put(a, b);
        folds.put(b, a);
    }

    void seal(Spot a) {
        seals.add(a);
    }

    public List<Link> streets() {
        return Collections.unmodifiableList(streets);
    }

    public Map<Spot, Spot> folds() {
        return Collections.unmodifiableMap(folds);
    }

    public List<Spot> seals() {
        return Collections.unmodifiableList(seals);
    }

    private final java.util.Set<Spot> pads = new java.util.LinkedHashSet<>();

    void socket(Spot at) {
        if (!pads.add(at)) throw new IllegalStateException("Duplicate socket " + at);
        set(at.x(), 0, at.z(), "waxed_chiseled_copper");
    }

    public java.util.Set<Spot> pads() {
        return Collections.unmodifiableSet(pads);
    }

    private final Site[] gates = new Site[3];
    private Spot core;
    private ExitPaths egress;

    public ExitPaths egress() {
        if (egress == null) throw new IllegalStateException("No gates in the hub");
        return egress;
    }

    private final List<Spot> contested, cooperative;

    /** Entry order is intentionally different in each map, while allies land together. */
    public List<Spot> entries(boolean versus) {
        return versus ? contested : cooperative;
    }

    public Site exit(int cost) {
        return gates[cost];
    }

    public Spot centre() {
        return core;
    }

    public Spot boss() {
        return core.plus(0, -4);
    }

    public Spot altar(boolean boss) {
        return core.plus(boss ? -4 : 4, 0);
    }

    private final int radiusX, radiusZ, width, plane;
    // Palette zero means air. Eight bits keep even the largest four arenas bounded.
    private final byte[] blocks;
    private static final int HALF = FieldPlan.MAX_RADIUS >> 4, SPAN = HALF * 2 + 1;
    // One conservative bit per planned Y layer in each 16x16 chunk. Clearing a block
    // never clears a bit: it may add a scan, but cannot hide another planned block.
    private final int[] layers = new int[SPAN * SPAN];

    public boolean isHub() {
        return radiusX == 16;
    }

    int layers(int chunkX, int chunkZ) {
        return layers[(chunkZ + HALF) * SPAN + chunkX + HALF];
    }

    private void markLayer(int x, int y, int z) {
        layers[(((z + 8) >> 4) + HALF) * SPAN + ((x + 8) >> 4) + HALF] |= 1 << y;
    }

    int materialCode(int x, int y, int z) {
        return Byte.toUnsignedInt(blocks[offset(x, y, z)]);
    }

    String materialName(int code) {
        return palette[code];
    }

    private final Map<String, Byte> codes = new HashMap<>();
    private final String[] palette = new String[256];
    private final Map<Spot, Site> sites = new LinkedHashMap<>();
    private final List<Spot> posts = new ArrayList<>();
    private final List<Sector> zones = new ArrayList<>();
    private final List<Sector> outposts = new ArrayList<>();
    private final Theme theme;
    private final long seed;

    private RaidLayout(int x, int z, Theme theme, long seed) {
        this.radiusX = x;
        this.radiusZ = z;
        this.width = x * 2 + 1;
        this.plane = width * (z * 2 + 1);
        this.blocks = new byte[plane * HEIGHT];
        this.theme = theme;
        this.seed = seed;
        var drops = theme.field().drops();
        var shuffled = new ArrayList<>(drops);
        Collections.shuffle(shuffled, new Random(seed ^ 0x2ED4369CAL));
        contested = List.copyOf(shuffled);
        cooperative = teamAt(contested.getFirst());
    }

    private static List<Spot> teamAt(Spot lead) {
        int dz = lead.z() >= 0 ? 2 : -2;
        return List.of(
                lead,
                lead.plus(-2, 0),
                lead.plus(2, 0),
                lead.plus(0, dz),
                lead.plus(-2, dz),
                lead.plus(2, dz));
    }

    public static RaidLayout lobby() {
        var l = new RaidLayout(16, 16, Theme.DEPOT, 0);
        new DepotBuilder(l).lobby();
        return l;
    }

    public static RaidLayout create(Theme theme, long seed) {
        var plan = theme.field();
        var result = new RaidLayout(plan.radiusX(), plan.radiusZ(), theme, seed);
        var l = new RaidLayout(LANDMARK_RADIUS, LANDMARK_RADIUS, theme, seed);
        var random = new Random(seed);
        switch (theme) {
            case DEPOT -> new DepotBuilder(l).field(random);
            case FROST -> new FrozenPort(l, random).build();
            case FORGE -> new BlastWorks(l, random).build();
            case GROVE -> new CrownGarden(l, random).build();
            case DUNE -> new SunTemple(l, random).build();
            case REEF -> new TidePalace(l, random).build();
            case BLOOM -> new LanternTown(l, random).build();
            case ARCHIVE -> new StarArchive(l, random).build();
        }
        // The original compact encounter is one neighbourhood, with four open edges.
        // The outer pass adds independent routes, settlements and opportunities to extract.
        l.trophy(1, "首领遗物");
        l.trophy(2, "精英遗物");
        EncounterGround.build(l);
        new FieldBuilder(result).build(l);
        ExitBeacons.place(result);
        FieldFixtures.place(result);
        result.egress = new ExitPaths(result);
        return result;
    }

    private void trophy(int type, String name) {
        Spot p = altar(type == 1);
        set(p.x(), 0, p.z(), "gilded_blackstone");
        set(p.x(), 1, p.z(), "chiseled_polished_blackstone");
        site(p.x(), p.z(), Kind.TROPHY, name, type);
    }

    public Theme theme() {
        return theme;
    }

    public long seed() {
        return seed;
    }

    public int radius() {
        return Math.max(radiusX, radiusZ);
    }

    public int radiusX() {
        return radiusX;
    }

    public int radiusZ() {
        return radiusZ;
    }

    public int plane() {
        return plane;
    }

    public int depth() {
        return radiusZ * 2 + 1;
    }

    public Spot local(int x, int z) {
        return theme.field().landmark().plus(x, z);
    }

    public List<Sector> outposts() {
        return Collections.unmodifiableList(outposts);
    }

    void outpost(int x, int z, String name) {
        outposts.add(new Sector(new Spot(x, z), name));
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

    /**
     * Select patrol homes once. Leave a protected approach to every drop and to the public gate.
     */
    public List<Spot> patrols(int players) {
        int inner = Math.min(6, players + 1);
        var patrol = new ArrayList<Spot>(posts.subList(2, 2 + inner));
        int wanted = 3 + 2 * players;
        // Connected streets are built first. Using that order concentrated all solo patrols
        // on the first street and placed guards directly on every northern archive portal.
        var candidates = new ArrayList<>(outposts);
        var rng = new Random(seed ^ 0x5E471E5BL);
        Collections.shuffle(candidates, rng);
        for (var site : candidates) {
            var p = site.at();
            if (folds.containsKey(p)) {
                // Watch the doorway. Only living entities actually on a pad should block it.
                int dz = rng.nextBoolean() ? 8 : -8;
                p = p.plus(0, dz);
                if (!safeHome(p)) p = site.at().plus(0, -dz);
            }
            if (!safeHome(p)) continue;
            patrol.add(p);
            if (patrol.size() >= wanted) break;
        }
        return List.copyOf(patrol);
    }

    private boolean safeHome(Spot p) {
        if (sites.containsKey(p)
                || pads.contains(p)
                || material(p.x, 1, p.z) != null
                || material(p.x, 2, p.z) != null) return false;
        if (exit(0).at().distance(p.x, p.z) < 22) return false;
        for (var drop : contested) if (drop.distance(p.x, p.z) < 28) return false;
        return true;
    }

    public String region(double x, double z) {
        for (var zone : zones) if (zone.at().distance(x, z) < 13) return zone.name();
        for (var outer : outposts) if (outer.at().distance(x, z) < 17) return outer.name();
        return switch (theme) {
            case GROVE -> "林荫小径";
            case DUNE -> "流沙古道";
            case REEF -> "潮汐环道";
            case BLOOM -> "灯市长街";
            case ARCHIVE -> "黄铜回廊";
            default -> "环场通道";
        };
    }

    public String material(int i) {
        return palette[Byte.toUnsignedInt(blocks[i])];
    }

    public int offset(int x, int y, int z) {
        if (Math.abs(x) > radiusX || Math.abs(z) > radiusZ || y < 0 || y >= HEIGHT)
            throw new IllegalArgumentException(x + "/" + y + "/" + z);
        return y * plane + (z + radiusZ) * width + x + radiusX;
    }

    public String material(int x, int y, int z) {
        return material(offset(x, y, z));
    }

    void set(int x, int y, int z, String id) {
        blocks[offset(x, y, z)] = code(id);
        if (id != null) markLayer(x, y, z);
    }

    private byte code(String id) {
        if (id == null) return 0;
        var existing = codes.get(id);
        if (existing != null) return existing;
        int index = codes.size() + 1;
        if (index >= palette.length) throw new IllegalStateException("Field palette exhausted");
        codes.put(id, (byte) index);
        palette[index] = id;
        return (byte) index;
    }

    /**
     * Copy only the open interior, translating all functional coordinates along with the blocks.
     */
    void placeLandmark(RaidLayout src) {
        var plan = theme.field();
        var anchor = plan.landmark();
        byte[] translate = new byte[src.palette.length];
        for (int i = 1; i <= src.codes.size(); i++) translate[i] = code(src.palette[i]);
        for (int y = 0; y < HEIGHT; y++) {
            for (int z = 1 - LANDMARK_RADIUS; z < LANDMARK_RADIUS; z++) {
                int from = src.offset(1 - LANDMARK_RADIUS, y, z);
                int to = offset(anchor.x + 1 - LANDMARK_RADIUS, y, anchor.z + z);
                for (int i = 0; i < src.width - 2; i++) {
                    blocks[to + i] = translate[Byte.toUnsignedInt(src.blocks[from + i])];
                    if (blocks[to + i] != 0)
                        markLayer(anchor.x + 1 - LANDMARK_RADIUS + i, y, anchor.z + z);
                }
            }
        }
        for (var s : src.sites.values()) {
            Spot at = s.at.plus(anchor);
            if (s.kind == plan.remote()) {
                set(at.x, s.height, at.z, "sea_lantern");
                continue;
            }
            site(new Site(at, s.kind, s.name, s.value, s.height, s.role));
        }
        for (int i = 0; i < src.posts.size(); i++) {
            var pos = src.posts.get(i).plus(anchor);
            if (plan.remote() == Kind.POWER && i < 2)
                pos = (i == 0 ? plan.west() : plan.east()).plus(2, -2);
            posts.add(pos);
        }
        for (var z : src.zones) {
            if (plan.remote() == Kind.POWER && z.name.contains("配电")) continue;
            zones.add(new Sector(z.at.plus(anchor), z.name));
        }
    }

    void site(int x, int z, Kind k, String title, int value) {
        site(new Site(new Spot(x, z), k, title, value));
    }

    void site(Site site) {
        var p = site.at();
        if (sites.putIfAbsent(p, site) != null)
            throw new IllegalStateException("Overlapping sites " + theme + " " + site);
        if (site.kind() == Kind.EXIT) gates[site.value()] = site;
        if (site.kind() == Kind.CORE) core = p;
    }

    // Keep the patrols in build order, but put the west/east power sentries first.
    void sentry(int x, int z) {
        posts.add(x < 0 || posts.isEmpty() ? 0 : 1, new Spot(x, z));
    }

    public Spot reinforcement(Spot target) {
        int index = (target.x() < 0 ? 0 : 2) + (target.z() < 0 ? 0 : 1);
        return posts.get(posts.size() - 4 + index);
    }

    void post(int x, int z) {
        posts.add(new Spot(x, z));
    }

    void zone(int x, int z, String s) {
        zones.add(new Sector(new Spot(x, z), s));
    }
}
