package cn.contribution.task;

import static cn.contribution.account.AccountService.bytesUuid;
import static cn.contribution.account.AccountService.uuidBytes;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;

/**
 * One accumulator per journal batch, built only by the database executor, after replay validation.
 */
public final class TaskProgress {
    private record Work(TaskGoal goal, long time, long count) {}

    private record Change(long id, byte[] worker, int progress, boolean done) {}

    private final Map<UUID, List<Work>> actions = new TreeMap<>();

    public void record(UUID player, String ruleKey, long time, long count) {
        TaskGoal goal = TaskGoal.forRule(ruleKey);
        if (goal != null && count > 0 && time >= 0)
            actions.computeIfAbsent(player, id -> new ArrayList<>())
                    .add(new Work(goal, time, count));
    }

    public void apply(Connection connection) throws SQLException {
        apply(connection, TaskService::databaseTime);
    }

    void apply(Connection connection, TaskService.TimeSource clock) throws SQLException {
        if (actions.isEmpty()) return;
        var workers = new ArrayList<>(actions.keySet());
        for (int i = 0; i < workers.size(); i += 128)
            credit(connection, workers.subList(i, Math.min(i + 128, workers.size())));

        // Reuse the already accepted, replay-checked quantities even for players with no task slot.
        var challenge = new ChallengeProgress();
        actions.forEach(
                (player, jobs) -> {
                    for (var work : jobs)
                        challenge.record(player, work.goal, work.time, work.count);
                });
        challenge.apply(connection, clock);
    }

    private void credit(Connection connection, List<UUID> workers) throws SQLException {
        String placeholders = String.join(",", Collections.nCopies(workers.size(), "?"));
        var changes = new ArrayList<Change>();
        try (var select =
                connection.prepareStatement(
                        "SELECT"
                            + " task_id,worker_slot,goal_key,progress_count,target_count,starts_at,expires_at"
                            + " FROM verified_task WHERE worker_slot IN ("
                                + placeholders
                                + ") ORDER BY worker_slot FOR UPDATE")) {
            int index = 1;
            for (UUID player : workers) select.setBytes(index++, uuidBytes(player));
            try (var row = select.executeQuery()) {
                while (row.next()) {
                    byte[] worker = row.getBytes(2);
                    TaskGoal goal = TaskGoal.find(row.getString(3));
                    int before = row.getInt(4), target = row.getInt(5), total = before;
                    long start = row.getLong(6), end = row.getLong(7);
                    for (var work : actions.get(bytesUuid(worker))) {
                        if (work.goal == goal && work.time >= start && work.time < end) {
                            total += (int) Math.min(target - total, work.count);
                        }
                    }
                    if (total > before)
                        changes.add(new Change(row.getLong(1), worker, total, total == target));
                }
            }
        }
        if (changes.isEmpty()) return;
        // Reserve the payout here, never acquire a wallet lock while holding activity locks.
        try (var update =
                connection.prepareStatement(
                        "UPDATE verified_task SET"
                            + " progress_count=?,phase=?,worker_slot=?,payee_uuid=?,retry_at=?,"
                            + " completed_at=CASE WHEN ? THEN CURRENT_TIMESTAMP(6) ELSE NULL END"
                            + " WHERE task_id=? AND phase='TAKEN'")) {
            for (var change : changes) {
                update.setInt(1, change.progress);
                update.setString(2, change.done ? "DONE" : "TAKEN");
                update.setBytes(3, change.done ? null : change.worker);
                update.setBytes(4, change.done ? change.worker : null);
                if (change.done) update.setLong(5, 0L);
                else update.setNull(5, java.sql.Types.BIGINT);
                update.setBoolean(6, change.done);
                update.setLong(7, change.id);
                update.addBatch();
            }
            update.executeBatch();
            for (var change : changes)
                if (change.done)
                    TaskSettlement.notifyPublisher(
                            connection, change.id, "委托已完成", "服务器已自动验收，将按原委托发放奖励。");
        }
    }
}
