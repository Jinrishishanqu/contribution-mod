package cn.contribution.raid;

/**
 * Fixed footprints shared by rendering, tutorial text and damage. Coordinates are in world space.
 */
enum RaidStrike {
    UNLOAD("卸货冲击", Shape.PULSE, Effect.PUSH, 5),
    TRACK("轨道冲车", Shape.LINE, Effect.PUSH, 6),
    ICE("急冻", Shape.PULSE, Effect.CHILL, 5),
    SLEET("浮冰崩落", Shape.MARK, Effect.CHILL, 5),
    FURNACE("炉口喷焰", Shape.FAN, Effect.BURN, 5),
    CINDER("火线交锋", Shape.CROSS, Effect.BURN, 5),
    THORN("缠根", Shape.MARK, Effect.ROOT, 4),
    SEEDS("蒴果裂击", Shape.FAN, Effect.SAP, 5),
    ECLIPSE("日蚀", Shape.RING, Effect.WEAK, 6),
    SPEAR("日晷射线", Shape.LINE, Effect.MARK, 6),
    UNDERTOW("离岸回流", Shape.BANDS, Effect.PULL, 5),
    SURGE("怒涛", Shape.RING, Effect.PUSH, 5),
    LANTERNS("十字灯阵", Shape.CROSS, Effect.MARK, 5),
    PETALS("落樱斩", Shape.FAN, Effect.WEAK, 6),

    RAM("卸车推杆", Shape.LINE, Effect.PUSH, 3),
    HAIL("冰钉", Shape.MARK, Effect.CHILL, 3),
    SLAG("炉渣飞溅", Shape.PULSE, Effect.BURN, 3),
    NETTLE("棘叶", Shape.FAN, Effect.ROOT, 3),
    DUST("沙幕", Shape.CROSS, Effect.WEAK, 3),
    RIPPLE("涡流", Shape.RING, Effect.PULL, 3),
    PARADE("引灯", Shape.BANDS, Effect.MARK, 3),
    ORBIT("星轨偏折", Shape.BANDS, Effect.CHILL, 5),
    FOLD("折页", Shape.CROSS, Effect.SAP, 5),
    INK("墨印", Shape.MARK, Effect.MARK, 3);

    enum Effect {
        PUSH("击退"),
        PULL("牵引"),
        CHILL("迟缓"),
        BURN("点燃"),
        ROOT("缠足"),
        WEAK("虚弱"),
        MARK("显形"),
        SAP("汲取");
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
        BANDS("避开双道，走中线", 8);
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

    RaidStrike(String title, Shape shape, Effect effect, int damage) {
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
        if (shape == Shape.MARK || shape == Shape.CROSS) return new Aim(this, tx, y, tz, 0, 1);
        double ax = len < .001 ? 0 : dx / len, az = len < .001 ? 1 : dz / len;
        // Lock one of the two lanes over the target. Its neighbour leaves a safe gap.
        if (shape == Shape.BANDS) return new Aim(this, x - az * 2.5, y, z + ax * 2.5, ax, az);
        return new Aim(this, x, y, z, ax, az);
    }

    interface Point {
        void mark(double x, double y, double z);
    }

    record Aim(RaidStrike spell, double x, double y, double z, double forwardX, double forwardZ) {
        double centerOffset() {
            return switch (spell.shape) {
                case LINE -> 5;
                case BANDS -> 4.5;
                default -> 0;
            };
        }

        boolean hits(double px, double py, double pz) {
            if (Math.abs(py - y) > 2.5) return false;
            double dx = px - x, dz = pz - z, r2 = dx * dx + dz * dz;
            double ahead = dx * forwardX + dz * forwardZ;
            double side = Math.abs(dz * forwardX - dx * forwardZ);
            return switch (spell.shape) {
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
