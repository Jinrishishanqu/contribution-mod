package cn.contribution.task;

import cn.contribution.industry.activity.ActivityRules;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Quantities of completed actions, before score weights, support or payout rounding. */
public enum TaskGoal {
    // Codes are stable across reorderings. Never reuse a retired or materially changed offer code.
    CARROTS("收割成熟胡萝卜", "株", 128, "mine/minecraft:carrots", 101),
    END_STONE("挖掘末地石", "块", 384, "mine/minecraft:end_stone", 102),
    WHEAT("收割成熟小麦", "株", 128, "mine/minecraft:wheat", 103),
    OBSIDIAN("挖掘黑曜石", "块", 32, "mine/minecraft:obsidian", 104),
    OAK_LOG("砍伐橡木原木", "块", 96, "mine/minecraft:oak_log", 105),
    POTATOES("收割成熟马铃薯", "株", 128, "mine/minecraft:potatoes", 106),
    DEEPSLATE("挖掘深板岩", "块", 512, "mine/minecraft:deepslate", 107),
    NETHER_WART("收割成熟下界疣", "株", 96, "mine/minecraft:nether_wart", 108),
    STONE("挖掘石头", "块", 1024, "mine/minecraft:stone", 109),
    DEBRIS("开采远古残骸", "块", 2, "premium/minecraft:ancient_debris", 110),
    SAND("挖掘沙子", "块", 512, "mine/minecraft:sand", 111),

    WIRING("铺设红石线", "段", 128, "place/minecraft:redstone_wire", 201),
    STICKY_PISTON("放置黏性活塞", "个", 32, "place/minecraft:sticky_piston", 202),
    RAILS("铺设普通铁轨", "段", 128, "place/minecraft:rail", 203),
    CRAFTER("制作合成器", "个", 16, "craft/minecraft:crafter", 204),
    BRICKS("放置石砖", "块", 256, "place/minecraft:stone_bricks", 205),
    COMPARATOR("放置红石比较器", "个", 32, "place/minecraft:comparator", 206),
    HOPPER("放置漏斗", "个", 64, "place/minecraft:hopper", 207),
    SEA_LANTERN("放置海晶灯", "块", 64, "place/minecraft:sea_lantern", 208),
    OBSERVER("合成侦测器", "个", 64, "craft/minecraft:observer", 209),
    POWERED_RAIL("铺设动力铁轨", "段", 48, "place/minecraft:powered_rail", 210),
    GLASS("放置透明玻璃", "块", 128, "place/minecraft:glass", 211),
    DROPPER("合成投掷器", "个", 32, "craft/minecraft:dropper", 212),
    REPEATER("放置红石中继器", "个", 48, "place/minecraft:repeater", 213),

    BREEDING("繁殖动物", "次", 12, "contribution:entity/breed", 301),
    ARCHAEOLOGY("刷出考古物品", "次", 2, "contribution:collect/archaeology", 302),
    FISHING("钓获物品", "件", 8, "contribution:collect/fishing", 303),
    TILL("锄出耕地", "块", 96, "contribution:farm/till", 304),
    TRADE("与村民交易", "次", 32, "contribution:service/villager_trade", 305),
    HONEY("采收蜂蜜或蜜脾", "次", 6, "contribution:entity/honey", 306),
    HOSTILE("击杀敌对生物", "只", 64, "contribution:entity/kill_hostile", 307),
    VAULT("开启试炼宝库", "次", 1, "contribution:explore/vault", 308),
    SHEAR("剪取生物产物", "件", 32, "contribution:entity/shear", 309);

    public enum Group {
        HARVEST(1, "采集与农事"),
        BUILD(2, "生电与建设"),
        LIFE(3, "生活与冒险");

        private final String label;
        private final List<TaskGoal> goals;

        Group(int prefix, String label) {
            this.label = label;
            goals = Arrays.stream(TaskGoal.values()).filter(g -> g.code / 100 == prefix).toList();
        }

        public String label() {
            return label;
        }

        public List<TaskGoal> goals() {
            return goals;
        }
    }

    private static final Map<String, TaskGoal> KEYS = new HashMap<>(), RULES = new HashMap<>();

    static {
        var codes = new HashSet<Integer>();
        for (TaskGoal goal : values()) {
            if (ActivityRules.byKey(goal.rule) == null
                    || goal.code < 100
                    || goal.code >= 400
                    || !codes.add(goal.code)
                    || RULES.put(goal.rule, goal) != null
                    || KEYS.put(goal.key(), goal) != null)
                throw new IllegalStateException("Unbound or duplicate task goal: " + goal.rule);
        }
    }

    private final String label, unit, rule;
    private final int base, code;

    TaskGoal(String label, String unit, int base, String rule, int code) {
        this.label = label;
        this.unit = unit;
        this.base = base;
        this.rule = rule;
        this.code = code;
    }

    long dailyId(long day) {
        // Legacy slot IDs ended in 1, 2 or 3. A button must identify both its day and its goal.
        return -(day * 10_000 + code * 10 + 4);
    }

    String ruleKey() {
        return rule;
    }

    /** Inventory item for a vanilla dialog, independent of reward accounting. */
    public String iconItem() {
        return switch (this) {
            case CARROTS -> "carrot";
            case POTATOES -> "potato";
            case WIRING -> "redstone";
            case BREEDING -> "wheat";
            case ARCHAEOLOGY -> "brush";
            case FISHING -> "fishing_rod";
            case TILL -> "iron_hoe";
            case TRADE -> "emerald";
            case HONEY -> "honey_bottle";
            case HOSTILE -> "iron_sword";
            case VAULT -> "trial_key";
            case SHEAR -> "shears";
            default -> rule.substring(rule.indexOf('/') + 1);
        };
    }

    public String requirement() {
        return switch (this) {
            case CARROTS, POTATOES, NETHER_WART, WHEAT -> "亲手破坏已成熟的作物，按株计数。";
            case DEBRIS -> "须持能采收远古残骸的工具亲自挖掘。";
            case OAK_LOG -> "仅计普通橡木原木，去皮原木和橡木不计。";
            case OBSIDIAN -> "仅计挖掘普通黑曜石，哭泣的黑曜石不计。";
            case SAND -> "仅计普通沙子，红沙和灵魂沙不计。";
            case CRAFTER, OBSERVER, DROPPER -> "本人合成并取出成品，按产出数量计。自动合成不计。";
            case ARCHAEOLOGY -> "亲自刷扫可疑的沙子或沙砾，成功刷出掉落物才计一次。";
            case VAULT -> "使用试炼钥匙或不祥试炼钥匙成功开启宝库。";
            case SHEAR -> "亲自剪取生物产物，按实际产出的物品件数计。";
            case HONEY -> "在满蜜的蜂巢或蜂箱采蜜或剪取蜜脾，每次采收计一次。";
            case TILL -> "用锄头将地块变为耕地。";
            default -> "";
        };
    }

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public String label() {
        return label;
    }

    public String unit() {
        return unit;
    }

    public int base() {
        return base;
    }

    public static TaskGoal find(String key) {
        return KEYS.get(key);
    }

    public static TaskGoal forRule(String key) {
        return RULES.get(key);
    }
}
