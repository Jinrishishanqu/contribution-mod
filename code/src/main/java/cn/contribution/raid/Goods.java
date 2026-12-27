package cn.contribution.raid;

import java.util.Locale;

/** These constants are immutable storage ids. All display items come from vanilla registries. */
public enum Goods {
    PULSE("脉冲锤", "mace", Type.WEAPON, 360, 120, "重击震退附近的敌人"),
    SPARK("电弧剑", "iron_sword", Type.WEAPON, 270, 90, "命中后向近处另一目标放电"),
    FORGE("炽铁斧", "iron_axe", Type.WEAPON, 240, 80, "命中点燃敌人"),
    FROST("霜切", "diamond_sword", Type.WEAPON, 300, 100, "攻击短暂冻结目标的脚步"),
    SIPHON("汲能刃", "golden_sword", Type.WEAPON, 340, 110, "打击守卫吸取生命"),
    REPEL("气动镐", "diamond_pickaxe", Type.WEAPON, 200, 65, "击退敌人并减速"),
    ANCHOR("锚钩", "trident", Type.WEAPON, 320, 105, "近战牵引目标，适合打断远程守卫"),
    ECHO("回声弓", "bow", Type.WEAPON, 280, 90, "命中显形，照亮目标位置"),
    RAIL("磁轨弩", "crossbow", Type.WEAPON, 410, 135, "穿透多名敌人"),
    BLOOM("灼日弓", "bow", Type.WEAPON, 350, 115, "命中燃烧"),
    SCOUT("勘探装", "leather_chestplate", Type.ARMOR, 160, 50, "多带 4 份物资，获得夜视"),
    BULWARK("重装甲", "diamond_chestplate", Type.ARMOR, 420, 140, "高防护，移动较慢"),
    RUNNER("信使装", "chainmail_chestplate", Type.ARMOR, 240, 80, "移动加速，适合抢修和赶路"),
    FIREFIGHTER("防火装", "iron_chestplate", Type.ARMOR, 290, 95, "免疫火焰，带有中等护甲"),
    BANDAGE("急救绷带", "paper", Type.TOOL, 50, 15, "立即回复 4 颗心"),
    SHIELD("充能护盾", "prismarine_crystals", Type.TOOL, 85, 25, "获得短时伤害吸收"),
    FLASH("震撼弹", "firework_star", Type.TOOL, 65, 20, "让周围敌人虚弱并减速"),
    FLARE("标记信标", "spectral_arrow", Type.TOOL, 45, 15, "短暂标出附近敌人"),
    SPRINT("动力活塞", "piston", Type.TOOL, 55, 18, "短时高速移动"),
    BLAST("震荡核心", "heavy_core", Type.TOOL, 120, 40, "向周围发动一次冲击"),
    DECOY("诱饵音叉", "echo_shard", Type.TOOL, 65, 20, "把近处守卫引向声源"),
    MEND("修复泡沫", "honeycomb", Type.TOOL, 65, 20, "范围内队友缓慢回血"),
    COIL("强磁线圈", "copper_ingot", Type.TOOL, 80, 25, "令周围敌人短暂失去攻击力"),
    VEIL("隐身烟雾", "gray_dye", Type.TOOL, 90, 30, "短时隐身，甩开追击"),
    BEACON("安全绳", "lead", Type.TOOL, 120, 40, "返回本局的进入点，不能直接撤离"),
    LAMP("夜视灯", "lantern", Type.TOOL, 40, 12, "获得 3 分钟夜视"),
    JUMP("跳跃弹簧", "slime_ball", Type.TOOL, 45, 15, "跳跃提升和缓降"),
    ANTIDOTE("净化剂", "milk_bucket", Type.TOOL, 40, 12, "清除中毒、迟缓和虚弱"),
    RATION("行军口粮", "bread", Type.TOOL, 35, 10, "恢复饱食度和少量生命"),

    CABLE("断裂线缆", "string", 25),
    BOLT("镀锌螺栓", "iron_nugget", 25),
    BELT("传动皮带", "leather", 30),
    RUST("生锈轴承", "chainmail_boots", 30),
    FUSE("玻璃保险丝", "glass_bottle", 30),
    SEAL("防水密封圈", "black_dye", 35),
    TICKET("旧站台票", "paper", 25),
    SPOOL("漆包线", "copper_ingot", 40),
    GAUGE("压力计", "clock", 40),
    VALVE("回流阀", "tripwire_hook", 40),
    CLAMP("轨道夹钳", "shears", 45),
    SHARD("偏光玻璃", "glass_pane", 45),
    GEAR("传动齿轮", "iron_ingot", 50),
    ROTOR("散热叶轮", "prismarine_shard", 50),
    DIE("冲压模具", "brick", 55),
    RELAY("旧式继电器", "repeater", 55),
    RADIO("应急电台", "note_block", 55),
    PUMP("微型泵", "bucket", 55),
    LENS("观测镜片", "spyglass", 60),
    SOLENOID("电磁组件", "lightning_rod", 60),
    CELL("高密度电池", "gold_ingot", 65),
    MOTOR("伺服电机", "piston", 65),
    PCB("分拣主板", "comparator", 70),
    WATCH("调度怀表", "clock", 75),
    CHIP("逻辑芯片", "redstone", 85),
    DRIVE("只读记录盘", "music_disc_5", 90),
    CRYSTAL("谐振晶体", "amethyst_shard", 95),
    GYRO("精密陀螺仪", "compass", 100),
    CORE("计数核心", "heart_of_the_sea", 115),
    CACHE("封装货单", "bundle", 135),
    BADGE("首任仓管胸牌", "name_tag", Type.RELIC, 0, 140, "分拣中心的旧编号"),
    COMPASS("永北罗盘", "recovery_compass", Type.RELIC, 0, 150, "遗失在铁路尽头"),
    RECORD("停机前的最后一刻", "music_disc_relic", Type.RELIC, 0, 160, "控制器的最后一条记录"),
    BLUEPRINT("初代仓库蓝图", "map", Type.RELIC, 0, 180, "泛黄的布线图");

    public enum Type {
        WEAPON("武器"),
        ARMOR("防具"),
        TOOL("战术道具"),
        SALVAGE("零件"),
        RELIC("纪念品");
        public final String name;

        Type(String name) {
            this.name = name;
        }
    }

    public final String title;
    public final String icon;
    public final Type type;
    public final int price;
    public final int sale;
    public final String use;

    Goods(String title, String icon, int sale) {
        this(title, icon, Type.SALVAGE, 0, sale, "带回仓库后可出售");
    }

    Goods(String title, String icon, Type type, int price, int sale, String use) {
        this.title = title;
        this.icon = icon;
        this.type = type;
        this.price = price;
        this.sale = sale;
        this.use = use;
    }

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Goods from(String key) {
        return valueOf(key.toUpperCase(Locale.ROOT));
    }
}
