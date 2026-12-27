package cn.contribution.raid;

import cn.contribution.raid.RaidAccount.Kit;
import cn.contribution.raid.RaidRun.Outcome;
import cn.contribution.raid.RaidRun.Report;
import cn.contribution.raid.world.RaidLayout;
import cn.contribution.raid.world.RaidLayout.Kind;
import cn.contribution.raid.world.RaidLayout.Site;
import cn.contribution.raid.world.RaidLayout.Spot;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;

/**
 * Session rules independent of input devices and the MC tick scheduler. Never accepts client loot.
 */
public final class RaidMission {
    public static final int LIMIT = 12 * 60 * 20;
    public static final int EVAC_TICKS = 100;
    private static final List<Goods> SALVAGE =
            Arrays.stream(Goods.values()).filter(g -> g.type == Goods.Type.SALVAGE).toList();
    private static final List<Goods> TROPHIES =
            List.of(Goods.BADGE, Goods.COMPASS, Goods.RECORD, Goods.BLUEPRINT);
    private final Set<Spot> opened = new HashSet<>();
    private final RaidLayout map;
    private int power;
    private boolean offline;
    private int alarms;
    private int controls;

    public boolean controlled(int direction) {
        return (controls & (direction < 0 ? 1 : 2)) != 0;
    }

    public RaidMission(RaidLayout map) {
        this.map = map;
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
        return switch (power) {
            case 1 -> "西通电";
            case 2 -> "东通电";
            case 3 -> offline ? "已停机" : "双路供电";
            default -> "未供电";
        };
    }

    public static final class Pack {
        private final Kit kit;
        private final List<Goods> cargo = new ArrayList<>();
        private final Set<Goods> used = EnumSet.noneOf(Goods.class);
        private int kills;
        private int stations;
        private int evacuation;
        private Site gate;
        private boolean core;

        public Pack(Kit kit) {
            this.kit = kit;
        }

        public Kit kit() {
            return kit;
        }

        public List<Goods> cargo() {
            return List.copyOf(cargo);
        }

        public boolean full() {
            return cargo.size() >= kit.capacity();
        }

        public int size() {
            return cargo.size();
        }

        public int kills() {
            return kills;
        }

        int stations() {
            return stations;
        }

        public boolean core() {
            return core;
        }

        public int value() {
            return cargo.stream().mapToInt(g -> g.sale).sum();
        }

        public void killed() {
            kills++;
        }

        public boolean consume(Goods item) {
            return item.type == Goods.Type.TOOL && kit.items().contains(item) && used.add(item);
        }

        public boolean discard(int index) {
            if (index < 0 || index >= cargo.size()) return false;
            cargo.remove(index);
            return true;
        }

        public int evacuation() {
            return evacuation;
        }

        public void cancel() {
            gate = null;
            evacuation = 0;
        }

        public Report extract() {
            if (evacuation < EVAC_TICKS || gate == null)
                throw new IllegalStateException("Evacuation incomplete");
            int bonus = Math.min(100, kills * 5) + stations * 25 + (core ? 70 : 0);
            return new Report(
                    Outcome.EXTRACTED,
                    cargo,
                    used,
                    bonus,
                    gate.name()
                            + "撤离 · "
                            + kills
                            + " 击倒 · 带回 "
                            + cargo.size()
                            + " 件（可售 "
                            + value()
                            + "）"
                            + (bonus == 0 ? "" : " · 行动奖励 +" + bonus));
        }
    }

    /** Coordinates are measured from the middle of the gate's floor tile. */
    public boolean evacuate(Pack pack, Site site, boolean inside) {
        if (!inside || site == null || map.sites().get(site.at()) != site || !enabled(site)) {
            pack.cancel();
            return false;
        }
        if (pack.gate != site) pack.cancel();
        pack.gate = site;
        return ++pack.evacuation >= EVAC_TICKS;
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
                pack.stations++;
                alarms++;
                opened.add(site.at());
                return new Find(
                        true,
                        site.name() + "已通电 · " + (site.value() == 1 ? "北门" : "东门") + "可撤离 · 增援接近");
            }
            case CONTROL -> {
                controls |= site.value() < 0 ? 1 : 2;
                opened.add(site.at());
                return new Find(true, site.name() + "已启动 · " + map.theme().effect());
            }
            case CORE, CACHE, LOFT -> {
                if (site.value() == 2 && power != 3) return Find.hint("需要先接通东西两座配电室");
                if (pack.full()) return Find.hint("携行袋已满，/raid 整理物资，或前往撤离");
                Goods item;
                if (site.kind() == Kind.CORE) {
                    offline = true;
                    pack.core = true;
                    alarms++;
                    item =
                            switch (map.theme()) {
                                case DEPOT -> Goods.BADGE;
                                case FORGE -> Goods.RECORD;
                                case FROST -> Goods.COMPASS;
                            };
                } else {
                    item = loot(map.seed(), site.at(), site.value());
                    if (site.value() == 2) alarms++;
                }
                pack.cargo.add(item);
                opened.add(site.at());
                return new Find(
                        true,
                        (site.kind() == Kind.CORE ? "主控停机 · " : "")
                                + item.title
                                + " · 可售 "
                                + item.sale
                                + " · 携行 "
                                + pack.size()
                                + "/"
                                + pack.kit.capacity()
                                + "（撤离入库）");
            }
            case EXIT -> {
                return Find.hint(enabled(site) ? "留在绿垫上 5 秒撤离" : "需要接通" + need(site.value()));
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
