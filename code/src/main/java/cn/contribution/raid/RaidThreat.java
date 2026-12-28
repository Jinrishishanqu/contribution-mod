package cn.contribution.raid;

import static cn.contribution.raid.RaidStrike.*;
import static cn.contribution.raid.world.RaidLayout.Theme.*;

import cn.contribution.raid.world.RaidLayout.Theme;

import java.util.EnumMap;

/** Named encounter pairs. The catalogue uses these same records for advance scouting. */
enum RaidThreat {
    FOREMAN(DEPOT, "总控 · 监工", "iron_pickaxe", 0xCB601E, 34, UNLOAD, TRACK, Goods.WHISTLE),
    LOADER(DEPOT, "装卸班长", "piston", 0xD6A623, 20, RAM, null, Goods.STAMP),
    ADMIRAL(FROST, "霜港 · 末航船长", "diamond_shovel", 0x2E62A0, 36, ICE, SLEET, Goods.FLOE),
    HARPOON(FROST, "冰舟猎手", "bow", 0x66CEEC, 18, HAIL, null, Goods.FIN),
    SMITH(FORGE, "炉主 · 赤砧", "golden_axe", 0x99230B, 40, FURNACE, CINDER, Goods.EMBER),
    CASTER(FORGE, "铜甲铸工", "blaze_rod", 0xD04C14, 22, SLAG, null, Goods.TONGS),
    WARDEN(GROVE, "林祖 · 百结", "wooden_hoe", 0x426424, 38, THORN, SEEDS, Goods.RING),
    HERBALIST(GROVE, "棘叶祭司", "bow", 0x88B32B, 18, NETTLE, null, Goods.WREATH),
    PHARAOH(DUNE, "日蚀 · 陵王", "golden_sword", 0x174068, 40, ECLIPSE, SPEAR, Goods.MASK),
    SANDMAN(DUNE, "逐日侍卫", "golden_hoe", 0xED9E28, 21, DUST, null, Goods.SCARAB),
    REGENT(REEF, "潮汐 · 螺后", "heart_of_the_sea", 0x257D90, 36, UNDERTOW, SURGE, Goods.SHELL),
    CANTOR(REEF, "引潮歌者", "bow", 0x3AB498, 18, RIPPLE, null, Goods.CHIME),
    WATCHMAN(BLOOM, "末夜 · 灯判", "iron_sword", 0x692442, 36, LANTERNS, PETALS, Goods.LANTERN),
    COURIER(BLOOM, "提灯行者", "soul_lantern", 0xCC3961, 20, PARADE, null, Goods.INVITE),
    ARCHIVIST(ARCHIVE, "万卷 · 司辰", "enchanted_book", 0x6D439A, 38, ORBIT, FOLD, Goods.SCRIPT),
    SCRIBE(ARCHIVE, "巡星录事", "bow", 0x803FD4, 19, INK, null, Goods.OCULAR);

    final Theme theme;
    final String title, weapon;
    final int color, health;
    final RaidStrike opener, finisher;
    final Goods relic;

    RaidThreat(
            Theme theme,
            String title,
            String weapon,
            int color,
            int health,
            RaidStrike opener,
            RaidStrike finisher,
            Goods relic) {
        this.theme = theme;
        this.title = title;
        this.weapon = weapon;
        this.color = color;
        this.health = health;
        this.opener = opener;
        this.finisher = finisher;
        this.relic = relic;
    }

    private static final EnumMap<Theme, RaidThreat> BOSSES = new EnumMap<>(Theme.class);
    private static final EnumMap<Theme, RaidThreat> ELITES = new EnumMap<>(Theme.class);

    static {
        for (var enemy : values()) {
            var table = enemy.boss() ? BOSSES : ELITES;
            if (table.put(enemy.theme, enemy) != null)
                throw new IllegalStateException("Duplicate encounter");
        }
        if (ELITES.size() != Theme.values().length || BOSSES.size() != Theme.values().length)
            throw new IllegalStateException("Incomplete encounter pair");
    }

    static RaidThreat boss(Theme map) {
        return BOSSES.get(map);
    }

    static RaidThreat elite(Theme map) {
        return ELITES.get(map);
    }

    boolean boss() {
        return finisher != null;
    }

    boolean ranged() {
        return weapon.equals("bow");
    }

    int hp(int players) {
        return health + (boss() ? 18 : 6) + (boss() ? 9 : 4) * (players - 1);
    }

    int windup() {
        return boss() ? 50 : 40;
    }

    int cooldown() {
        return boss() ? 95 : 130;
    }

    int stagger(int players) {
        return (boss() ? 9 : 6) + (players - 1) * (boss() ? 2 : 1);
    }

    String mechanic() {
        if (!boss()) return "搭档倒下后更频繁施法 · 集火可打断";
        return switch (this) {
            case FOREMAN -> "半血冲车撞墙会停机 · 把光带引向墙";
            case ADMIRAL -> "半血落冰留下冻区 · 移动到圈外";
            case SMITH -> "半血喷焰后追击十字 · 保留第二次走位";
            case WARDEN -> "半血缠根命中会回血 · 诱导圆斑落空";
            case PHARAOH -> "半血合面挡箭 · 蓄力或破绽时再射";
            case REGENT -> "半血回流接环浪 · 贴近或退远";
            case WATCHMAN -> "半血灯阵命中会加速追击 · 斜走";
            case ARCHIVIST -> "半血星轨后在旧位置折页 · 别走回头路";
            default -> throw new IllegalStateException();
        };
    }

    RaidStrike firstEnraged() {
        return this == FOREMAN || this == ADMIRAL ? finisher : opener;
    }

    boolean chains(RaidStrike spell) {
        return spell == opener && (this == SMITH || this == REGENT || this == ARCHIVIST);
    }

    RaidStrike skill(int cycle) {
        return boss() && (cycle & 1) == 1 ? finisher : opener;
    }
}
