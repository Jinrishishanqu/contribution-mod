package cn.contribution.raid;

import java.util.List;
import java.util.Locale;

/** These constants are immutable storage ids. All display items come from vanilla registries. */
public enum Goods {
    PULSE("脉冲锤", "mace", Type.WEAPON, 360, 120, "重击震退附近的敌人"),
    SPARK("电弧剑", "iron_sword", Type.WEAPON, 270, 90, "4 秒内换目标，回击 6 格内上一名守卫"),
    FORGE("炽铁斧", "iron_axe", Type.WEAPON, 240, 80, "6 秒内两次命中守卫，右键向前喷焰"),
    FROST("霜切", "diamond_sword", Type.WEAPON, 300, 100, "减速，3 秒内再击同一普通守卫可冻住 2 秒"),
    SIPHON("汲能刃", "golden_sword", Type.WEAPON, 340, 110, "3 秒内连击同一守卫两次回 3 点生命"),
    REPEL("气动镐", "diamond_pickaxe", Type.WEAPON, 200, 65, "击退和减速，逼向墙角可定身或压制蓄力"),
    ANCHOR("锚钩", "trident", Type.WEAPON, 320, 105, "近战牵引，右键钩回 10 格内普通守卫"),
    ECHO("回声弓", "bow", Type.WEAPON, 280, 90, "显形，8 秒内两箭命中同一守卫返 1 箭"),
    RAIL("磁轨弩", "crossbow", Type.WEAPON, 410, 135, "穿透多名敌人"),
    BLOOM("灼日弓", "bow", Type.WEAPON, 350, 115, "命中点燃，12 格外射中守卫引燃周围守卫"),
    SCOUT("勘探装", "leather_chestplate", Type.ARMOR, 160, 50, "多带 4 份物资，获得夜视"),
    BULWARK("重装甲", "diamond_chestplate", Type.ARMOR, 420, 140, "重甲减速，潜行右键终端举盾掩护身后队友"),
    RUNNER("信使装", "chainmail_chestplate", Type.ARMOR, 240, 80, "加速，走满 30 格后潜行右键终端疾跑"),
    FIREFIGHTER("防火装", "iron_chestplate", Type.ARMOR, 290, 95, "持续防火，潜行右键终端喷淋，抵一次火系蓄力"),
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

    GALE("风痕刃", "iron_sword", Type.WEAPON, 255, 85, "命中后 3 秒内落地右键后跃，短暂缓降"),
    CHISEL("断奏凿", "netherite_pickaxe", Type.WEAPON, 330, 110, "击中蓄力中的精英或首领可打断，冷却 9 秒"),
    FIREFLY("萤火剑", "copper_sword", Type.WEAPON, 315, 105, "命中守卫，治疗自己或可见的受伤合作队友"),
    VIGIL("碎灯斧", "iron_axe", Type.WEAPON, 380, 125, "击中蓄力中的具名敌人获 2 颗吸收心，冷却 12 秒"),
    TOW("牵潮弓", "bow", Type.WEAPON, 295, 95, "拉近中箭者，潜行站稳命中远处守卫改为拉自己"),
    SILENCE("静弦弩", "crossbow", Type.WEAPON, 365, 120, "虚弱、缴械普通守卫，打断蓄力后冷却 12 秒"),
    RAIN("雨鸣弓", "bow", Type.WEAPON, 260, 85, "在箭落处标记命中者和周围敌人"),
    WASP("蜂巢弩", "crossbow", Type.WEAPON, 340, 110, "命中使目标短时中毒并虚弱"),
    REST("树眠衣", "leather_chestplate", Type.ARMOR, 260, 85, "站稳 5 秒后回血，潜行可同疗附近队友"),
    SANDWALK("踏沙甲", "golden_chestplate", Type.ARMOR, 285, 95, "每半秒清除迟缓与中毒"),
    PARASOL("登阁衣", "leather_chestplate", Type.ARMOR, 220, 70, "跳跃提升和缓降，潜行右键终端开合伞"),
    SPIKES("荆刺甲", "iron_chestplate", Type.ARMOR, 355, 115, "受近身攻击时震开攻击者，冷却 5 秒"),
    NAUTILUS("深潜甲", "diamond_chestplate", Type.ARMOR, 395, 130, "首次受伤至半血以下获得应急吸收和抗性"),
    MEDIC("灯医褂", "chainmail_chestplate", Type.ARMOR, 305, 100, "强化急救并群疗，潜行右键终端分血给队友"),
    SEEKER("闪金探针", "spyglass", Type.TOOL, 45, 15, "把指针切到最近未搜的设备柜或高架箱"),
    WARD("护身纸符", "paper", Type.TOOL, 70, 22, "30 秒内抵消一次具名敌人的蓄力技"),
    QUIVER("折叠箭袋", "rabbit_hide", Type.TOOL, 35, 10, "向本局箭槽补充 18 支箭"),
    CUTTER("拆板钳", "shears", Type.TOOL, 40, 13, "一次拆除附近一扇门的三块临时封板"),
    MIRROR("往返镜", "amethyst_shard", Type.TOOL, 115, 38, "站稳标记位置，再用消耗并返回标记点"),
    VORTEX("引力螺", "nautilus_shell", Type.TOOL, 75, 25, "将周围可见敌人牵到身边并短暂削弱"),
    CENSER("余烬香炉", "blaze_powder", Type.TOOL, 85, 28, "点燃近处可见敌人，自身短时防火"),
    AEGIS("挡箭鳞", "armadillo_scute", Type.TOOL, 65, 20, "短时间免疫箭矢伤害"),
    SALT("醒潮盐", "sugar", Type.TOOL, 55, 18, "自己和近处队友灭火、净化迟缓与虚弱"),
    HORN("归途号", "goat_horn", Type.TOOL, 90, 30, "队伍短时获得加速，携带纪念品者另获抗性"),

    STRIDER("越岭服", "leather_chestplate", Type.ARMOR, 230, 75, "自动跨上一格高台，安全落差增加 4 格"),
    BALLAST("压舱甲", "iron_chestplate", Type.ARMOR, 340, 110, "抗击退，减速 10%，站稳潜行免疫技能推拉"),
    REACH("织影衣", "chainmail_chestplate", Type.ARMOR, 285, 90, "交互 +1.5 格，潜行提速且开桶无搜索声"),
    BORER("探层镐", "iron_pickaxe", Type.TOOL, 70, 25, "右键鉴定深层铜矿，长按左键精采，保留副格"),
    SCREEN("折光屏", "tinted_glass", Type.TOOL, 45, 15, "右键錾制铜座顶面，立起两格高的挡箭屏，持续 24 秒"),
    UPDRAFT("风井", "slime_block", Type.TOOL, 65, 20, "右键錾制铜座顶面，踏上可弹射并缓降的跳台，持续 30 秒"),
    BIVOUAC("歇脚灯", "shroomlight", Type.TOOL, 85, 28, "右键錾制铜座顶面，6 格内可见的友方每两秒回复半颗心，持续 20 秒"),
    ZEPHYR("折风羽", "feather", Type.TOOL, 220, 70, "向前跃出并获得短暂缓降，须站稳 · 冷却 14 秒"),
    SWITCH("移形花", "chorus_flower", Type.TOOL, 310, 100, "与视线内 12 格的普通守卫换位，自身显形 4 秒 · 冷却 35 秒"),
    PROSPECT("听岩螺", "nautilus_shell", Type.TOOL, 180, 60, "追踪最近未凿矿藏，潜行改查未搜中级桶 · 冷却 12 秒"),
    STILL("凝时沙漏", "amethyst_shard", Type.TOOL, 290, 95, "定住 8 格内可见普通守卫 4 秒，自己也暂时不能攻击 · 冷却 30 秒"),
    PARRY("回响玉", "echo_shard", Type.TOOL, 265, 85, "1.5 秒内挡下下一次敌袭，为附近队员提供吸收心 · 冷却 22 秒"),

    CABLE("断裂线缆", "string", 18, RaidPart.SNARE),
    BOLT("镀锌螺栓", "iron_nugget", 18, RaidPart.ARROWS),
    BELT("传动皮带", "leather", 22, RaidPart.SNARE),
    RUST("生锈轴承", "chainmail_boots", 22, RaidPart.ARROWS),
    FUSE("玻璃保险丝", "glass_bottle", 22, RaidPart.BYPASS),
    SEAL("防水密封圈", "black_dye", 25, RaidPart.DRILL),
    TICKET("旧站台票", "paper", 18, RaidPart.PASS),
    SPOOL("漆包线", "copper_ingot", 28, RaidPart.SNARE),
    GAUGE("压力计", "clock", 28, RaidPart.DRILL),
    VALVE("回流阀", "tripwire_hook", 28, RaidPart.DRILL),
    CLAMP("轨道夹钳", "shears", 32, RaidPart.ARROWS),
    SHARD("偏光玻璃", "glass_pane", 32, RaidPart.SCAN),
    GEAR("传动齿轮", "iron_ingot", 36, RaidPart.SNARE),
    ROTOR("散热叶轮", "prismarine_shard", 36, RaidPart.DRILL),
    DIE("冲压模具", "brick", 40, RaidPart.ARROWS),
    RELAY("旧式继电器", "repeater", 40, RaidPart.SCAN),
    RADIO("应急电台", "note_block", 40, RaidPart.SCAN),
    PUMP("微型泵", "bucket", 40, RaidPart.DRILL),
    LENS("观测镜片", "spyglass", 45, RaidPart.SCAN),
    SOLENOID("电磁组件", "lightning_rod", 45, RaidPart.BYPASS),
    CELL("高密度电池", "gold_ingot", 48, RaidPart.BYPASS),
    MOTOR("伺服电机", "piston", 48, RaidPart.SNARE),
    PCB("分拣主板", "comparator", 52, RaidPart.BYPASS),
    WATCH("调度怀表", "clock", 55, RaidPart.PASS),
    CHIP("逻辑芯片", "redstone", 60, RaidPart.PASS),
    DRIVE("只读记录盘", "music_disc_5", 65, RaidPart.PASS),
    CRYSTAL("谐振晶体", "amethyst_shard", 70, RaidPart.SCAN),
    GYRO("精密陀螺仪", "compass", 75, RaidPart.ARROWS),
    CORE("计数核心", "heart_of_the_sea", 85, RaidPart.BYPASS),
    CACHE("封装货单", "bundle", 100, RaidPart.PASS),
    BADGE("首任仓管胸牌", "name_tag", Type.RELIC, 0, 140, "分拣中心的旧编号"),
    COMPASS("永北罗盘", "recovery_compass", Type.RELIC, 0, 150, "遗失在铁路尽头"),
    RECORD("停机前的最后一刻", "music_disc_relic", Type.RELIC, 0, 160, "控制器的最后一条记录"),
    BLUEPRINT("初代仓库蓝图", "map", Type.RELIC, 0, 180, "泛黄的布线图"),
    SEED("悬林母种", "torchflower_seeds", Type.RELIC, 0, 155, "雨冠遗庭最初的种子，壳上刻着树屋门牌"),
    SUN("双面日晷", "clock", Type.RELIC, 0, 165, "王陵东侧指午，西侧指向另一座太阳"),
    PEARL("停潮珠", "ender_pearl", Type.RELIC, 0, 155, "环宫封闭前凝固在玻璃里的最后一滴海水"),
    LETTER("未寄的灯笺", "flower_banner_pattern", Type.RELIC, 0, 150, "绘着灯市重开的日期，背后没有落款"),
    WHISTLE("封仓铜哨", "goat_horn", Type.RELIC, 0, 110, "最后一班列车驶离后，没人再听见它响"),
    FLOE("封冻的潮汐", "blue_ice", Type.RELIC, 0, 115, "冰层中还困着一朵没有落下的浪花"),
    EMBER("第零号炉心", "magma_cream", Type.RELIC, 0, 120, "壳上的温标在熔炉点火之前就已熔化"),
    RING("千年树轮", "jungle_log", Type.RELIC, 0, 115, "每一圈年轮都埋着一小段绳桥"),
    MASK("落日金面", "golden_helmet", Type.RELIC, 0, 120, "面具内侧的铭文只有日落时才能读到"),
    SHELL("无声海螺", "nautilus_shell", Type.RELIC, 0, 115, "贴到耳边能听见宫墙另一侧的风"),
    LANTERN("归人灯", "soul_lantern", Type.RELIC, 0, 110, "没有提手的旧灯，跟着最后一位游客回家"),
    STAMP("合班印", "bricks", Type.RELIC, 0, 75, "两枚缺口严丝合缝，终于凑齐了交接班的印章"),
    FIN("冰舟尾舵", "spruce_boat", Type.RELIC, 0, 80, "左右舷两段残木拼成的船舵"),
    TONGS("合铸火钳", "shears", Type.RELIC, 0, 85, "握柄上刻着两名铸工的名字"),
    WREATH("双生花环", "pink_petals", Type.RELIC, 0, 80, "东西两棵树上的花在此结为一环"),
    SCARAB("对翼圣甲虫", "gold_nugget", Type.RELIC, 0, 85, "两片金翼重新拼出了王印"),
    CHIME("双音风铃", "amethyst_shard", Type.RELIC, 0, 80, "两枚螺片相撞时才能听见海声"),
    INVITE("并蒂花帖", "cherry_sign", Type.RELIC, 0, 75, "两张写着同一个约定的花灯请帖"),
    ATLAS("反向星图", "glow_item_frame", Type.RELIC, 0, 160, "记录一座已经消失的观测台，南天倒映在纸背"),
    SCRIPT("第零页", "writable_book", Type.RELIC, 0, 115, "一张反复改写书库布局的扉页"),
    OCULAR("双筒目镜", "spyglass", Type.RELIC, 0, 80, "两枚目镜合起来刚好能看见天球仪背面"),
    HELIX("螺纹菊石", "nautilus_shell", Type.RELIC, 0, 75, "螺纹中嵌着潮水退去时留下的白砂"),
    AMBER("琥珀萤火", "honeycomb", Type.RELIC, 0, 80, "封住萤火虫展翅飞起的那一瞬间"),
    GEODE("虹阶晶簇", "amethyst_cluster", Type.RELIC, 0, 105, "铜矿深处，一座拇指高的彩虹阶梯"),
    CYAN("岁轮玉髓", "prismarine_crystals", Type.RELIC, 0, 140, "最中心的年轮仍在生长"),

    PAWL("反棘吊扣", "tripwire_hook", Type.RELIC, 0, 110, "横梁断了，吊扣仍紧紧扣着一段空气"),
    MAGNET("南北双极石", "raw_iron", Type.RELIC, 0, 110, "两极相斥，中间夹着一张零点班次的车票"),
    HINGE("寒铁活铰", "flint", Type.RELIC, 0, 115, "铰缝里夹着一截未融的蓝冰"),
    KEEL("极光龙骨", "prismarine_shard", Type.RELIC, 0, 115, "把它放在窗边，光会朝港口折去"),
    GLAZE("釉泪", "orange_dye", Type.RELIC, 0, 120, "凝固的釉面映出一座正在熄火的窑"),
    REED("熔铜簧片", "copper_ingot", Type.RELIC, 0, 120, "气流穿过裂隙，像炉膛在缓缓呼吸"),
    DUSTWING("眠粉翅瓣", "pink_dye", Type.RELIC, 0, 115, "花粉落在翅面上，排成一行小小的脚印"),
    NECTAR("露心杯", "flower_pot", Type.RELIC, 0, 115, "杯口朝下，露水也没有洒出来"),
    VENOM("七节尾针", "pointed_dripstone", Type.RELIC, 0, 120, "针根每一圈金饰都记着一次蜕壳"),
    DISC("衔日轮", "gold_nugget", Type.RELIC, 0, 120, "缺口恰好能嵌进夕阳落下的山隘"),
    LURE("深海提灯", "glow_ink_sac", Type.RELIC, 0, 115, "饵囊里的小灯在没有水的地方也能亮起"),
    CORAL("掌上礁城", "brain_coral", Type.RELIC, 0, 115, "微小的街巷间有一条比珊瑚还细的路"),
    TAIL("三尾纸扇", "paper", Type.RELIC, 0, 110, "三张扇面展开时，能拼成整条灯市"),
    BATON("青雷鼓槌", "stick", Type.RELIC, 0, 110, "握紧时，掌心会感到雨点般的微震"),
    INKWELL("不涸墨胆", "ink_sac", Type.RELIC, 0, 115, "最后一滴墨总会沿笔尖爬回瓶底"),
    ASTER("黄道鲸骨", "bone", Type.RELIC, 0, 115, "骨片中的细金线记录了一次漫长的回游");

    public int cooldownSeconds() {
        return switch (this) {
            case ZEPHYR -> 14;
            case SWITCH -> 35;
            case PROSPECT -> 12;
            case STILL -> 30;
            case PARRY -> 22;
            default -> 0;
        };
    }

    boolean installable() {
        return this == SCREEN || this == UPDRAFT || this == BIVOUAC;
    }

    boolean mineral() {
        return this == HELIX || this == AMBER || this == GEODE || this == CYAN;
    }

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

    static final List<Goods> ALL = List.of(values());

    private final String key = name().toLowerCase(Locale.ROOT);
    public final String title;
    public final String icon;
    public final Type type;
    public final int price;
    public final int sale;
    public final String use;

    final RaidPart part;

    Goods(String title, String icon, int sale, RaidPart part) {
        this(title, icon, Type.SALVAGE, 0, sale, part.title + " · " + part.detail, part);
    }

    Goods(String title, String icon, Type type, int price, int sale, String use) {
        this(title, icon, type, price, sale, use, null);
    }

    private Goods(
            String title, String icon, Type type, int price, int sale, String use, RaidPart part) {
        this.part = part;
        this.title = title;
        this.icon = icon;
        this.type = type;
        this.price = price;
        this.sale = sale;
        this.use = use;
    }

    boolean ranged() {
        return type == Type.WEAPON && (icon.equals("bow") || icon.equals("crossbow"));
    }

    public String key() {
        return key;
    }

    public static Goods from(String key) {
        return valueOf(key.toUpperCase(Locale.ROOT));
    }
}
