package cn.contribution.task;

import static cn.contribution.account.AccountService.uuidBytes;
import static cn.contribution.task.WeeklyChallenge.GRACE;
import static cn.contribution.task.WeeklyChallenge.WEEK;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** Database-thread only. The journal batch, scores and any personal tasks commit together. */
final class ChallengeProgress {
    private static final long CAP = Integer.MAX_VALUE;
    private final Map<Long, Map<UUID, long[]>> byWeek = new TreeMap<>();

    void record(UUID player, TaskGoal goal, long seconds, long count) {
        long week = WeeklyChallenge.start(seconds);
        var objectives = WeeklyChallenge.theme(week).objectives;
        for (int i = 0; i < objectives.size(); i++) {
            if (objectives.get(i).goal() != goal) continue;
            long[] row =
                    byWeek.computeIfAbsent(week, k -> new TreeMap<>())
                            .computeIfAbsent(player, k -> new long[3]);
            row[i] += Math.min(CAP - row[i], count);
            return;
        }
    }

    void apply(Connection c, TaskService.TimeSource clock) throws SQLException {
        if (byWeek.isEmpty()) return;
        long now = clock.now(c);
        for (var entry : byWeek.entrySet()) {
            long week = entry.getKey();
            if (week > now || now >= week + WEEK + GRACE) continue;
            WeeklyChallenge.ensure(c, week);
            // Only near the boundary can a capture transaction overlap with settlement.
            // Recheck under the week lock there; never take this lock on normal contributions.
            if (now >= week + WEEK - GRACE && !stillOpen(c, week)) continue;
            add(c, week, entry.getValue());
        }
    }

    private static boolean stillOpen(Connection c, long week) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT closed_at FROM verified_challenge_week WHERE week_start=? FOR"
                                + " UPDATE")) {
            q.setLong(1, week);
            try (var r = q.executeQuery()) {
                return r.next() && r.getObject(1) == null;
            }
        }
    }

    private static void add(Connection c, long week, Map<UUID, long[]> rows) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "INSERT INTO"
                            + " verified_challenge_score(week_start,player_uuid,goal_a,goal_b,goal_c)"
                            + " VALUES(?,?,?,?,?) ON DUPLICATE KEY UPDATE goal_a=LEAST("
                                + CAP
                                + ",goal_a+VALUES(goal_a)),"
                                + "goal_b=LEAST("
                                + CAP
                                + ",goal_b+VALUES(goal_b)),"
                                + "goal_c=LEAST("
                                + CAP
                                + ",goal_c+VALUES(goal_c))")) {
            int n = 0;
            for (var entry : rows.entrySet()) {
                q.setLong(1, week);
                q.setBytes(2, uuidBytes(entry.getKey()));
                for (int i = 0; i < 3; i++) q.setLong(3 + i, entry.getValue()[i]);
                q.addBatch();
                if (++n == 128) {
                    q.executeBatch();
                    q.clearBatch();
                    n = 0;
                }
            }
            if (n > 0) q.executeBatch();
        }
    }
}
