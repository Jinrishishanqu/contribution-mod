package cn.contribution.task;

import static cn.contribution.account.AccountService.bytesUuid;
import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.account.EconomyLedger;

import java.sql.*;
import java.util.*;

/**
 * The task row is the durable payment queue. Do not depend on the lifetime of transaction history.
 */
final class TaskSettlement {
    record Payment(UUID player, int amount, String message) {}

    private TaskSettlement() {}

    static void notifyPublisher(Connection c, long id, String title, String body)
            throws SQLException {
        try (var q =
                c.prepareStatement("SELECT publisher_uuid FROM verified_task WHERE task_id=?")) {
            q.setLong(1, id);
            try (var r = q.executeQuery()) {
                if (r.next() && r.getBytes(1) != null)
                    cn.contribution.mail.PostOffice.send(
                            c,
                            bytesUuid(r.getBytes(1)),
                            "task:" + id + ":" + UUID.randomUUID(),
                            "task",
                            title + " #" + id,
                            body,
                            "task");
            }
        }
    }

    static void expire(Connection c, long now) throws SQLException {
        // Keep a short flush window for actions captured before the actual deadline.
        for (String phase : List.of("TAKEN", "OPEN")) {
            List<Long> expired = new ArrayList<>();
            try (var q =
                    c.prepareStatement(
                            "SELECT task_id FROM verified_task WHERE phase=? AND expires_at<=?"
                                    + " ORDER BY expires_at,task_id LIMIT 32 FOR UPDATE")) {
                q.setString(1, phase);
                q.setLong(2, now - 60);
                try (var r = q.executeQuery()) {
                    while (r.next()) expired.add(r.getLong(1));
                }
            }
            if (expired.isEmpty()) continue;
            try (var q =
                    c.prepareStatement(
                            "UPDATE verified_task SET"
                                + " phase='EXPIRED',worker_slot=NULL,payee_uuid=publisher_uuid,"
                                + " retry_at=CASE WHEN publisher_uuid IS NULL THEN NULL ELSE 0 END"
                                + " WHERE task_id=? AND phase=?")) {
                for (long id : expired) {
                    q.setLong(1, id);
                    q.setString(2, phase);
                    q.addBatch();
                }
                q.executeBatch();
            }
        }
    }

    static List<Payment> maintain(Connection c, long now, String server) throws SQLException {
        Map<UUID, List<Long>> due = new TreeMap<>();
        try (var q =
                c.prepareStatement(
                        "SELECT payee_uuid,task_id FROM verified_task WHERE retry_at<=? ORDER BY"
                                + " retry_at,task_id LIMIT 32")) {
            q.setLong(1, now);
            try (var r = q.executeQuery()) {
                while (r.next())
                    due.computeIfAbsent(bytesUuid(r.getBytes(1)), ignored -> new ArrayList<>())
                            .add(r.getLong(2));
            }
        }
        List<Payment> result = new ArrayList<>();
        for (var entry : due.entrySet()) {
            var player = entry.getKey();
            try (var q =
                    c.prepareStatement(
                            "SELECT balance FROM contribution_account WHERE player_uuid=? FOR"
                                    + " UPDATE")) {
                q.setBytes(1, uuidBytes(player));
                try (var r = q.executeQuery()) {
                    r.next();
                }
            }
            for (long id : entry.getValue()) {
                Payment payment = pay(c, id, player, now, server);
                if (payment != null) result.add(payment);
            }
        }
        return result;
    }

    static String collect(Connection c, UUID player, long now, String server) throws SQLException {
        var ids = new ArrayList<Long>();
        try (var q =
                c.prepareStatement(
                        "SELECT task_id FROM verified_task WHERE payee_uuid=? ORDER BY task_id"
                                + " LIMIT 32")) {
            q.setBytes(1, uuidBytes(player));
            try (var r = q.executeQuery()) {
                while (r.next()) ids.add(r.getLong(1));
            }
        }
        if (ids.isEmpty()) return "当前没有任务待收款";
        int total = 0;
        for (long id : ids) {
            var payment = pay(c, id, player, now, server);
            if (payment != null) total += payment.amount;
        }
        return total == 0 ? "到账空间不足，待收款仍保留" : "已收到任务款 " + total + " 点，未能入账的部分继续保留";
    }

    /** Called with the payee account locked. Re-check the payee after locking the current row. */
    static Payment pay(Connection c, long id, UUID player, long now, String server)
            throws SQLException {
        int reward;
        boolean refund, system;
        TaskGoal goal;
        try (var q =
                c.prepareStatement(
                        "SELECT phase,publisher_uuid,goal_key,reward,payee_uuid FROM verified_task"
                                + " WHERE task_id=? FOR UPDATE")) {
            q.setLong(1, id);
            try (var r = q.executeQuery()) {
                if (!r.next() || !Arrays.equals(r.getBytes(5), uuidBytes(player))) return null;
                refund = !"DONE".equals(r.getString(1));
                system = r.getBytes(2) == null;
                goal = TaskGoal.find(r.getString(3));
                reward = r.getInt(4);
            }
        }
        String type = refund ? "TASK_REFUND" : "TASK_REWARD";
        String label = "任务 #" + id + " " + goal.label() + (refund ? " · 退回本金" : " · 完成奖励");
        var paid =
                EconomyLedger.change(
                        c,
                        player,
                        reward,
                        system && !refund,
                        type,
                        "contribution:task",
                        label,
                        server,
                        TaskService.token(id + ":" + type));
        if (!paid.success()) {
            try (var retry =
                    c.prepareStatement("UPDATE verified_task SET retry_at=? WHERE task_id=?")) {
                retry.setLong(1, now + 300);
                retry.setLong(2, id);
                retry.executeUpdate();
            }
            return null;
        }
        try (var clear =
                c.prepareStatement(
                        "UPDATE verified_task SET retry_at=NULL,payee_uuid=NULL WHERE task_id=?")) {
            clear.setLong(1, id);
            if (clear.executeUpdate() != 1) throw new SQLException("Missing task payment");
        }
        cn.contribution.mail.PostOffice.send(
                c,
                player,
                "payout:" + id + ":" + type,
                "task",
                refund ? "委托本金已退回" : "任务奖励到账",
                label + "，到账 " + reward + " 点。",
                "task");
        TaskService.event(player, refund ? "refunded" : "paid", goal, reward);
        return new Payment(player, reward, label + " +" + reward + " 点");
    }
}
