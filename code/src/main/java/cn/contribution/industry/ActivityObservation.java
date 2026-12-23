package cn.contribution.industry;

import cn.contribution.industry.activity.ActivityGroup;
import cn.contribution.industry.activity.ActivityRule;
import cn.contribution.industry.activity.ActivityRules;
import cn.contribution.telemetry.Telemetry;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Database worker only. Keep a bounded set of details alongside each player's sorted ledger. */
final class ActivityObservation {
    private static final int DETAILS = 3;

    private record Category(BuiltInIndustry industry, ActivityGroup group, boolean prospect) {}

    private final UUID player;
    private final Map<Category, Breakdown> groups = new LinkedHashMap<>();
    private long hour = -1, gameDay = -1;
    private boolean late;
    private ActivityRule rule;
    private long portions, digging, potential;

    ActivityObservation(UUID player) {
        this.player = player;
    }

    void begin(long hour, long gameDay, boolean late, ActivityRule rule, long portions) {
        if (this.hour != hour || this.gameDay != gameDay || this.late != late) flush();
        this.hour = hour;
        this.gameDay = gameDay;
        this.late = late;
        this.rule = rule;
        this.portions = portions;
        digging = potential = 0;
    }

    void prospect(long digging, long potential) {
        this.digging = digging;
        this.potential = potential;
    }

    void score(
            ActivityGroup group,
            boolean prospect,
            long raw,
            long discounted,
            long hourly,
            long paid) {
        // A partial travel unit stays in the ledger. A partial mining unit may unlock a bonus.
        if (raw == 0 && (prospect || digging == 0 && potential == 0)) return;
        var category =
                new Category(
                        prospect ? BuiltInIndustry.MINING_METALLURGY : rule.industry(),
                        group,
                        prospect);
        var breakdown = groups.computeIfAbsent(category, ignored -> new Breakdown());
        // A recovery journal may contain obsolete or arbitrary strings. Never log them.
        var known = ActivityRules.byKey(rule.key());
        var line = new Line(known == null ? "other" : known.key());
        line.portions = prospect ? 0 : portions;
        line.digging = prospect ? 0 : digging;
        line.potential = prospect ? 0 : potential;
        line.raw = raw;
        line.discounted = discounted;
        line.paid = paid;
        line.hourLost = discounted - hourly;
        line.dayLost = hourly - paid;
        line.rules = 1;
        breakdown.add(line);
    }

    void flush() {
        for (var entry : groups.entrySet()) {
            var group = entry.getKey();
            var rows = entry.getValue();
            for (Line line : rows.top) if (line != null) emit(group, line);
            if (rows.rest.rules > 0) emit(group, rows.rest);
        }
        groups.clear();
    }

    private void emit(Category category, Line line) {
        Telemetry.committed(
                "activity_score",
                player,
                "epoch_hour",
                hour,
                "game_day",
                gameDay,
                "industry",
                "contribution:" + category.industry.path(),
                "group",
                category.group.name().toLowerCase(Locale.ROOT),
                "rule",
                line.rule,
                "prospect",
                category.prospect,
                "late",
                late,
                "portions",
                line.portions,
                "raw_points",
                line.raw,
                "discounted_units",
                line.discounted,
                "paid_units",
                line.paid,
                "hour_lost_units",
                line.hourLost,
                "day_lost_units",
                line.dayLost,
                "dig_points",
                line.digging,
                "ore_points",
                line.potential,
                "rules",
                line.rules);
    }

    private static final class Breakdown {
        private final Line[] top = new Line[DETAILS];
        private final Line rest = new Line("other");

        // Ties keep the input order, which is already sorted by rule key.
        void add(Line line) {
            if (!line.rule.equals("other")) {
                for (int i = 0; i < top.length; i++) {
                    if (top[i] == null) {
                        top[i] = line;
                        return;
                    }
                    if (line.raw > top[i].raw) {
                        var previous = top[i];
                        top[i] = line;
                        line = previous;
                    }
                }
            }
            rest.merge(line);
        }
    }

    private static final class Line {
        final String rule;
        long portions, raw, discounted, paid, hourLost, dayLost, digging, potential;
        int rules;

        Line(String rule) {
            this.rule = rule;
        }

        void merge(Line next) {
            portions = add(portions, next.portions);
            raw = add(raw, next.raw);
            discounted = add(discounted, next.discounted);
            paid = add(paid, next.paid);
            hourLost = add(hourLost, next.hourLost);
            dayLost = add(dayLost, next.dayLost);
            digging = add(digging, next.digging);
            potential = add(potential, next.potential);
            rules += next.rules;
        }

        private static long add(long left, long right) {
            return left + Math.min(right, Long.MAX_VALUE - left);
        }
    }
}
