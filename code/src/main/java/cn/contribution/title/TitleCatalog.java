package cn.contribution.title;

import cn.contribution.industry.BuiltInIndustry;
import cn.contribution.shop.Cosmetic;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Fixed server-owned text and icons. Nothing here grants an item or modifies a player name. */
public final class TitleCatalog {
    public enum Kind {
        INCOME("历史贡献"),
        RANK("全服排行"),
        PLACED("方块放置"),
        MINED("方块挖掘"),
        ACTIVITY("活跃进度"),
        INDUSTRY("行业建设"),
        MANUAL("特别授予"),
        SHOP("商店典藏");

        public final String label;

        Kind(String label) {
            this.label = label;
        }
    }

    public record Entry(
            String key, Cosmetic display, Kind kind, long target, String industry, String hint) {
        public String name() {
            return display.name();
        }
    }

    private static final Map<String, Entry> ENTRIES = build();

    private TitleCatalog() {}

    public static Map<String, Entry> entries() {
        return ENTRIES;
    }

    private static Map<String, Entry> build() {
        var titles = new LinkedHashMap<String, Entry>();
        add(titles, "spark", "第一粒红石", "redstone", Kind.INCOME, 50, "历史总收入达到 50 点");
        add(titles, "shulker", "随身一盒", "shulker_box", Kind.INCOME, 500, "历史总收入达到 500 点");
        add(titles, "beacon", "信标常亮", "beacon", Kind.INCOME, 2000, "历史总收入达到 2,000 点");
        add(titles, "star", "星光工厂", "nether_star", Kind.INCOME, 10000, "历史总收入达到 10,000 点");
        add(titles, "top_ten", "区块名人", "amethyst_shard", Kind.RANK, 10, "全服历史总收入前 10 名");
        add(titles, "podium", "三强加载中", "gold_ingot", Kind.RANK, 3, "全服历史总收入前 3 名");
        add(titles, "summit", "世界高度上限", "dragon_egg", Kind.RANK, 1, "全服历史总收入第 1 名");
        add(titles, "scaffold", "脚手架常客", "scaffolding", Kind.PLACED, 4096, "累计放置 4,096 个方块");
        add(titles, "skyline", "天际线执笔人", "bricks", Kind.PLACED, 100000, "累计放置 100,000 个方块");
        add(titles, "shaft", "露天矿工", "iron_pickaxe", Kind.MINED, 16384, "累计挖掘 16,384 个方块");
        add(titles, "bedrock", "基岩上见", "bedrock", Kind.MINED, 1000000, "累计挖掘 1,000,000 个方块");
        add(titles, "pulse", "脉冲初现", "repeater", Kind.ACTIVITY, 10, "累计活跃进度达到 10 点贡献值");
        add(titles, "clock", "永不停摆", "clock", Kind.ACTIVITY, 500, "累计活跃进度达到 500 点贡献值");
        industry(
                titles,
                BuiltInIndustry.CONSTRUCTION_LANDSCAPING,
                "terrain",
                "山河修补匠",
                "grass_block");
        industry(titles, BuiltInIndustry.MINING_METALLURGY, "forge", "深层冶炼师", "blast_furnace");
        industry(titles, BuiltInIndustry.ENERGY_CHEMICAL, "fuel", "熔岩调度员", "lava_bucket");
        industry(titles, BuiltInIndustry.PROCESSING_MANUFACTURING, "factory", "流水线领班", "crafter");
        industry(titles, BuiltInIndustry.TECHNOLOGY_MAGIC, "pulse_master", "一刻不差", "comparator");
        industry(
                titles,
                BuiltInIndustry.AGRICULTURE_FORESTRY_LIVESTOCK_FISHERY,
                "harvest",
                "丰收观察员",
                "hay_block");
        industry(
                titles, BuiltInIndustry.MILITARY_FOOD_MEDICINE, "supply", "远征补给官", "golden_carrot");
        industry(titles, BuiltInIndustry.CIRCULATION_SERVICES, "freight", "漏斗不堵", "hopper");
        industry(
                titles,
                BuiltInIndustry.CULTURE_EDUCATION_LIVELIHOOD,
                "library",
                "图书馆夜班",
                "lectern");
        add(titles, "pioneer", "开荒先遣队", "compass", Kind.MANUAL, 0, "由管理员授予开荒队员");
        add(titles, "mentor", "萌新引路人", "lantern", Kind.MANUAL, 0, "由管理员授予热心带新的玩家");
        add(titles, "rescue", "抢修小队", "anvil", Kind.MANUAL, 0, "由管理员授予参与公共设施抢修的玩家");
        add(titles, "inventor", "奇械发明家", "piston", Kind.MANUAL, 0, "由管理员授予原创机器设计者");
        add(titles, "festival", "庆典总导演", "firework_rocket", Kind.MANUAL, 0, "由管理员授予社区活动组织者");
        for (var item : Cosmetic.catalog().values()) {
            if (!item.skin() && item.category().equals("称号")) {
                put(
                        titles,
                        new Entry(
                                "shop_" + item.key().substring("vanity/".length()),
                                item,
                                Kind.SHOP,
                                0,
                                null,
                                "在商店解锁「" + item.name() + "」"));
            }
        }
        return Collections.unmodifiableMap(titles);
    }

    private static void industry(
            Map<String, Entry> titles,
            BuiltInIndustry industry,
            String key,
            String name,
            String icon) {
        String hint = industry.displayName() + "建设度达到 1,024";
        put(
                titles,
                new Entry(
                        key,
                        display(key, name, icon, hint),
                        Kind.INDUSTRY,
                        1024,
                        "contribution:" + industry.path(),
                        hint));
    }

    private static void add(
            Map<String, Entry> titles,
            String key,
            String name,
            String icon,
            Kind kind,
            long target,
            String hint) {
        put(titles, new Entry(key, display(key, name, icon, hint), kind, target, null, hint));
    }

    private static Cosmetic display(String key, String name, String icon, String hint) {
        // Display metadata only. Never added to the shop catalog or offered for sale.
        return new Cosmetic("honor/" + key, name, "称号", 0, hint, "minecraft:" + icon);
    }

    private static void put(Map<String, Entry> titles, Entry entry) {
        if (!entry.key().matches("[a-z0-9_]{1,64}")
                || titles.putIfAbsent(entry.key(), entry) != null)
            throw new IllegalStateException("Invalid title key " + entry.key());
    }
}
