package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout.Theme;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.SplittableRandom;
import java.util.stream.Collectors;

/** A draw belongs to the round. No player id, request order, block or loot RNG participates. */
record RaidCast(RaidThreat boss, RaidThreat west, RaidThreat east) {
    private static final long CAST_SEED = 0x55B71CB2A9813F65L;
    private static final EnumMap<Theme, List<RaidThreat>> ROSTER = new EnumMap<>(Theme.class);

    static {
        for (var theme : Theme.values()) {
            var all = new ArrayList<RaidThreat>();
            for (var e : RaidThreat.values()) if (e.theme == theme && e.boss()) all.add(e);
            if (all.size() != 3) throw new IllegalStateException("Boss roster " + theme);
            for (var e : RaidThreat.values()) if (e.theme == theme && !e.boss()) all.add(e);
            if (all.size() != 11) throw new IllegalStateException("Elite roster " + theme);
            ROSTER.put(theme, List.copyOf(all));
        }
    }

    RaidCast {
        if (!boss.boss()
                || west.boss()
                || east.boss()
                || west == east
                || west.theme != boss.theme
                || east.theme != boss.theme
                || west.relic != east.relic) throw new IllegalArgumentException("Mixed encounter");
    }

    static List<RaidThreat> roster(Theme theme) {
        return ROSTER.get(theme);
    }

    static String candidates(Theme theme) {
        return roster(theme).subList(0, 3).stream()
                .map(e -> e.title.substring(e.title.lastIndexOf(' ') + 1))
                .collect(Collectors.joining(" / "));
    }

    static RaidCast draw(Theme theme, long seed) {
        var rng = new SplittableRandom(seed ^ CAST_SEED ^ (theme.ordinal() * 0x9E3779B97F4A7C15L));
        var table = roster(theme);
        int boss = rng.nextInt(3);
        int first = 3 + rng.nextInt(8);
        int other = 3 + rng.nextInt(7);
        if (other >= first) other++;
        return new RaidCast(table.get(boss), table.get(first), table.get(other));
    }

    List<RaidThreat> present() {
        return List.of(boss, west, east);
    }

    boolean contains(RaidThreat enemy) {
        return enemy == boss || enemy == west || enemy == east;
    }
}
