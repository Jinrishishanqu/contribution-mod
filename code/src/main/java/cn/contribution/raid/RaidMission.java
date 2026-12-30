package cn.contribution.raid;

import cn.contribution.raid.RaidAccount.Kit;
import cn.contribution.raid.RaidRun.Outcome;
import cn.contribution.raid.RaidRun.Report;
import cn.contribution.raid.world.RaidLayout;
import cn.contribution.raid.world.RaidLayout.Kind;
import cn.contribution.raid.world.RaidLayout.Site;
import cn.contribution.raid.world.RaidLayout.Spot;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SplittableRandom;

/**
 * Session rules independent of input devices and the MC tick scheduler. Never accepts client loot.
 */
public final class RaidMission {
    public static final int LIMIT = 30 * 60 * 20;
    public static final int EVAC_TICKS = 15 * 20;

    static int holdTicks(Site gate) {
        return gate.value() == 0 ? EVAC_TICKS : 10 * 20;
    }

    static String hold(Site gate) {
        return "站定 " + holdTicks(gate) / 20 + " 秒";
    }

    static final String EXIT_HINT = "绿环 15 秒 · 通电出口 10 秒";
    private static final List<Goods> SALVAGE =
            Goods.ALL.stream().filter(g -> g.type == Goods.Type.SALVAGE).toList();

    static Goods distinctPart(int tier, Goods first, Goods second) {
        int start = tier == 0 ? 0 : 8;
        for (int i = start; i < start + 3; i++) {
            var g = SALVAGE.get(i);
            if (g != first && g != second) return g;
        }
        throw new IllegalStateException("Expected three distinct parts");
    }

    private static final List<Goods> TROPHIES =
            List.of(Goods.BADGE, Goods.COMPASS, Goods.RECORD, Goods.BLUEPRINT);
    private final Set<Spot> opened = new HashSet<>();

    enum Mining {
        PICK,
        PRESSURE
    }

    private final Map<Spot, Mining> excavated = new HashMap<>();

    boolean dig(Site site) {
        return dig(site, Mining.PICK);
    }

    boolean dig(Site site, Mining method) {
        return buried(site) && method != null && excavated.putIfAbsent(site.at(), method) == null;
    }

    boolean buried(Site site) {
        return site != null
                && site.kind() == Kind.SEAM
                && map.sites().get(site.at()) == site
                && !excavated.containsKey(site.at());
    }

    Goods assay(Site site) {
        return buried(site) ? mineral(map.seed(), site.at()) : null;
    }

    private static Goods mineral(long seed, Spot p) {
        int roll =
                new SplittableRandom(seed + ((long) p.x() << 32) + p.z() + 0xDC8F465CL)
                        .nextInt(100);
        return roll < 40
                ? Goods.HELIX
                : roll < 72 ? Goods.AMBER : roll < 92 ? Goods.GEODE : Goods.CYAN;
    }

    private final Map<Spot, RaidCache> searched = new HashMap<>();
    private final RaidLayout map;
    private final RaidObjective objective;
    private int power;
    private int quietPower;

    boolean alarm(Site site) {
        return switch (site.kind()) {
            case POWER -> (quietPower & site.value()) == 0;
            case CORE -> true;
            case CACHE -> site.value() == 2;
            default -> false;
        };
    }

    record Estimate(Site site, int sale) {}

    Estimate scan(double x, double z) {
        Site best = null;
        int value = -1;
        double nearest = Double.MAX_VALUE;
        for (var site : map.sites().values()) {
            if ((site.kind() != Kind.CACHE && site.kind() != Kind.LOFT)
                    || site.value() > 1
                    || searched.containsKey(site.at())) continue;
            var p = site.at();
            double distance = p.distance(x, z);
            if (distance > 80) continue;
            int sale = RaidCache.estimate(site, sample(site), map.seed());
            if (sale > value || sale == value && distance < nearest) {
                best = site;
                value = sale;
                nearest = distance;
            }
        }
        return best == null ? null : new Estimate(best, value);
    }

    /**
     * Looking up the deterministic original never opens an inventory or starts its reveal timer.
     */
    Goods sample(Site site) {
        return site.role() == RaidLayout.CacheRole.FIELD_KIT
                ? RaidPart.transport(map.theme())
                : loot(map.seed(), site.at(), site.value());
    }

    private boolean offline;
    private int alarms;
    private int controls;
    private boolean bossDown;
    final RaidCast cast;
    private final EnumSet<RaidThreat> defeatedElites = EnumSet.noneOf(RaidThreat.class);

    /** The return value is a single altar unlock edge, not an ordinary hit or a death count. */
    boolean defeated(RaidThreat enemy) {
        if (enemy.theme != map.theme()) throw new IllegalArgumentException("Foreign guardian");
        if (!cast.contains(enemy)) return false;
        if (enemy.boss()) {
            if (bossDown) return false;
            bossDown = true;
            objective.update(this);
            return true;
        }
        return defeatedElites.add(enemy) && elitesDown() == 2;
    }

    boolean down(RaidThreat enemy) {
        return enemy == cast.boss() ? bossDown : defeatedElites.contains(enemy);
    }

    boolean unlocked(Site site) {
        return site.kind() == Kind.TROPHY && (site.value() == 1 ? bossDown : elitesDown() == 2);
    }

    int elitesDown() {
        return defeatedElites.size();
    }

    boolean bossDown() {
        return bossDown;
    }

    public boolean controlled(int direction) {
        return (controls & (direction < 0 ? 1 : 2)) != 0;
    }

    public RaidMission(RaidLayout map) {
        this.map = map;
        cast = RaidCast.draw(map.theme(), map.seed());
        objective = new RaidObjective(map);
        objective.update(this);
    }

    boolean coreReady() {
        return objective.ready();
    }

    List<Site> leads() {
        return objective.next();
    }

    String step() {
        return offline ? "已停机" : objective.step();
    }

    public int power() {
        return power;
    }

    public boolean offline() {
        return offline;
    }

    public int alarms() {
        return alarms;
    }

    public boolean opened(Spot at) {
        return opened.contains(at);
    }

    int walking(Site exit, double x, double z) {
        return map.egress().distance(exit.value(), x, z);
    }

    // Three steps a second, the full hold, and twenty seconds for terrain and a short fight.
    int returnTicks(double x, double z) {
        int best = Integer.MAX_VALUE;
        for (int i = 0; i < 3; i++) {
            var gate = map.exit(i);
            if (enabled(gate))
                best = Math.min(best, holdTicks(gate) + (walking(gate, x, z) + 2) / 3 * 20);
        }
        return Math.max(90 * 20, 20 * 20 + best);
    }

    boolean retreat(int elapsed, double x, double z) {
        return LIMIT - elapsed <= returnTicks(x, z);
    }

    public boolean enabled(Site gate) {
        return gate.kind() == Kind.EXIT && (gate.value() == 0 || (gate.value() & power) != 0);
    }

    public static String need(int value) {
        return switch (value) {
            case 1 -> "西配电室";
            case 2 -> "东配电室";
            default -> "东西两座配电室";
        };
    }

    public String grid() {
        if (offline) return "已停机";
        return switch (power) {
            case 1 -> "西通电";
            case 2 -> "东通电";
            case 3 -> "双路供电";
            default -> "未供电";
        };
    }

    public static final class Pack {
        private final Kit kit;
        // Slots 10..35 of the vanilla inventory. Capacity limits the item count independently
        // of which free cells a player uses for manual placement.
        static final int SLOTS = 26;
        private final Goods[] cargo = new Goods[SLOTS];
        private int count;

        Goods item(int slot) {
            return cargo[slot];
        }

        void set(int slot, Goods value) {
            if (cargo[slot] != null) count--;
            cargo[slot] = value;
            if (value != null) count++;
        }

        int physicalSlot(int index) {
            if (index >= 0)
                for (int i = 0; i < cargo.length; i++)
                    if (cargo[i] != null && index-- == 0) return i;
            return -1;
        }

        private final Set<Goods> used = EnumSet.noneOf(Goods.class);
        private int kills;
        private int stations;
        private int surveyed;
        private int evacuation;
        private Site gate;
        private boolean bypass;
        private Site pausedGate;
        private int savedTicks, reserve;
        private int resumed, parts, partsValue;

        void spent(Goods part) {
            parts++;
            partsValue += part.sale;
        }

        int parts() {
            return parts;
        }

        int partsValue() {
            return partsValue;
        }

        int resumed() {
            return resumed;
        }

        boolean bypass() {
            return bypass;
        }

        boolean stub() {
            return reserve > 0 && pausedGate == null;
        }

        int grace() {
            return pausedGate == null ? 0 : reserve + 1;
        }

        boolean prime(RaidPart part) {
            if (part == RaidPart.BYPASS && !bypass) {
                bypass = true;
                return true;
            }
            if (part == RaidPart.PASS && reserve == 0 && pausedGate == null && gate == null) {
                reserve = 100;
                return true;
            }
            return false;
        }

        // One 100-tick allowance per part. A transient landing must not use up the entire pass.
        // Exactly 100 ticks off the pad may be followed by an immediate return; tick 101 expires.
        private void stepAway() {
            if (gate != null && reserve > 0) {
                pausedGate = gate;
                savedTicks = evacuation;
            }
            if (pausedGate != null && --reserve < 0) cancel();
            gate = null;
            evacuation = 0;
        }

        private void arrive(Site site) {
            if (pausedGate == site) {
                evacuation = savedTicks;
                pausedGate = null;
                savedTicks = 0;
                resumed++;
            } else if (gate != null || pausedGate != null) {
                cancel();
            }
            gate = site;
        }

        private boolean core;

        public Pack(Kit kit) {
            this.kit = kit;
        }

        public Kit kit() {
            return kit;
        }

        public List<Goods> cargo() {
            return Arrays.stream(cargo).filter(Objects::nonNull).toList();
        }

        public boolean full() {
            return count >= kit.capacity();
        }

        public int size() {
            return count;
        }

        public int kills() {
            return kills;
        }

        int surveyed() {
            return surveyed;
        }

        int stations() {
            return stations;
        }

        public boolean core() {
            return core;
        }

        public int value() {
            int total = 0;
            for (var item : cargo) if (item != null) total += item.sale;
            return total;
        }

        public void killed() {
            kills++;
        }

        public boolean consume(Goods item) {
            return item.type == Goods.Type.TOOL && kit.items().contains(item) && used.add(item);
        }

        public boolean discard(int index) {
            int slot = physicalSlot(index);
            if (slot < 0) return false;
            set(slot, null);
            return true;
        }

        public int evacuation() {
            return evacuation;
        }

        public void cancel() {
            if (gate != null || pausedGate != null) reserve = 0;
            pausedGate = null;
            savedTicks = 0;
            gate = null;
            evacuation = 0;
        }

        public Report extract() {
            if (gate == null || evacuation < holdTicks(gate))
                throw new IllegalStateException("Evacuation incomplete");
            int bonus = Math.min(100, kills * 5) + stations * 25 + (core ? 70 : 0);
            return new Report(
                    Outcome.EXTRACTED,
                    cargo(),
                    used,
                    bonus,
                    gate.name()
                            + "撤离 · "
                            + kills
                            + " 击倒 · 带回 "
                            + count
                            + " 件（可售 "
                            + value()
                            + "）"
                            + (bonus == 0 ? "" : " · 行动奖励 +" + bonus));
        }
    }

    /** Coordinates are measured from the middle of the gate's floor tile. */
    public boolean evacuate(Pack pack, Site site, boolean inside) {
        if (!inside || site == null || map.sites().get(site.at()) != site || !enabled(site)) {
            pack.stepAway();
            return false;
        }
        if (pack.gate != site) pack.arrive(site);
        return ++pack.evacuation >= holdTicks(site);
    }

    public record Find(boolean changed, String text) {
        private static Find hint(String text) {
            return new Find(false, text);
        }
    }

    public Find interact(Pack pack, Site site) {
        if (site == null || map.sites().get(site.at()) != site) return Find.hint("无效位置");
        if (opened(site.at())) return Find.hint("这里已经处理过了");
        switch (site.kind()) {
            case POWER -> {
                power |= site.value();
                objective.update(this);
                pack.stations++;
                if (pack.bypass) {
                    quietPower |= site.value();
                    pack.bypass = false;
                } else alarms++;
                opened.add(site.at());
                return new Find(
                        true,
                        site.name()
                                + "已通电 · "
                                + map.exit(site.value()).name()
                                + (alarm(site) ? "可撤离 · 增援接近" : "可撤离 · 旁路接线未触警"));
            }
            case CONTROL -> {
                controls |= site.value() < 0 ? 1 : 2;
                objective.update(this);
                opened.add(site.at());
                return new Find(true, site.name() + "已启动 · " + map.theme().effect());
            }
            case TROPHY, CORE, CACHE, LOFT, SEAM -> {
                return Find.hint("打开容器后取出想带走的物资");
            }
            case EXIT -> {
                return Find.hint(
                        enabled(site) ? "在绿垫上" + hold(site) + "撤离" : "需要接通" + need(site.value()));
            }
            case SHUTTER -> {
                opened.add(site.at());
                return new Find(true, "拆除封板 · 通道已开");
            }
            default -> {
                return Find.hint("前往调度台出发");
            }
        }
    }

    String lockReason(Site site) {
        if (site == null || map.sites().get(site.at()) != site || !RaidCache.searchable(site))
            return "无效容器";
        if (buried(site)) return "持探层镐右键鉴定、长按左键精采，或在携行袋用液压开矿";
        if (site.kind() == Kind.TROPHY && !unlocked(site))
            return site.value() == 1 ? "先击败本场首领" : "精英已击败 " + elitesDown() + "/2 · 在东西电源附近寻找";
        if ((site.kind() == Kind.CORE || site.kind() != Kind.TROPHY && site.value() == 2)
                && !coreReady()) return "尚未解锁 · " + step();
        return "";
    }

    RaidCache search(Site site, int tick) {
        if (!lockReason(site).isEmpty()) return null;
        return searched.computeIfAbsent(
                site.at(),
                unused -> {
                    Goods prize =
                            switch (site.kind()) {
                                case TROPHY ->
                                        (site.value() == 1 ? cast.boss() : cast.west()).relic;
                                case SEAM -> mineral(map.seed(), site.at());
                                case CORE -> coreRelic(map.theme());
                                case LOFT, CACHE -> sample(site);
                                default -> throw new IllegalArgumentException("Not a cache");
                            };
                    return new RaidCache(
                            site,
                            prize,
                            map.seed(),
                            tick,
                            excavated.get(site.at()) != Mining.PRESSURE);
                });
    }

    /**
     * One atomic server action. Neither opening the screen nor hovering an item grants anything.
     * Original objective items keep their identity even if moved within the barrel.
     */
    Find transfer(Pack bag, RaidCache cache, int source, int target) {
        if (cache == null
                || searched.get(cache.site.at()) != cache
                || !cache.valid(source)
                || !cache.valid(target)) return Find.hint("位置不可用");
        boolean crosses = (source < RaidCache.SLOTS) != (target < RaidCache.SLOTS);
        int chest = source < RaidCache.SLOTS ? source : target;
        Goods incoming = crosses ? cache.item(bag, chest) : null;
        boolean claim = incoming != null && chest == cache.primary();
        if (!cache.exchange(bag, source, target))
            return Find.hint(bag.full() ? "携行袋已满，可以交换或放回物品" : "该格已变化");
        if (claim) {
            Site site = cache.site;
            opened.add(site.at());
            if (site.surveyCache()) bag.surveyed++;
            if (site.kind() == Kind.CORE) {
                offline = true;
                bag.core = true;
                alarms++;
            } else if (site.kind() == Kind.CACHE && site.value() == 2) alarms++;
            if (objective.relevant(site)) objective.update(this);
        }
        String action = !crosses ? "已整理" : incoming == null ? "已放回" : "取出 " + incoming.title;
        return new Find(
                true, action + " · 携行 " + bag.size() + "/" + bag.kit().capacity() + " · 撤离后入库");
    }

    static Goods coreRelic(RaidLayout.Theme theme) {
        return switch (theme) {
            case DEPOT -> Goods.BADGE;
            case FORGE -> Goods.RECORD;
            case FROST -> Goods.COMPASS;
            case GROVE -> Goods.SEED;
            case DUNE -> Goods.SUN;
            case REEF -> Goods.PEARL;
            case BLOOM -> Goods.LETTER;
            case ARCHIVE -> Goods.ATLAS;
        };
    }

    // Resolve immutable source labels once, after the enemy and loot tables are initialized.
    private static final class Sources {
        static final List<String> LABELS =
                Goods.ALL.stream().map(RaidMission::describeSource).toList();
    }

    static String source(Goods g) {
        return Sources.LABELS.get(g.ordinal());
    }

    private static String describeSource(Goods g) {
        if (g.price > 0)
            return "战备补给 · "
                    + g.price
                    + " 战备点"
                    + (g.type == Goods.Type.TOOL ? "，各类物资桶和矿藏也有机会" : "，主控柜也有机会");
        for (var enemy : RaidThreat.values()) {
            if (enemy.relic == g)
                return enemy.theme.title
                        + (enemy.boss() ? " · 击败" + enemy.title + "后取西台" : " · 击败两名精英后取东台");
        }
        if (g.mineral()) return "聚落矿藏 · 探层镐或液压开矿";
        if (g == Goods.BLUEPRINT) return "任意场地主控柜";
        for (var theme : RaidLayout.Theme.values())
            if (coreRelic(theme) == g)
                return theme.title + " · 停机核心" + (TROPHIES.contains(g) ? "，各图主控柜也有机会" : "");
        int i = SALVAGE.indexOf(g);
        if (i < 0) throw new IllegalArgumentException("Missing source " + g);
        if (i < 8) return "普通桶 · 中级桶、主控柜与矿藏副格";
        if (i < 11) return "普通或中级桶 · 主控柜与矿藏副格";
        if (i < 20) return "中级桶或高架桶 · 主控柜副格";
        if (i < 22) return "中级物资桶、高架桶或主控柜";
        return "主控柜";
    }

    /**
     * Each barrel rolls once from its own coordinate. Neither click order nor retries reroll it.
     */
    public static Goods loot(long seed, Spot at, int tier) {
        // Keep both signed coordinates intact. Combining axis products with XOR made the
        // two opposite lofts share a roll for every map, even when the opening order changed.
        long position = ((long) at.x() << 32) | Integer.toUnsignedLong(at.z());
        var rng = new SplittableRandom(seed + position);
        int p = rng.nextInt(100);
        if (tier == 2 && p < 15) return TROPHIES.get(rng.nextInt(4));
        if (tier == 2 && p < 27) return Goods.BLUEPRINT;
        if (tier == 1 && p < 6) return Goods.BANDAGE;
        return switch (tier) {
            case 0 -> SALVAGE.get(rng.nextInt(0, 11));
            case 1 -> SALVAGE.get(rng.nextInt(8, 22));
            case 2 -> SALVAGE.get(rng.nextInt(20, SALVAGE.size()));
            default -> throw new IllegalArgumentException();
        };
    }
}
