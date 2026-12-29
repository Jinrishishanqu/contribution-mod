package cn.contribution.raid;

/**
 * Fixed footprints shared by rendering, tutorial text and damage. Coordinates are in world space.
 */
enum RaidStrike {
    UNLOAD("卸货冲击", Shape.PULSE, Effect.PUSH, 5, "车头仰起"),
    TRACK("轨道冲车", Shape.LINE, Effect.PUSH, 6, "挡板下沉"),
    ICE("急冻", Shape.PULSE, Effect.CHILL, 5, "长角回缩"),
    SLEET("浮冰崩落", Shape.MARK, Effect.CHILL, 5, "长角高扬"),
    FURNACE("炉口喷焰", Shape.FAN, Effect.BURN, 5, "炉门抬起"),
    CINDER("火线交锋", Shape.CROSS, Effect.BURN, 5, "双锤高举"),
    THORN("缠根", Shape.MARK, Effect.ROOT, 4, "树冠轻抬"),
    SEEDS("蒴果裂击", Shape.FAN, Effect.PUSH, 5, "树冠扭转"),
    ECLIPSE("日蚀", Shape.RING, Effect.WEAK, 6, "颈盾展开"),
    SPEAR("日晷射线", Shape.LINE, Effect.MARK, 6, "颈盾收窄"),
    UNDERTOW("离岸回流", Shape.BANDS, Effect.PULL, 5, "触须摆开"),
    SURGE("怒涛", Shape.RING, Effect.PUSH, 5, "触须内卷"),
    LANTERNS("十字灯阵", Shape.CROSS, Effect.MARK, 5, "提起灯笼"),
    PETALS("落樱斩", Shape.FAN, Effect.WEAK, 6, "压灯挥翼"),

    RAM("卸车推杆", Shape.LINE, Effect.PUSH, 3),
    HAIL("冰钉", Shape.MARK, Effect.CHILL, 3),
    SLAG("炉渣飞溅", Shape.PULSE, Effect.BURN, 3),
    NETTLE("棘叶", Shape.FAN, Effect.ROOT, 3),
    DUST("沙幕", Shape.CROSS, Effect.CHILL, 3),
    RIPPLE("涡流", Shape.RING, Effect.PULL, 3),
    PARADE("引灯", Shape.BANDS, Effect.MARK, 3),
    ORBIT("星轨偏折", Shape.BANDS, Effect.CHILL, 5, "双页张开"),
    FOLD("折页", Shape.CROSS, Effect.SAP, 5, "翻页合拢"),
    INK("墨印", Shape.MARK, Effect.MARK, 3),

    GANTRY_OPEN("落钩", Shape.MARK, Effect.PULL, 4, "吊钩高悬"),
    GANTRY_RETURN("砧压", Shape.DIAMOND, Effect.PUSH, 6, "双钳齐举"),
    DYNAMO_OPEN("磁通", Shape.RAKE, Effect.PULL, 4, "磁臂外张"),
    DYNAMO_RETURN("极性反转", Shape.RING, Effect.PUSH, 5, "磁臂内收"),
    SORTER_OPEN("分线剪", Shape.RAKE, Effect.WEAK, 3),
    SCANBUG_OPEN("照签", Shape.OVAL, Effect.MARK, 3),
    MAGPIE_OPEN("飞铆", Shape.LINE, Effect.ROOT, 3),
    TROLLEY_OPEN("倒车", Shape.HAMMER, Effect.PUSH, 4),
    STAMPER_OPEN("盖印", Shape.SWEEP, Effect.CHILL, 4),
    INSULATOR_OPEN("断路网", Shape.NET, Effect.ROOT, 3),
    SIREN_OPEN("巡夜", Shape.CROSS, Effect.WEAK, 3),
    ICECLAW_OPEN("合钳", Shape.SWEEP, Effect.ROOT, 5, "双钳合围"),
    ICECLAW_RETURN("冰鳌", Shape.RAKE, Effect.CHILL, 5, "钳尖分开"),
    AURORA_OPEN("切冰", Shape.LINE, Effect.CHILL, 5, "机翼平展"),
    AURORA_RETURN("返航", Shape.OVAL, Effect.PUSH, 5, "收翼甩尾"),
    CUB_OPEN("翻冰", Shape.DIAMOND, Effect.LIFT, 3),
    NARROW_OPEN("呵霜", Shape.FAN, Effect.CHILL, 3),
    AUK_OPEN("扎水", Shape.OVAL, Effect.CHILL, 3),
    ICICLE_OPEN("冻棱", Shape.RAKE, Effect.CHILL, 4),
    SEALION_OPEN("浮筒", Shape.RING, Effect.LIFT, 3),
    SLEIGH_OPEN("开航", Shape.LINE, Effect.CHILL, 4),
    BLIZZARD_OPEN("白化", Shape.X, Effect.WEAK, 3),
    CRUCIBLE_OPEN("泼釉", Shape.FAN, Effect.BURN, 5, "火尾扬起"),
    CRUCIBLE_RETURN("窑变", Shape.OVAL, Effect.BURN, 5, "甩尾偏头"),
    BELLOWS_OPEN("吸风", Shape.OVAL, Effect.PULL, 4, "风囊收紧"),
    BELLOWS_RETURN("熔风", Shape.SWEEP, Effect.BURN, 6, "风囊前顶"),
    LADLE_OPEN("溅渣", Shape.MARK, Effect.BURN, 3),
    CHISELER_OPEN("裂锭", Shape.HAMMER, Effect.WEAK, 4),
    FLUE_OPEN("烟羽", Shape.RAKE, Effect.MARK, 3),
    SPARKBOX_OPEN("弧光", Shape.FAN, Effect.MARK, 3),
    COKE_OPEN("闷烧", Shape.FAN, Effect.BURN, 4),
    HAMMERHEAD_OPEN("推锭", Shape.SWEEP, Effect.PUSH, 3),
    RIVET_OPEN("拔钉", Shape.X, Effect.SAP, 3),
    POLLEN_OPEN("眠粉", Shape.RING, Effect.ROOT, 4, "合翼撒粉"),
    POLLEN_RETURN("梦翅", Shape.RAKE, Effect.SAP, 5, "翅面翻起"),
    SNAP_OPEN("闭萼", Shape.NET, Effect.ROOT, 5, "花萼张开"),
    SNAP_RETURN("吞露", Shape.MARK, Effect.SAP, 6, "张口探舌"),
    MANTID_OPEN("落叶剪", Shape.SWEEP, Effect.ROOT, 3),
    APIS_OPEN("蜜刺", Shape.LINE, Effect.VENOM, 3),
    CAP_OPEN("眠孢", Shape.DIAMOND, Effect.WEAK, 3),
    THICKET_OPEN("倒木", Shape.FAN, Effect.PUSH, 4),
    SYLPH_OPEN("叶刃", Shape.RAKE, Effect.SAP, 3),
    SPIDER_OPEN("苔网", Shape.X, Effect.ROOT, 3),
    SEEDLING_OPEN("引萤", Shape.CROSS, Effect.MARK, 3),
    STINGER_OPEN("尾钉", Shape.DIAMOND, Effect.VENOM, 5, "尾针竖起"),
    STINGER_RETURN("流沙", Shape.NET, Effect.ROOT, 5, "尾针侧摆"),
    SOLSTICE_OPEN("金轮", Shape.LINE, Effect.PUSH, 5, "车轮加速"),
    SOLSTICE_RETURN("日轮震", Shape.PULSE, Effect.LIFT, 5, "双轮外翻"),
    VULTURE_OPEN("俯掠", Shape.OVAL, Effect.WEAK, 3),
    COBRA_OPEN("钻沙", Shape.MARK, Effect.VENOM, 3),
    GLASS_OPEN("灼目", Shape.X, Effect.BURN, 3),
    SUNDIAL_OPEN("斜晷", Shape.LINE, Effect.WEAK, 3),
    URNS_OPEN("吞金", Shape.NET, Effect.PULL, 3),
    QUARTZ_OPEN("犁陵", Shape.BANDS, Effect.LIFT, 4),
    SARCOPHAGUS_OPEN("回魂", Shape.RING, Effect.SAP, 4),
    ANGLER_OPEN("幽光饵", Shape.MARK, Effect.MARK, 4, "饵灯高悬"),
    ANGLER_RETURN("扯线", Shape.HAMMER, Effect.PULL, 5, "饵灯前探"),
    TURTLE_OPEN("城垒", Shape.NET, Effect.PUSH, 5, "缩头沉壳"),
    TURTLE_RETURN("崩潮", Shape.X, Effect.LIFT, 5, "昂首张足"),
    MEDUSA_OPEN("荧毒", Shape.FAN, Effect.VENOM, 3),
    PRAWN_OPEN("断浪剪", Shape.SWEEP, Effect.WEAK, 3),
    SHELLER_OPEN("锥潮", Shape.OVAL, Effect.PUSH, 4),
    PIRANHA_OPEN("掠珠", Shape.LINE, Effect.SAP, 3),
    KELP_OPEN("海草结", Shape.CROSS, Effect.ROOT, 3),
    URCHIN_OPEN("涡刺", Shape.PULSE, Effect.LIFT, 4),
    SKATE_OPEN("涌浪", Shape.CROSS, Effect.PULL, 3),
    VIXEN_OPEN("狐灯", Shape.OVAL, Effect.MARK, 4, "尾穗竖起"),
    VIXEN_RETURN("返影", Shape.X, Effect.BURN, 5, "转头摆尾"),
    TAIKO_OPEN("低鼓", Shape.PULSE, Effect.PUSH, 5, "单槌高举"),
    TAIKO_RETURN("花鼓阵", Shape.RAKE, Effect.LIFT, 5, "双槌齐举"),
    PAPERKITE_OPEN("坠鸢", Shape.HAMMER, Effect.MARK, 3),
    MASKER_OPEN("狮啸", Shape.SWEEP, Effect.MARK, 3),
    CHARM_OPEN("铃雨", Shape.DIAMOND, Effect.MARK, 3),
    WAX_OPEN("烛风", Shape.RING, Effect.BURN, 3),
    DANCER_OPEN("红绸", Shape.X, Effect.PULL, 3),
    FIREWORK_OPEN("纸花炮", Shape.LINE, Effect.BURN, 4),
    GONG_OPEN("鸣锣", Shape.RING, Effect.PUSH, 4),
    PALIMPSEST_OPEN("浸墨", Shape.CROSS, Effect.CHILL, 4, "卷轴外展"),
    PALIMPSEST_RETURN("誊写", Shape.DIAMOND, Effect.SAP, 6, "卷轴内收"),
    ASTROLABE_OPEN("星尺", Shape.RAKE, Effect.PUSH, 5, "鳍面齐平"),
    ASTROLABE_RETURN("转轴", Shape.BANDS, Effect.WEAK, 5, "星环侧转"),
    COMPASSBUG_OPEN("子午线", Shape.LINE, Effect.MARK, 3),
    GLOBE_OPEN("逆行", Shape.DIAMOND, Effect.PULL, 3),
    OWL_OPEN("墨雨", Shape.RAKE, Effect.VENOM, 3),
    BOOKWORM_OPEN("噬字", Shape.OVAL, Effect.SAP, 3),
    SPINDLE_OPEN("抽丝", Shape.NET, Effect.SAP, 3),
    LIBRA_OPEN("夜读", Shape.NET, Effect.MARK, 3),
    ECHOBOX_OPEN("合卷", Shape.HAMMER, Effect.ROOT, 4);

    enum Effect {
        PUSH("击退"),
        PULL("牵引"),
        CHILL("迟缓"),
        BURN("点燃"),
        ROOT("缠足"),
        WEAK("虚弱"),
        MARK("显形"),
        SAP("汲取"),
        VENOM("中毒"),
        LIFT("挑空");
        final String label;

        Effect(String label) {
            this.label = label;
        }
    }

    enum Shape {
        PULSE("退到四格圆环外", 5),
        MARK("离开脚下的圆斑", 9),
        LINE("向光带两侧闪开", 9),
        FAN("绕到施法者背后", 7),
        RING("贴近两格内或退到七格外", 7),
        CROSS("离开十字亮线，走斜角", 8),
        BANDS("避开双道，走中线", 8),
        SWEEP("退到五格外或绕背", 4),
        RAKE("走三道爪痕之间", 9),
        DIAMOND("沿斜角退出菱形", 9),
        X("向东西或南北离开斜叉", 9),
        NET("贴进方框中心或远离", 6),
        HAMMER("避开锤头和中线", 8),
        OVAL("横移两格离开长斑", 9);
        final String dodge;
        final int reach;

        Shape(String dodge, int reach) {
            this.dodge = dodge;
            this.reach = reach;
        }
    }

    final String title;
    final Shape shape;
    final Effect effect;
    final int damage;
    final String gesture;

    RaidStrike(String title, Shape shape, Effect effect, int damage) {
        this(title, shape, effect, damage, "");
    }

    RaidStrike(String title, Shape shape, Effect effect, int damage, String gesture) {
        this.gesture = gesture;
        this.title = title;
        this.shape = shape;
        this.effect = effect;
        this.damage = damage;
    }

    String cue() {
        return title + " · " + effect.label + " · " + shape.dodge;
    }

    /** Minecraft yaw starts looking south and increases clockwise. */
    static float yaw(double dx, double dz) {
        return Math.hypot(dx, dz) < .001 ? 0 : (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    /** Capture once. Movement and later target changes cannot redirect the cast. */
    Aim aim(double x, double y, double z, double tx, double tz) {
        double dx = tx - x, dz = tz - z, len = Math.hypot(dx, dz);
        if (shape == Shape.MARK
                || shape == Shape.CROSS
                || shape == Shape.DIAMOND
                || shape == Shape.X) return new Aim(this, tx, y, tz, 0, 1);
        double ax = len < .001 ? 0 : dx / len, az = len < .001 ? 1 : dz / len;
        // Lock one of the two lanes over the target. Its neighbour leaves a safe gap.
        if (shape == Shape.OVAL) return new Aim(this, tx, y, tz, ax, az);
        if (shape == Shape.BANDS) return new Aim(this, x - az * 2.5, y, z + ax * 2.5, ax, az);
        return new Aim(this, x, y, z, ax, az);
    }

    interface Point {
        void mark(double x, double y, double z);
    }

    record Aim(RaidStrike spell, double x, double y, double z, double forwardX, double forwardZ) {
        double centerOffset() {
            return switch (spell.shape) {
                case LINE, RAKE -> 5;
                case SWEEP -> 2.25;
                case BANDS, HAMMER -> 4.5;
                default -> 0;
            };
        }

        // BANDS is centred on the passage. Being outside both strips is safe, but
        // only standing in that passage jams the tusks.
        boolean betweenHorns(double px, double py, double pz) {
            if (spell != QUARTZ_OPEN || Math.abs(py - y) > 2.5) return false;
            double dx = px - x, dz = pz - z;
            double ahead = dx * forwardX + dz * forwardZ;
            return ahead >= 0 && ahead <= 9 && Math.abs(dz * forwardX - dx * forwardZ) < 1.25;
        }

        boolean hits(double px, double py, double pz) {
            if (Math.abs(py - y) > 2.5) return false;
            double dx = px - x, dz = pz - z, r2 = dx * dx + dz * dz;
            double ahead = dx * forwardX + dz * forwardZ;
            double side = Math.abs(dz * forwardX - dx * forwardZ);
            return switch (spell.shape) {
                case SWEEP -> ahead >= 0 && ahead <= 4.5 && side <= 5;
                case RAKE -> ahead >= 0 && ahead <= 10 && (side <= 1 || side >= 3 && side <= 5);
                case DIAMOND -> Math.abs(dx) + Math.abs(dz) <= 4;
                case X ->
                        Math.max(Math.abs(dx), Math.abs(dz)) <= 4
                                && Math.abs(Math.abs(dx) - Math.abs(dz)) <= 1;
                case NET ->
                        Math.max(Math.abs(dx), Math.abs(dz)) <= 6
                                && Math.max(Math.abs(dx), Math.abs(dz)) >= 2;
                case HAMMER -> ahead >= 0 && ahead <= 9 && side <= (ahead >= 6 ? 3.5 : 1.125);
                case OVAL -> ahead * ahead / 16 + side * side / 3.0625 <= 1;
                case PULSE -> r2 <= 16;
                case MARK -> r2 <= 9;
                case RING -> r2 >= 4 && r2 <= 49;
                case LINE -> ahead >= 0 && ahead <= 10 && side <= 1.5;
                case FAN -> r2 <= 49 && ahead >= side;
                case CROSS ->
                        Math.max(Math.abs(dx), Math.abs(dz)) <= 5
                                && Math.min(Math.abs(dx), Math.abs(dz)) <= 1;
                case BANDS -> ahead >= 0 && ahead <= 9 && side >= 1.25 && side <= 3.75;
            };
        }

        private void point(Point p, double ahead, double side) {
            p.mark(
                    x + ahead * forwardX - side * forwardZ,
                    y + .18,
                    z + ahead * forwardZ + side * forwardX);
        }

        private void circle(Point p, int samples, int radius) {
            for (int k = 0; k < samples; k++) {
                double a = k * 2 * Math.PI / samples;
                point(p, radius * Math.cos(a), radius * Math.sin(a));
            }
        }

        void outline(Point p) {
            switch (spell.shape) {
                case SWEEP -> {
                    for (int i = -5; i <= 5; i++) {
                        point(p, 0, i);
                        point(p, 4.5, i);
                    }
                }
                case RAKE -> {
                    for (int i = 0; i <= 10; i += 2) {
                        point(p, i, -4);
                        point(p, i, 0);
                        point(p, i, 4);
                    }
                }
                case DIAMOND -> {
                    for (int i = 0; i < 4; i++) {
                        point(p, i, 4 - i);
                        point(p, 4 - i, -i);
                        point(p, -i, i - 4);
                        point(p, i - 4, i);
                    }
                }
                case X -> {
                    for (int i = -4; i <= 4; i++) {
                        point(p, i, i);
                        if (i != 0) point(p, i, -i);
                    }
                }
                case NET -> {
                    for (int i = -6; i < 6; i += 3) {
                        point(p, i, 6);
                        point(p, 6, -i);
                        point(p, -i, -6);
                        point(p, -6, i);
                    }
                    for (int i = -2; i <= 2; i += 4) {
                        point(p, i, 2);
                        point(p, i, -2);
                    }
                }
                case HAMMER -> {
                    for (int i = 0; i < 6; i++) {
                        point(p, i, 1.125);
                        point(p, i, -1.125);
                    }
                    for (int i = -3; i <= 3; i += 2) {
                        point(p, 6, i);
                        point(p, 9, i);
                    }
                }
                case OVAL -> {
                    for (int i = 0; i < 20; i++) {
                        double a = i * Math.PI / 10;
                        point(p, 4 * Math.cos(a), 1.75 * Math.sin(a));
                    }
                }
                case PULSE -> circle(p, 16, 4);
                case MARK -> circle(p, 14, 3);
                case RING -> {
                    circle(p, 8, 2);
                    circle(p, 16, 7);
                }
                case CROSS -> {
                    for (int i = -5; i <= 5; i++) {
                        point(p, i, 0);
                        if (i != 0) point(p, 0, i);
                    }
                }
                case LINE -> {
                    for (int i = 0; i <= 10; i++) {
                        point(p, i, -1.5);
                        point(p, i, 1.5);
                    }
                }
                case BANDS -> {
                    for (int i = 0; i <= 9; i++) {
                        point(p, i, -2.5);
                        point(p, i, 2.5);
                    }
                }
                case FAN -> {
                    for (int i = 0; i < 10; i++) {
                        double a = (i / 9.0 - .5) * Math.PI / 2;
                        point(p, 7 * Math.cos(a), 7 * Math.sin(a));
                    }
                    for (int i = 0; i < 5; i++) {
                        point(p, i, i);
                        point(p, i, -i);
                    }
                }
            }
        }
    }
}
