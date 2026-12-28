package cn.contribution.raid.world;

/** Repeated silhouettes keep the same meaning after a change of scenery or spawn. */
final class ExitBeacons {
    private ExitBeacons() {}

    static void place(RaidLayout l) {
        for (var s : l.sites().values()) {
            if (s.kind() != RaidLayout.Kind.EXIT) continue;
            int type = s.value();
            boolean horizontal = Math.abs(s.at().x()) > Math.abs(s.at().z());
            int dx = horizontal ? Integer.signum(s.at().x()) : 0,
                    dz = horizontal ? 0 : Integer.signum(s.at().z());
            String color =
                    switch (type) {
                        case 0 -> "lime_concrete";
                        case 1 -> "light_blue_concrete";
                        case 2 -> "yellow_concrete";
                        default -> throw new IllegalArgumentException("Unknown exit");
                    };
            // A green ring, one blue blade or two gold blades. Readable from either approach.
            for (int t = -4; t <= 4; t++) {
                int x = s.at().x() + dx + dz * t, z = s.at().z() + dz + dx * t;
                int a = Math.abs(t);
                if (a <= 3) l.set(x, 7, z, l.theme().wall);
                for (int h = 0; h <= 7; h++) {
                    boolean ink =
                            switch (type) {
                                case 0 ->
                                        (a == 3 && h >= 2 && h <= 5)
                                                || a <= 1 && (h == 0 || h == 7)
                                                || a == 2 && (h == 1 || h == 6);
                                case 1 -> a <= 1 && h <= 7 - a;
                                default -> a >= 1 && a <= 2 && h <= 7 - (a - 1);
                            };
                    if (ink) {
                        String fill =
                                (type == 0 ? a == 0 || a == 3 && h == 4 : h == 5)
                                        ? "sea_lantern"
                                        : color;
                        l.set(x, 8 + h, z, fill);
                        if (type == 0 && a == 2) l.set(x, 8 + (h == 1 ? 0 : 7), z, color);
                    }
                }
                // A cut-through threshold emphasises the open face of the gate.
                if (a <= 2)
                    l.set(s.at().x() - 2 * dx + dz * t, 0, s.at().z() - 2 * dz + dx * t, color);
            }
        }
    }
}
