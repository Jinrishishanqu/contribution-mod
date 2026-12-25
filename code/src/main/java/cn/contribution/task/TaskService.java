package cn.contribution.task;

import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.account.EconomyLedger;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;
import cn.contribution.telemetry.Telemetry;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/**
 * The account row serializes decisions by the same player. Task rows arbitrate different players.
 */
public final class TaskService {
    public record Board(int balance, List<Card> offers, List<Card> mine) {}

    public record Card(
            long id,
            TaskGoal goal,
            int target,
            int reward,
            int fee,
            String publisher,
            String worker,
            int progress,
            long startsAt,
            long expiresAt,
            String status,
            boolean own,
            boolean assigned,
            boolean pending) {}

    private record Owner(UUID uuid, String name, int balance) {}

    private static final long DAY = 86400;
    // Coprime pool sizes spread every combination over 11 * 13 * 9 UTC days.
    private static final TaskGoal.Group[] POOLS = TaskGoal.Group.values();
    private final DatabaseService db;
    private final ServerConfig config;
    private final TimeSource clock;
    private volatile boolean working;
    private volatile boolean challengeWorking;
    private int challengeCountdown;

    interface TimeSource {
        long now(Connection c) throws SQLException;
    }

    public TaskService(DatabaseService db, ServerConfig config) {
        this(db, config, TaskService::databaseTime);
    }

    TaskService(DatabaseService db, ServerConfig config, TimeSource clock) {
        this.db = db;
        this.config = config;
        this.clock = clock;
    }

    static long databaseTime(Connection c) throws SQLException {
        try (var q = c.createStatement();
                var r = q.executeQuery("SELECT CURRENT_TIMESTAMP(6)")) {
            r.next();
            return r.getTimestamp(1, Calendar.getInstance(TimeZone.getTimeZone("UTC")))
                    .toInstant()
                    .getEpochSecond();
        }
    }

    public static int fee(int reward) {
        return (reward + 9) / 10;
    }

    static UUID token(String name) {
        return UUID.nameUUIDFromBytes(
                ("contribution:task:" + name).getBytes(StandardCharsets.UTF_8));
    }

    private static boolean dailyTaken(Connection c, UUID player, long day) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT 1 FROM verified_task WHERE worker_uuid=? AND daily_day=?")) {
            q.setBytes(1, uuidBytes(player));
            q.setLong(2, day);
            try (var r = q.executeQuery()) {
                return r.next();
            }
        }
    }

    // Preserve the first three IDs on rollout day. The second pass is half a rotation away,
    // keeping both choices distinct and every goal equally frequent within its group.
    static List<Card> dailyOffers(long day) {
        var offers = new ArrayList<Card>(2 * POOLS.length);
        for (int slot = 0; slot < 2 * POOLS.length; slot++) offers.add(dailyCard(slot, day));
        return List.copyOf(offers);
    }

    static Card dailyCard(int slot, long day) {
        int group = slot % POOLS.length;
        var pool = POOLS[group].goals();
        int offset = slot < POOLS.length ? 0 : pool.size() / 2;
        TaskGoal goal = pool.get(Math.floorMod(day + group + offset, pool.size()));
        return new Card(
                goal.dailyId(day),
                goal,
                goal.base(),
                5,
                0,
                "系统",
                "",
                0,
                0,
                (day + 1) * DAY,
                "OPEN",
                false,
                false,
                false);
    }

    private static Owner account(Connection c, UUID player, boolean lock) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT player_name,balance FROM contribution_account WHERE player_uuid=?"
                                + (lock ? " FOR UPDATE" : ""))) {
            q.setBytes(1, uuidBytes(player));
            try (var r = q.executeQuery()) {
                if (!r.next()
                        || cn.contribution.account.AccountIdentityService.isBotName(r.getString(1)))
                    return null;
                return new Owner(player, r.getString(1), r.getInt(2));
            }
        }
    }

    private static boolean hasRequest(Connection c, UUID key) throws SQLException {
        try (var q = c.prepareStatement("SELECT 1 FROM verified_task WHERE request_id=?")) {
            q.setBytes(1, uuidBytes(key));
            try (var r = q.executeQuery()) {
                return r.next();
            }
        }
    }

    private static Card card(ResultSet r, UUID player) throws SQLException {
        byte[] id = uuidBytes(player);
        return new Card(
                r.getLong("task_id"),
                TaskGoal.find(r.getString("goal_key")),
                r.getInt("target_count"),
                r.getInt("reward"),
                r.getInt("fee"),
                r.getString("publisher_name"),
                Objects.requireNonNullElse(r.getString("worker_name"), ""),
                r.getInt("progress_count"),
                r.getLong("starts_at"),
                r.getLong("expires_at"),
                r.getString("phase"),
                Arrays.equals(id, r.getBytes("publisher_uuid")),
                Arrays.equals(id, r.getBytes("worker_uuid")),
                Arrays.equals(id, r.getBytes("payee_uuid")));
    }

    public CompletableFuture<WeeklyChallenge.Board> challenge(UUID player) {
        boolean counting = Arrays.asList(config.statisticsServers).contains(config.serverId);
        return db.transaction(
                c -> {
                    if (account(c, player, false) == null)
                        throw new SQLException("Missing task account");
                    return WeeklyChallenge.board(c, player, clock.now(c), counting);
                });
    }

    /** Search and the board must return exactly the same available tasks, including daily picks. */
    public static List<Card> visibleOffers(Connection c, UUID player, long now)
            throws SQLException {
        long day = now / DAY;
        List<Card> offers = new ArrayList<>();
        if (!dailyTaken(c, player, day)) offers.addAll(dailyOffers(day));
        try (var q =
                c.prepareStatement(
                        "SELECT * FROM verified_task WHERE phase='OPEN' AND"
                                + " expires_at>? ORDER BY task_id DESC LIMIT 60")) {
            q.setLong(1, now);
            try (var r = q.executeQuery()) {
                while (r.next()) offers.add(card(r, player));
            }
        }
        return List.copyOf(offers);
    }

    public CompletableFuture<Board> board(UUID player) {
        return db.transaction(
                c -> {
                    Owner a = account(c, player, false);
                    if (a == null) throw new SQLException("Missing task account");
                    var offers = visibleOffers(c, player, clock.now(c));
                    List<Card> mine = new ArrayList<>();
                    try (var q =
                            c.prepareStatement(
                                    "SELECT * FROM verified_task WHERE publisher_uuid=? OR"
                                            + " worker_uuid=? ORDER BY CASE WHEN phase IN"
                                            + " ('OPEN','TAKEN') THEN 0 WHEN payee_uuid IS NOT NULL"
                                            + " THEN 1 ELSE 2 END, task_id DESC LIMIT 40")) {
                        q.setBytes(1, uuidBytes(player));
                        q.setBytes(2, uuidBytes(player));
                        try (var r = q.executeQuery()) {
                            while (r.next()) mine.add(card(r, player));
                        }
                    }
                    return new Board(a.balance, List.copyOf(offers), List.copyOf(mine));
                });
    }

    @FunctionalInterface
    private interface Action {
        String apply(Connection c, Owner owner, long now) throws SQLException;
    }

    private CompletableFuture<String> command(UUID player, Action op) {
        return db.transaction(
                c -> {
                    Owner a = account(c, player, true);
                    return a == null ? "当前账户不能使用任务系统" : op.apply(c, a, clock.now(c));
                });
    }

    public CompletableFuture<String> publish(
            UUID player, TaskGoal goal, int target, int reward, UUID request) {
        if (goal == null
                || request == null
                || target < 1
                || target > 10000
                || reward < 5
                || reward > 200)
            return CompletableFuture.completedFuture("任务参数无效，数量 1–10000，奖励 5–200 点");
        return command(
                player,
                (c, owner, now) -> {
                    UUID key = token("post:" + player + ":" + request);
                    if (hasRequest(c, key)) return "该发布请求已处理，请查看我的任务";
                    int charge = fee(reward);
                    if (owner.balance < reward + charge)
                        return "余额不足，奖励与手续费合计 " + (reward + charge) + " 点";
                    try (var q =
                            c.prepareStatement(
                                    "SELECT COUNT(*) FROM verified_task WHERE publisher_uuid=? AND"
                                            + " phase IN ('OPEN','TAKEN')")) {
                        q.setBytes(1, uuidBytes(player));
                        try (var r = q.executeQuery()) {
                            r.next();
                            if (r.getInt(1) >= 3) return "最多同时发布 3 份委托";
                        }
                    }
                    long id =
                            insert(
                                    c,
                                    key,
                                    owner,
                                    null,
                                    goal,
                                    target,
                                    reward,
                                    charge,
                                    now,
                                    now - now % 5 + 3 * DAY);
                    debit(c, player, id, reward, "TASK_POST", "托管奖励");
                    debit(c, player, id, charge, "TASK_FEE", "发布手续费");
                    event(player, "posted", goal, reward);
                    return "已发布 #" + id + "，托管 " + reward + " 点，扣除手续费 " + charge + " 点。";
                });
    }

    private void debit(Connection c, UUID player, long id, int amount, String type, String label)
            throws SQLException {
        var result =
                EconomyLedger.change(
                        c,
                        player,
                        -amount,
                        false,
                        type,
                        "contribution:task",
                        "任务 #" + id + " " + label,
                        config.serverId,
                        token(id + ":" + type));
        if (!result.success()) throw new SQLException("Failed task escrow: " + result.message());
    }

    private static long insert(
            Connection c,
            UUID key,
            Owner issuer,
            Owner worker,
            TaskGoal goal,
            int target,
            int reward,
            int fee,
            long now,
            long end)
            throws SQLException {
        try (var q =
                c.prepareStatement(
                        "INSERT INTO"
                            + " verified_task(request_id,publisher_uuid,publisher_name,goal_key,target_count,reward,fee,posted_at,expires_at,worker_uuid,worker_name,worker_slot,starts_at,phase,daily_day)"
                            + " VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                        Statement.RETURN_GENERATED_KEYS)) {
            q.setBytes(1, uuidBytes(key));
            q.setBytes(2, issuer == null ? null : uuidBytes(issuer.uuid));
            q.setString(3, issuer == null ? "系统" : issuer.name);
            q.setString(4, goal.key());
            q.setInt(5, target);
            q.setInt(6, reward);
            q.setInt(7, fee);
            q.setLong(8, now);
            q.setLong(9, end);
            q.setBytes(10, worker == null ? null : uuidBytes(worker.uuid));
            q.setString(11, worker == null ? null : worker.name);
            q.setBytes(12, worker == null ? null : uuidBytes(worker.uuid));
            q.setLong(13, worker == null ? 0 : start(now));
            q.setString(14, worker == null ? "OPEN" : "TAKEN");
            if (issuer == null) q.setLong(15, now / DAY);
            else q.setNull(15, Types.BIGINT);
            q.executeUpdate();
            try (var r = q.getGeneratedKeys()) {
                if (!r.next()) throw new SQLException("Missing generated task id");
                return r.getLong(1);
            }
        }
    }

    private static long start(long now) {
        return (now / 5 + 1) * 5;
    }

    private static Card locked(Connection c, long id, UUID viewer) throws SQLException {
        try (var q = c.prepareStatement("SELECT * FROM verified_task WHERE task_id=? FOR UPDATE")) {
            q.setLong(1, id);
            try (var r = q.executeQuery()) {
                return r.next() ? card(r, viewer) : null;
            }
        }
    }

    public CompletableFuture<String> accept(UUID player, long id) {
        return command(
                player,
                (c, a, now) -> {
                    try (var q =
                            c.prepareStatement(
                                    "SELECT task_id FROM verified_task WHERE worker_slot=?")) {
                        q.setBytes(1, uuidBytes(player));
                        try (var r = q.executeQuery()) {
                            if (r.next()) return "已有进行中的任务 #" + r.getLong(1);
                        }
                    }
                    long taken = id;
                    if (id < 0) {
                        long day = now / DAY;
                        Card pick = null;
                        for (var option : dailyOffers(day)) {
                            if (option.id == id) pick = option;
                        }
                        if (pick == null || start(now) >= pick.expiresAt) return "每日任务已换期，请刷新";
                        if (dailyTaken(c, player, day)) return "今天已经领取或完成系统任务";
                        taken =
                                insert(
                                        c,
                                        UUID.randomUUID(),
                                        null,
                                        a,
                                        pick.goal,
                                        pick.target,
                                        pick.reward,
                                        0,
                                        now,
                                        pick.expiresAt);
                        event(player, "accepted", pick.goal, pick.reward);
                    } else {
                        Card task = locked(c, id, player);
                        if (task == null
                                || !task.status.equals("OPEN")
                                || start(now) >= task.expiresAt) return "任务不可领取，请刷新";
                        if (task.own) return "不能领取自己的委托";
                        try (var q =
                                c.prepareStatement(
                                        "UPDATE verified_task SET"
                                            + " phase='TAKEN',worker_uuid=?,worker_name=?,worker_slot=?,starts_at=?"
                                            + " WHERE task_id=?")) {
                            q.setBytes(1, uuidBytes(player));
                            q.setString(2, a.name);
                            q.setBytes(3, uuidBytes(player));
                            q.setLong(4, start(now));
                            q.setLong(5, id);
                            q.executeUpdate();
                        }
                        TaskSettlement.notifyPublisher(
                                c, id, "委托已接取", a.name + " 接取了「" + task.goal.label() + "」。");
                        event(player, "accepted", task.goal, task.reward);
                    }
                    return "已领取 #" + taken + "，" + (start(now) - now) + " 秒后开始计数。仅统计服内的有效操作计入。";
                });
    }

    public CompletableFuture<String> abandon(UUID player, long id) {
        return command(
                player,
                (c, a, now) -> {
                    Card task = locked(c, id, player);
                    if (task == null
                            || !task.status.equals("TAKEN")
                            || !task.assigned
                            || now >= task.expiresAt) return "仅能放弃自己正在进行且未到期的任务";
                    // System choices reserve no funds. Remove only the unfulfilled choice to
                    // release its
                    // unique daily reservation. A later choice always receives a fresh task ID.
                    try (var q =
                            c.prepareStatement(
                                    task.fee == 0
                                            ? "DELETE FROM verified_task WHERE task_id=? AND"
                                                    + " publisher_uuid IS NULL AND phase='TAKEN'"
                                            : "UPDATE verified_task SET"
                                                  + " phase='OPEN',progress_count=0,worker_uuid=NULL,worker_name=NULL,worker_slot=NULL,starts_at=0"
                                                  + " WHERE task_id=?")) {
                        q.setLong(1, id);
                        if (q.executeUpdate() != 1)
                            throw new SQLException("Missing task to abandon");
                    }
                    if (task.fee != 0)
                        TaskSettlement.notifyPublisher(
                                c,
                                id,
                                "委托重新开放",
                                a.name + " 放弃了「" + task.goal.label() + "」，其他玩家可继续接取。");
                    event(player, "abandoned", task.goal, task.reward);
                    return "已放弃 #" + id + "，进度已清零";
                });
    }

    public CompletableFuture<String> cancel(UUID player, long id) {
        return command(
                player,
                (c, a, now) -> {
                    Card task = locked(c, id, player);
                    if (task == null
                            || !task.own
                            || !task.status.equals("OPEN")
                            || now >= task.expiresAt) return "仅能撤回自己发布且尚无人接取的有效委托";
                    try (var q =
                            c.prepareStatement(
                                    "UPDATE verified_task SET"
                                        + " phase='CANCELLED',payee_uuid=publisher_uuid,retry_at=0"
                                        + " WHERE task_id=?")) {
                        q.setLong(1, id);
                        q.executeUpdate();
                    }
                    event(player, "cancelled", task.goal, task.reward);
                    var paid = TaskSettlement.pay(c, id, player, now, config.serverId);
                    return "已撤回 #"
                            + id
                            + "，手续费不退。"
                            + (paid == null ? "账户空间不足，本金转为待收款" : paid.message());
                });
    }

    public CompletableFuture<String> collect(UUID player) {
        return command(
                player, (c, a, now) -> TaskSettlement.collect(c, player, now, config.serverId));
    }

    static void event(UUID player, String action, TaskGoal goal, int reward) {
        Telemetry.committed("task", player, "action", action, "goal", goal.key(), "reward", reward);
    }

    CompletableFuture<List<TaskSettlement.Payment>> maintain() {
        return db.transaction(
                        c -> {
                            TaskSettlement.expire(c, clock.now(c));
                            return null;
                        })
                .thenCompose(
                        ignored ->
                                db.transaction(
                                        c ->
                                                TaskSettlement.maintain(
                                                        c, clock.now(c), config.serverId)));
    }

    CompletableFuture<Void> maintainChallenges() {
        if (!config.mainServer) return CompletableFuture.completedFuture(null);
        return db.transaction(
                c -> {
                    WeeklyChallenge.maintain(c, clock.now(c));
                    return null;
                });
    }

    public void tick(MinecraftServer server) {
        if (!config.mainServer || db.state() != DatabaseState.AVAILABLE) return;
        // The runtime calls us every 200 ticks. Check the weekly cutoff once a minute, separately
        // from ordinary task payments so a failure in either queue cannot hold up the other.
        if (!challengeWorking && challengeCountdown-- <= 0) {
            challengeCountdown = 5;
            challengeWorking = true;
            maintainChallenges()
                    .whenComplete(
                            (unused, error) -> {
                                challengeWorking = false;
                                if (error != null)
                                    LoggerFactory.getLogger(TaskService.class)
                                            .warn("Challenge settlement deferred", error);
                            });
        }
        if (working) return;
        working = true;
        maintain()
                .whenComplete(
                        (paid, error) -> {
                            working = false;
                            if (error != null) {
                                LoggerFactory.getLogger(TaskService.class)
                                        .warn("Task settlement deferred", error);
                            } else if (!paid.isEmpty()) {
                                server.execute(
                                        () -> {
                                            for (var payment : paid) {
                                                var player =
                                                        server.getPlayerList()
                                                                .getPlayer(payment.player());
                                                if (player != null)
                                                    player.sendSystemMessage(
                                                            Component.literal(payment.message()));
                                            }
                                        });
                            }
                        });
    }
}
