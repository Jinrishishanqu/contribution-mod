package cn.contribution.raid;

import static cn.contribution.account.AccountService.bytesUuid;
import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.account.EconomyLedger;
import cn.contribution.database.DatabaseService;
import cn.contribution.raid.RaidAccount.Kit;
import cn.contribution.raid.RaidRun.Outcome;
import cn.contribution.raid.RaidRun.Report;
import cn.contribution.telemetry.Telemetry;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Lock order: contribution account, raid profile, stock, history. Never wait for a game thread. */
public final class RaidStore {
    public static final int FIRST_EXTRACT = 160;
    public static final int EXCHANGE_COST = 2;
    public static final int EXCHANGE_VALUE = 200;

    public enum Action {
        BUY,
        SELL,
        EQUIP,
        FREE,
        LIQUIDATE,
        EXCHANGE
    }

    public record Result(boolean ok, String message, RaidAccount account) {}

    public record Departure(Map<UUID, Kit> members, String error) {
        public boolean ok() {
            return error == null;
        }
    }

    private final DatabaseService db;
    private final Clock clock;

    public RaidStore(DatabaseService db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    private int week() {
        return Math.toIntExact(
                LocalDate.now(clock)
                        .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                        .toEpochDay());
    }

    public CompletableFuture<RaidAccount> open(UUID player) {
        return db.transaction(c -> new Wallet(c, player, week()).view());
    }

    public CompletableFuture<Result> order(
            UUID player, long revision, Action action, Goods item, UUID request) {
        return db.transaction(
                c -> {
                    Wallet w = new Wallet(c, player, week());
                    String key = action.name() + (item == null ? "" : "/" + item.key());
                    try (var q =
                            c.prepareStatement(
                                    "SELECT player_uuid,action_key FROM raid_order WHERE"
                                            + " request_id=?")) {
                        q.setBytes(1, uuidBytes(request));
                        try (var rows = q.executeQuery()) {
                            if (rows.next()) {
                                boolean same =
                                        player.equals(bytesUuid(rows.getBytes(1)))
                                                && key.equals(rows.getString(2));
                                return new Result(same, same ? "该操作已完成" : "操作编号冲突", w.view());
                            }
                        }
                    }
                    if (w.active != null) return w.fail("行动中不能修改仓库");
                    if (w.revision != revision) return w.fail("仓库已更新，请核对后再操作");
                    int before = w.credits;
                    String message;
                    switch (action) {
                        case EXCHANGE -> {
                            if (w.lastWeek >= w.week) return w.fail("本周已经兑换过，周一重置");
                            int next = Math.addExact(w.credits, EXCHANGE_VALUE);
                            var paid =
                                    EconomyLedger.change(
                                            c,
                                            player,
                                            -EXCHANGE_COST,
                                            false,
                                            "SPEND",
                                            "contribution:raid_exchange",
                                            "兑换战备点",
                                            db.nodeId(),
                                            request);
                            if (!paid.success()) return w.fail("兑换未完成 · " + paid.message());
                            w.balance -= EXCHANGE_COST;
                            w.credits = next;
                            w.lastWeek = w.week;
                            message = "已扣 " + EXCHANGE_COST + " 贡献，获得 " + EXCHANGE_VALUE + " 战备点";
                        }
                        case BUY -> {
                            if (item == null || item.price <= 0) return w.fail("该物资仅能从行动中带回");
                            if (before < item.price) return w.fail("战备点不足，可免费出发搜集零件");
                            w.credits -= item.price;
                            w.add(item, 1, false);
                            message = "入库 " + item.title + " · −" + item.price + " 战备点";
                        }
                        case EQUIP -> {
                            if (item == null || item.price == 0 || w.count(item) == 0)
                                return w.fail("请先取得装备");
                            Kit changed = w.kit.toggle(item);
                            if (changed == w.kit) return w.fail("最多配备两件战术道具，请先卸下一件");
                            w.kit = changed;
                            message =
                                    changed.items().contains(item)
                                            ? "已选用 " + item.title
                                            : "已卸下 " + item.title;
                        }
                        case FREE -> {
                            w.kit = Kit.FREE;
                            message = "已选免费巡检包，仓库物资不动";
                        }
                        case SELL -> {
                            if (item == null || w.count(item) == 0) return w.fail("仓库里没有这件物资");
                            if (w.kit.items().contains(item) && w.count(item) == 1)
                                return w.fail("请先从配装中卸下");
                            w.credits = Math.addExact(w.credits, item.sale);
                            w.add(item, -1, false);
                            message = "已售 " + item.title + " · +" + item.sale + " 战备点";
                        }
                        case LIQUIDATE -> {
                            for (var e : w.stock.entrySet()) {
                                var g = e.getKey();
                                if (g.type == Goods.Type.SALVAGE && e.getValue() > 0) {
                                    w.credits =
                                            Math.addExact(
                                                    w.credits,
                                                    Math.multiplyExact(g.sale, e.getValue()));
                                    w.add(g, -e.getValue(), false);
                                }
                            }
                            if (w.credits == before) return w.fail("没有可售零件，装备和纪念品会保留");
                            message = "已售出全部零件 · +" + (w.credits - before) + " 战备点";
                        }
                        default -> throw new IllegalArgumentException();
                    }
                    w.flush();
                    try (var q =
                            c.prepareStatement(
                                    "INSERT INTO"
                                        + " raid_order(request_id,player_uuid,action_key,delta,balance_after,created_at)"
                                        + " VALUES(?,?,?,?,?,CURRENT_TIMESTAMP(6))")) {
                        q.setBytes(1, uuidBytes(request));
                        q.setBytes(2, w.id);
                        q.setString(3, key);
                        q.setInt(4, w.credits - before);
                        q.setInt(5, w.credits);
                        q.executeUpdate();
                    }
                    if (w.credits != before && Telemetry.enabled()) {
                        Telemetry.committed(
                                "raid_order",
                                player,
                                "action",
                                action.name(),
                                "delta",
                                w.credits - before,
                                "credits",
                                w.credits);
                    }
                    return new Result(true, message, w.view());
                });
    }

    /**
     * All participants confirm the revision that showed their risk. The entire squad starts or none
     * do.
     */
    public CompletableFuture<Departure> launch(RaidRun run, Map<UUID, Long> members) {
        var requested = Map.copyOf(members);
        if (requested.isEmpty() || requested.size() > 6)
            throw new IllegalArgumentException("Invalid roster");
        return db.transaction(
                c -> {
                    var wallets = new LinkedHashMap<UUID, Wallet>();
                    int current = week();
                    for (UUID player : requested.keySet().stream().sorted().toList()) {
                        var w = new Wallet(c, player, current);
                        if (w.active != null || w.revision != requested.get(player))
                            return new Departure(Map.of(), "队员的配装已改变或尚有未结算行动，请重新准备");
                        for (Goods g : w.kit.items())
                            if (w.count(g) < 1) return new Departure(Map.of(), "有装备缺货，请重新选择配装");
                        wallets.put(player, w);
                    }
                    var result = new LinkedHashMap<UUID, Kit>();
                    try (var q =
                            c.prepareStatement(
                                    "INSERT INTO"
                                        + " raid_run(run_id,player_uuid,server_id,layout_seed,theme,party_size,contested,kit,phase,started_at)"
                                        + " VALUES(?,?,?,?,?,?,?,?,'ACTIVE',CURRENT_TIMESTAMP(6))")) {
                        for (var entry : wallets.entrySet()) {
                            Wallet w = entry.getValue();
                            result.put(entry.getKey(), w.kit);
                            q.setBytes(1, uuidBytes(run.id()));
                            q.setBytes(2, w.id);
                            q.setString(3, db.nodeId());
                            q.setLong(4, run.seed());
                            q.setString(5, run.theme());
                            q.setInt(6, requested.size());
                            q.setBoolean(7, run.contested());
                            q.setString(8, w.kit.encode());
                            q.executeUpdate();
                            for (Goods g : w.kit.items()) w.add(g, -1, false);
                            w.kit = Kit.FREE;
                            w.active = run.id();
                            w.departures++;
                            w.flush();
                        }
                    }
                    return new Departure(Map.copyOf(result), null);
                });
    }

    record Settlement(Result result, int earned) {}

    public CompletableFuture<Result> settle(UUID player, UUID run, Report report) {
        return settle(player, run, report, RaidObservation.UNAVAILABLE)
                .thenApply(Settlement::result);
    }

    CompletableFuture<Settlement> settle(
            UUID player, UUID run, Report report, RaidObservation observation) {
        return db.transaction(
                c -> finish(c, new Wallet(c, player, week()), run, report, observation));
    }

    /** Only after the game thread has established that there is no live or pending session. */
    public CompletableFuture<Result> recover(UUID player) {
        return db.transaction(
                c -> {
                    var w = new Wallet(c, player, week());
                    if (w.active == null) return new Result(true, "", w.view());
                    return finish(
                                    c,
                                    w,
                                    w.active,
                                    Report.lost(Outcome.INTERRUPTED, "服务器中断，已返还出击装备"),
                                    RaidObservation.UNAVAILABLE)
                            .result();
                });
    }

    private Settlement finish(
            Connection c, Wallet w, UUID run, Report report, RaidObservation observation)
            throws SQLException {
        Kit reserved;
        String theme;
        int party;
        boolean contested;
        try (var q =
                c.prepareStatement(
                        "SELECT phase,kit,report,server_id,theme,party_size,contested FROM raid_run"
                                + " WHERE run_id=? AND player_uuid=? FOR UPDATE")) {
            q.setBytes(1, uuidBytes(run));
            q.setBytes(2, w.id);
            try (var row = q.executeQuery()) {
                if (!row.next()) return new Settlement(w.fail("无此行动"), 0);
                if (!row.getString(4).equals(db.nodeId()))
                    return new Settlement(w.fail("请在原行动服完成结算"), 0);
                if (!row.getString(1).equals("ACTIVE"))
                    return new Settlement(w.fail("本次行动已结算 · " + row.getString(3)), 0);
                if (!run.equals(w.active)) throw new SQLException("Raid escrow mismatch");
                reserved = Kit.decode(row.getString(2));
                theme = row.getString(5);
                party = row.getInt(6);
                contested = row.getBoolean(7);
            }
        }
        if (report.cargo().size() > reserved.capacity()
                || !reserved.items().containsAll(report.used()))
            throw new SQLException("Invalid raid report");
        if (report.outcome() == Outcome.EXTRACTED || report.outcome() == Outcome.INTERRUPTED) {
            var returned = new ArrayList<Goods>();
            for (var g : reserved.items())
                if (report.outcome() == Outcome.INTERRUPTED || !report.used().contains(g)) {
                    w.add(g, 1, false);
                    returned.add(g);
                }
            w.kit = new Kit(returned);
        }
        int earned = report.reward();
        String description = report.note();
        if (report.outcome() == Outcome.EXTRACTED) {
            if (w.escapes == 0) {
                earned = Math.addExact(earned, FIRST_EXTRACT);
                String suffix = " · 首撤 +" + FIRST_EXTRACT;
                description =
                        description.substring(
                                        0, Math.min(description.length(), 256 - suffix.length()))
                                + suffix;
            }
            w.escapes++;
            for (Goods item : report.cargo()) w.add(item, 1, true);
            w.credits = Math.addExact(w.credits, earned);
        }
        if (report.outcome() == Outcome.INTERRUPTED) w.departures--;
        w.active = null;
        w.flush();
        try (var q =
                c.prepareStatement(
                        "UPDATE raid_run SET"
                                + " phase=?,earned=?,goods=?,report=?,ended_at=CURRENT_TIMESTAMP(6)"
                                + " WHERE run_id=? AND player_uuid=? AND phase='ACTIVE'")) {
            q.setString(1, report.outcome().name());
            q.setInt(2, earned);
            q.setString(3, report.encode());
            q.setString(4, description);
            q.setBytes(5, uuidBytes(run));
            q.setBytes(6, w.id);
            if (q.executeUpdate() != 1) throw new SQLException("Raid settlement already closed");
        }
        if (Telemetry.enabled())
            observation.settled(
                    bytesUuid(w.id), theme, party, contested, reserved, report, earned, w.credits);
        return new Settlement(new Result(true, description, w.view()), earned);
    }

    private static final class Wallet {
        final Connection c;
        final byte[] id;
        final int week;
        final EnumMap<Goods, Integer> stock = new EnumMap<>(Goods.class);
        final EnumSet<Goods> collected = EnumSet.noneOf(Goods.class);
        final EnumSet<Goods> dirty = EnumSet.noneOf(Goods.class);
        int credits, balance, lastWeek, departures, escapes;
        long revision;
        Kit kit = Kit.FREE;
        UUID active;

        Wallet(Connection c, UUID player, int week) throws SQLException {
            this.c = c;
            this.id = uuidBytes(player);
            this.week = week;
            this.lastWeek = -1;
            try (var q =
                    c.prepareStatement(
                            "SELECT balance FROM contribution_account WHERE player_uuid=? FOR"
                                    + " UPDATE")) {
                q.setBytes(1, id);
                try (var row = q.executeQuery()) {
                    if (!row.next()) throw new SQLException("Player registration pending");
                    balance = row.getInt(1);
                }
            }
            try (var q =
                    c.prepareStatement(
                            "SELECT"
                                + " credits,revision,last_exchange,loadout,active_run,departures,escapes"
                                + " FROM raid_profile WHERE player_uuid=? FOR UPDATE")) {
                q.setBytes(1, id);
                try (var row = q.executeQuery()) {
                    if (row.next()) {
                        credits = row.getInt(1);
                        revision = row.getLong(2);
                        lastWeek = row.getInt(3);
                        kit = Kit.decode(row.getString(4));
                        var bytes = row.getBytes(5);
                        active = bytes == null ? null : bytesUuid(bytes);
                        departures = row.getInt(6);
                        escapes = row.getInt(7);
                    } else
                        try (var add =
                                c.prepareStatement(
                                        "INSERT INTO raid_profile(player_uuid) VALUES(?)")) {
                            add.setBytes(1, id);
                            add.executeUpdate();
                        }
                }
            }
            try (var q =
                    c.prepareStatement(
                            "SELECT sku,quantity,found FROM raid_stock WHERE player_uuid=?")) {
                q.setBytes(1, id);
                try (var row = q.executeQuery()) {
                    while (row.next()) {
                        var g = Goods.from(row.getString(1));
                        stock.put(g, row.getInt(2));
                        if (row.getLong(3) > 0) collected.add(g);
                    }
                }
            }
        }

        int count(Goods item) {
            return stock.getOrDefault(item, 0);
        }

        void add(Goods item, int amount, boolean found) throws SQLException {
            int n = Math.addExact(count(item), amount);
            if (n < 0) throw new SQLException("Negative quantity");
            dirty.add(item);
            stock.put(item, n);
            if (found) collected.add(item);
        }

        void flush() throws SQLException {
            if (!dirty.isEmpty())
                try (var q =
                        c.prepareStatement(
                                "INSERT INTO raid_stock(player_uuid,sku,quantity,found)"
                                        + " VALUES(?,?,?,?) ON DUPLICATE KEY UPDATE"
                                        + " quantity=?,found=?")) {
                    for (var g : dirty) {
                        q.setBytes(1, id);
                        q.setString(2, g.key());
                        for (int i = 3; i <= 5; i += 2) {
                            q.setInt(i, count(g));
                            q.setInt(i + 1, collected.contains(g) ? 1 : 0);
                        }
                        q.addBatch();
                    }
                    q.executeBatch();
                }
            try (var q =
                    c.prepareStatement(
                            "UPDATE raid_profile SET"
                                + " credits=?,revision=?,last_exchange=?,loadout=?,active_run=?,departures=?,escapes=?"
                                + " WHERE player_uuid=?")) {
                q.setInt(1, credits);
                q.setLong(2, ++revision);
                q.setInt(3, lastWeek);
                q.setString(4, kit.encode());
                q.setBytes(5, active == null ? null : uuidBytes(active));
                q.setInt(6, departures);
                q.setInt(7, escapes);
                q.setBytes(8, id);
                if (q.executeUpdate() != 1) throw new SQLException("Lost raid account");
            }
        }

        Result fail(String reason) throws SQLException {
            return new Result(false, reason, view());
        }

        RaidAccount view() throws SQLException {
            var log = new ArrayList<RaidAccount.Log>();
            try (var q =
                    c.prepareStatement(
                            "SELECT theme,phase,report,earned,goods FROM raid_run WHERE"
                                    + " player_uuid=? AND ended_at IS NOT NULL ORDER BY started_at"
                                    + " DESC,run_id DESC LIMIT 8")) {
                q.setBytes(1, id);
                try (var rows = q.executeQuery()) {
                    while (rows.next())
                        log.add(
                                new RaidAccount.Log(
                                        rows.getString(1),
                                        Outcome.valueOf(rows.getString(2)),
                                        rows.getString(3),
                                        rows.getInt(4),
                                        rows.getString(5)));
                }
            }
            return new RaidAccount(
                    balance,
                    credits,
                    revision,
                    lastWeek >= week,
                    active,
                    departures,
                    escapes,
                    kit,
                    stock,
                    collected,
                    log);
        }
    }
}
