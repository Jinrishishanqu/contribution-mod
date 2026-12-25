package cn.contribution.task;

import static cn.contribution.account.AccountService.uuidBytes;
import static cn.contribution.task.TaskGoal.*;

import cn.contribution.chronicle.ChronicleService;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;

/** A UTC Monday period shared by all statistics nodes. Rewards are collectible medals only. */
public final class WeeklyChallenge {
    static final long WEEK = 604800;
    static final long GRACE = 60;
    // 1970-01-05 was the first Monday on or after the Unix epoch.
    private static final long FIRST = 4 * 86400;
    private static final int THEME_COUNT = 8;

    private WeeklyChallenge() {}

    public record Goal(TaskGoal goal, int target, int personalMinimum, long total, long mine) {}

    public record Result(
            long weekStart,
            String title,
            boolean won,
            int participants,
            int recipients,
            boolean awarded) {}

    public record Board(
            long weekStart,
            String title,
            int scale,
            int participants,
            List<Goal> goals,
            boolean won,
            boolean eligible,
            boolean countingHere,
            List<Result> history) {}

    record Objective(TaskGoal goal, int base) {
        int minimum() {
            return (base + 7) / 8;
        }
    }

    /** Keys and slot assignments also interpret pending batches at upgrade time. */
    enum Theme {
        REDSTONE("红石工业", WIRING, 256, OBSERVER, 64, COMPARATOR, 32),
        HARVEST("丰收时节", CARROTS, 256, WHEAT, 256, POTATOES, 256),
        RAILWAY("铁道交通", RAILS, 256, POWERED_RAIL, 48, REPEATER, 32),
        EXPEDITION("荒野远征", HOSTILE, 128, FISHING, 16, OBSIDIAN, 32),
        FACTORY("自动制造", CRAFTER, 16, HOPPER, 64, DROPPER, 32),
        MARKET("村庄集市", TRADE, 64, BREEDING, 12, SHEAR, 32),
        LIGHTS("灯火通明", BRICKS, 256, SEA_LANTERN, 64, GLASS, 128),
        DEPTHS("深岩探采", STONE, 1024, DEEPSLATE, 512, DEBRIS, 2);

        final String title;
        final List<Objective> objectives;

        Theme(String title, TaskGoal a, int x, TaskGoal b, int y, TaskGoal c, int z) {
            this.title = title;
            this.objectives =
                    List.of(new Objective(a, x), new Objective(b, y), new Objective(c, z));
        }

        boolean eligible(long[] counts) {
            for (int i = 0; i < 3; i++) if (counts[i] >= objectives.get(i).minimum()) return true;
            return false;
        }

        boolean won(long[] counts, int scale) {
            for (int i = 0; i < 3; i++)
                if (counts[i] < objectives.get(i).base() * scale) return false;
            return true;
        }
    }

    private static final Theme[] CYCLE = Theme.values();

    public static String titleFor(String key) {
        return Theme.valueOf(key).title;
    }

    static long start(long seconds) {
        return Math.floorDiv(seconds - FIRST, WEEK) * WEEK + FIRST;
    }

    static Theme theme(long week) {
        return CYCLE[Math.floorMod(Math.floorDiv(week - FIRST, WEEK), THEME_COUNT)];
    }

    /** One indexed aggregate for the collection page, including themes yet to be earned. */
    public static List<String> medals(Connection c, UUID player) throws SQLException {
        var counts = new HashMap<String, Long>();
        try (var q =
                c.prepareStatement(
                        "SELECT theme_key,COUNT(*) FROM verified_challenge_medal WHERE"
                                + " player_uuid=? GROUP BY theme_key")) {
            q.setBytes(1, uuidBytes(player));
            try (var r = q.executeQuery()) {
                while (r.next()) counts.put(r.getString(1), r.getLong(2));
            }
        }
        var result = new ArrayList<String>();
        for (var t : CYCLE) {
            long count = counts.getOrDefault(t.name(), 0L);
            result.add(t.title + " · " + (count > 0 ? count + " 枚" : "未收集"));
        }
        return List.copyOf(result);
    }

    private static int factor(Connection c, long week) throws SQLException {
        var previous = theme(week - WEEK).objectives;
        // A passer-by placing a single redstone wire should not inflate next week's difficulty.
        try (var q =
                c.prepareStatement(
                        "SELECT 1 FROM verified_challenge_score WHERE week_start=? AND (goal_a>=?"
                                + " OR goal_b>=? OR goal_c>=?) LIMIT 6")) {
            q.setLong(1, week - WEEK);
            for (int i = 0; i < 3; i++) q.setInt(i + 2, previous.get(i).minimum());
            int count = 0;
            try (var r = q.executeQuery()) {
                while (r.next()) count++;
            }
            return Math.max(1, count);
        }
    }

    private static int scale(Connection c, long week) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT scale_factor FROM verified_challenge_week WHERE week_start=?")) {
            q.setLong(1, week);
            try (var r = q.executeQuery()) {
                return r.next() ? r.getInt(1) : 0;
            }
        }
    }

    /** The first committed snapshot wins. No update of the week row on ordinary activity. */
    static void ensure(Connection c, long week) throws SQLException {
        if (scale(c, week) != 0) return;
        try (var q =
                c.prepareStatement(
                        "INSERT INTO verified_challenge_week(week_start,theme_key,scale_factor)"
                                + " VALUES (?,?,?) ON DUPLICATE KEY UPDATE"
                                + " week_start=VALUES(week_start)")) {
            q.setLong(1, week);
            q.setString(2, theme(week).name());
            q.setInt(3, factor(c, week));
            q.executeUpdate();
        }
    }

    private static List<Result> history(Connection c, UUID player) throws SQLException {
        var list = new ArrayList<Result>();
        try (var q =
                c.prepareStatement(
                        "SELECT"
                            + " w.week_start,w.theme_key,w.succeeded,w.participants,w.medal_count,m.player_uuid"
                            + " FROM verified_challenge_week w LEFT JOIN verified_challenge_medal m"
                            + " ON m.week_start=w.week_start AND m.player_uuid=? WHERE w.closed_at"
                            + " IS NOT NULL ORDER BY w.week_start DESC LIMIT 3")) {
            q.setBytes(1, uuidBytes(player));
            try (var r = q.executeQuery()) {
                while (r.next()) {
                    list.add(
                            new Result(
                                    r.getLong(1),
                                    Theme.valueOf(r.getString(2)).title,
                                    r.getBoolean(3),
                                    r.getInt(4),
                                    r.getInt(5),
                                    r.getBytes(6) != null));
                }
            }
        }
        return List.copyOf(list);
    }

    static Board board(Connection c, UUID player, long now, boolean countingHere)
            throws SQLException {
        long week = start(now);
        var t = theme(week);
        int scale = scale(c, week);
        if (scale == 0) scale = factor(c, week);
        long[] total = new long[3], mine = new long[3];
        int players;
        try (var q =
                c.prepareStatement(
                        "SELECT COUNT(*),SUM(goal_a),SUM(goal_b),SUM(goal_c),MAX(CASE WHEN"
                            + " player_uuid=? THEN goal_a ELSE 0 END),MAX(CASE WHEN player_uuid=?"
                            + " THEN goal_b ELSE 0 END),MAX(CASE WHEN player_uuid=? THEN goal_c"
                            + " ELSE 0 END) FROM verified_challenge_score WHERE week_start=?")) {
            for (int i = 1; i <= 3; i++) q.setBytes(i, uuidBytes(player));
            q.setLong(4, week);
            try (var r = q.executeQuery()) {
                r.next();
                players = r.getInt(1);
                for (int i = 0; i < 3; i++) {
                    total[i] = r.getLong(i + 2);
                    mine[i] = r.getLong(i + 5);
                }
            }
        }
        var goals = new ArrayList<Goal>();
        for (int i = 0; i < 3; i++) {
            var o = t.objectives.get(i);
            goals.add(new Goal(o.goal(), o.base() * scale, o.minimum(), total[i], mine[i]));
        }
        return new Board(
                week,
                t.title,
                scale,
                players,
                List.copyOf(goals),
                t.won(total, scale),
                t.eligible(mine),
                countingHere,
                history(c, player));
    }

    /**
     * One overdue week per scheduler round. The week lock is never held by ordinary contributors.
     */
    static void maintain(Connection c, long now) throws SQLException {
        ensure(c, start(now));
        try (var q =
                c.prepareStatement(
                        "SELECT week_start,theme_key,scale_factor FROM verified_challenge_week"
                            + " WHERE closed_at IS NULL AND week_start<=? ORDER BY week_start LIMIT"
                            + " 1 FOR UPDATE")) {
            q.setLong(1, now - WEEK - GRACE);
            try (var r = q.executeQuery()) {
                if (!r.next()) return;
                close(c, r.getLong(1), Theme.valueOf(r.getString(2)), r.getInt(3), now);
            }
        }
    }

    private static void close(Connection c, long week, Theme theme, int scale, long now)
            throws SQLException {
        List<byte[]> eligible = new ArrayList<>();
        long[] total = new long[3];
        int players = 0;
        try (var q =
                c.prepareStatement(
                        "SELECT player_uuid,goal_a,goal_b,goal_c FROM verified_challenge_score"
                                + " WHERE week_start=? ORDER BY player_uuid FOR UPDATE")) {
            q.setLong(1, week);
            try (var r = q.executeQuery()) {
                while (r.next()) {
                    players++;
                    long[] personal = {r.getLong(2), r.getLong(3), r.getLong(4)};
                    for (int i = 0; i < 3; i++) total[i] += personal[i];
                    if (theme.eligible(personal)) eligible.add(r.getBytes(1));
                }
            }
        }
        boolean won = theme.won(total, scale);
        if (won) {
            try (var q =
                    c.prepareStatement(
                            "INSERT INTO verified_challenge_medal(week_start,player_uuid,theme_key)"
                                    + " VALUES(?,?,?)")) {
                for (var player : eligible) {
                    q.setLong(1, week);
                    q.setBytes(2, player);
                    q.setString(3, theme.name());
                    q.addBatch();
                }
                if (!eligible.isEmpty()) q.executeBatch();
            }
            for (var bytes : eligible) {
                var player = cn.contribution.account.AccountService.bytesUuid(bytes);
                cn.contribution.mail.PostOffice.send(
                        c,
                        player,
                        "challenge:" + week + ":" + player,
                        "award",
                        "获得全服挑战纪念章",
                        "本周「" + theme.title + "」达成，你的纪念章已收录到图鉴。",
                        "profile album");
            }
            ChronicleService.challenge(c, week, theme.title, week + WEEK);
        }
        try (var q =
                c.prepareStatement(
                        "UPDATE verified_challenge_week SET"
                                + " closed_at=?,succeeded=?,participants=?,medal_count=? WHERE"
                                + " week_start=? AND closed_at IS NULL")) {
            q.setLong(1, now);
            q.setBoolean(2, won);
            q.setInt(3, players);
            q.setInt(4, won ? eligible.size() : 0);
            q.setLong(5, week);
            if (q.executeUpdate() != 1) throw new SQLException("Concurrent challenge settlement");
        }
    }
}
