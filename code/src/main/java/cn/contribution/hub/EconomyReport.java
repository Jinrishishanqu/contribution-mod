package cn.contribution.hub;

import static cn.contribution.account.AccountService.bytesUuid;

import cn.contribution.account.AccountIdentityService;
import cn.contribution.chronicle.ChronicleService;
import cn.contribution.database.DatabaseService;

import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** On-demand aggregates from one database snapshot. Never called by the tick loop. */
public final class EconomyReport {
    static final int WINDOW = 30;
    private final DatabaseService db;
    private CompletableFuture<Report> cached;
    private long loaded;

    public EconomyReport(DatabaseService db) {
        this.db = db;
    }

    public synchronized CompletableFuture<Report> load() {
        long now = System.nanoTime();
        if (cached == null
                || cached.isCompletedExceptionally()
                || (cached.isDone() && now - loaded >= 60_000_000_000L)) {
            loaded = now;
            cached =
                    db.transaction(
                            c -> collect(c, Instant.ofEpochSecond(ChronicleService.time(c))));
        }
        return cached;
    }

    record Report(
            Instant at,
            List<String> overview,
            List<String> dayLines,
            List<String> distribution,
            List<String> sales) {}

    private record Wallet(long balance, LocalDate opened) {}

    private static final class Day {
        final Map<UUID, Long> net = new HashMap<>();
        long issued, spent, held, returned, transfer, market, won, taskFees;

        void accept(
                UUID owner,
                long amount,
                String type,
                String source,
                boolean income,
                Map<String, Long> sources) {
            net.merge(owner, amount, Long::sum);
            if (source.equals("contribution:stock")
                    && (type.equals("STOCK") || type.equals("SPEND") || type.equals("REFUND"))) {
                market += amount;
                return;
            }
            switch (type) {
                case "TASK_POST", "AUCTION_BID" -> held -= amount;
                case "TASK_FEE" -> {
                    taskFees -= amount;
                    spent -= amount;
                }
                case "TASK_REFUND", "AUCTION_REFUND", "REFUND" -> returned += amount;
                default -> {
                    if (type.equals("TASK_REWARD") && !income) {
                        transfer += amount;
                        return;
                    }
                    if (amount < 0) {
                        spent -= amount;
                        return;
                    }
                    issued += amount;
                    String label =
                            switch (type) {
                                case "CHECK_IN" -> "签到";
                                case "DEVELOP" -> "活跃";
                                case "ADMIN" -> "调账";
                                case "TASK_REWARD" -> "系统任务";
                                case "EVENT_CHECK_IN" -> "活动签到";
                                case "EXTERNAL" -> "外部发放";
                                default -> "其他";
                            };
                    sources.merge(label, amount, Long::sum);
                }
            }
        }
    }

    static Report collect(Connection c, Instant at) throws SQLException {
        LocalDate today = at.atZone(ZoneOffset.UTC).toLocalDate();
        var start = today.minusDays(WINDOW - 1);
        var wallets = new HashMap<UUID, Wallet>();
        try (var s = c.createStatement();
                var r =
                        s.executeQuery(
                                "SELECT player_uuid,player_name,balance,created_at FROM"
                                        + " contribution_account")) {
            while (r.next())
                if (!AccountIdentityService.isBotName(r.getString(2)))
                    wallets.put(
                            bytesUuid(r.getBytes(1)),
                            new Wallet(
                                    r.getLong(3),
                                    r.getObject(4, LocalDateTime.class).toLocalDate()));
        }
        var balances = wallets.values().stream().mapToLong(Wallet::balance).sorted().toArray();
        int n = balances.length;
        long total = Arrays.stream(balances).sum();
        var days = new Day[WINDOW];
        Arrays.setAll(days, i -> new Day());
        var sources = new TreeMap<String, Long>();
        Set<UUID> active = new HashSet<>();
        // UTC DATETIME fields are wall times, independent of the JDBC client's local zone.
        // The database clock is read to the second. Include its whole final second.
        var until = LocalDateTime.ofEpochSecond(at.getEpochSecond() + 1, 0, ZoneOffset.UTC);
        // A transaction can also be present in both histories after a partial archive restore.

        String part =
                """
                SELECT player_uuid,CAST(created_at AS DATE) AS d,amount,type,source,income_delta FROM %s
                 WHERE created_at>=? AND created_at<?
                """;
        String sql =
                """
                SELECT player_uuid,d,type,source,CASE WHEN income_delta>0 THEN 1 ELSE 0 END,SUM(amount)
                  FROM (%s UNION ALL %s) tx
                  GROUP BY player_uuid,d,type,source,CASE WHEN income_delta>0 THEN 1 ELSE 0 END,
                    CASE WHEN amount>0 THEN 1 ELSE 0 END
                """
                        .formatted(
                                part.formatted("contribution_transaction"),
                                part.formatted("contribution_transaction_archive b")
                                        + " AND NOT EXISTS (SELECT 1 FROM contribution_transaction"
                                        + " a WHERE a.transaction_id=b.transaction_id)");
        try (var q = c.prepareStatement(sql)) {
            for (int index : new int[] {1, 3}) {
                q.setObject(index, start.atStartOfDay());
                q.setObject(index + 1, until);
            }
            try (var rows = q.executeQuery()) {
                while (rows.next()) {
                    UUID owner = bytesUuid(rows.getBytes(1));
                    if (!wallets.containsKey(owner)) continue;
                    active.add(owner);
                    int index =
                            (int)
                                    (rows.getObject(2, LocalDate.class).toEpochDay()
                                            - start.toEpochDay());
                    days[index].accept(
                            owner,
                            rows.getLong(6),
                            rows.getString(3),
                            rows.getString(4),
                            rows.getInt(5) != 0,
                            sources);
                }
            }
        }
        // The server may be offline for several periods. Only the dated unlock proves settlement.
        int unverifiedLots = 0;
        try (var q =
                c.prepareStatement(
                        """
                        SELECT l.leader_uuid,l.price,l.leader_request,p.unlocked_at,p.receipt_id
                          FROM auction_lot l LEFT JOIN player_cosmetic p
                            ON p.player_uuid=l.leader_uuid AND p.cosmetic_key=l.cosmetic_key
                         WHERE l.phase='WON' AND (p.unlocked_at IS NULL OR
                               (p.unlocked_at>=? AND p.unlocked_at<?))
                        """)) {
            q.setObject(1, start.atStartOfDay());
            q.setObject(2, until);
            try (var rows = q.executeQuery()) {
                while (rows.next()) {
                    if (!wallets.containsKey(bytesUuid(rows.getBytes(1)))) continue;
                    UUID expected =
                            UUID.nameUUIDFromBytes(
                                    ("contribution:auction:"
                                                    + bytesUuid(rows.getBytes(3))
                                                    + ":unlock")
                                            .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    if (rows.getBytes(5) == null || !expected.equals(bytesUuid(rows.getBytes(5)))) {
                        unverifiedLots++;
                        continue;
                    }
                    long i =
                            rows.getObject(4, LocalDateTime.class).toLocalDate().toEpochDay()
                                    - start.toEpochDay();
                    if (i >= 0 && i < WINDOW) days[(int) i].won += rows.getLong(2);
                }
            }
        }
        var daily = new ArrayList<String>();
        var distribution = new ArrayList<String>();
        var closing = new HashMap<UUID, Long>();
        wallets.forEach((id, w) -> closing.put(id, w.balance));
        long issued = 0,
                spent = 0,
                won = 0,
                held = 0,
                returned = 0,
                transfer = 0,
                stockNet = 0,
                taskFees = 0;
        for (int i = WINDOW - 1; i >= 0; i--) {
            var date = start.plusDays(i);
            String label = date.toString().substring(5);
            Day day = days[i];
            issued += day.issued;
            spent += day.spent;
            taskFees += day.taskFees;
            won += day.won;
            held += day.held;
            returned += day.returned;
            transfer += day.transfer;
            stockNet += day.market;
            daily.add(
                    label
                            + "  发 "
                            + day.issued
                            + "  收 "
                            + (day.spent + day.won)
                            + "  冻 "
                            + day.held
                            + "  退 "
                            + day.returned
                            + "  转 "
                            + day.transfer
                            + "  股 "
                            + day.market);
            long[] bins = new long[4];
            int missing = 0;
            for (var e : closing.entrySet()) {
                if (wallets.get(e.getKey()).opened.isAfter(date)) continue;
                long amount = e.getValue();
                if (amount < 0 || amount > Integer.MAX_VALUE) {
                    missing++;
                    continue;
                }
                bins[amount < 100 ? 0 : amount < 500 ? 1 : amount < 2000 ? 2 : 3]++;
            }
            distribution.add(
                    label
                            + "    "
                            + bins[0]
                            + "    /    "
                            + bins[1]
                            + "    /    "
                            + bins[2]
                            + "    /    "
                            + bins[3]
                            + (missing > 0 ? "    未知 " + missing : ""));
            day.net.forEach((id, delta) -> closing.computeIfPresent(id, (k, b) -> b - delta));
        }
        var overview = new ArrayList<String>();
        overview.add("可用余额 " + total + " 点  ·  账户 " + n + " 人");
        overview.add(
                n == 0
                        ? "暂无账户"
                        : String.format(
                                Locale.ROOT,
                                "人均 %,.1f  ·  中位数 %,.1f",
                                (double) total / n,
                                (balances[(n - 1) / 2] + balances[n / 2]) / 2.0));
        overview.add("近 30 天有流水 " + active.size() + " 人  ·  不含 bot_");
        overview.add("发放 " + issued + "  ·  回收 " + (spent + won) + "（含拍卖成交 " + won + "）");
        overview.add("托管 " + held + "  ·  退款 " + returned + "  ·  委托到账 " + transfer);
        overview.add("回收中含委托发布费 " + taskFees + " 点");
        if (unverifiedLots > 0) overview.add("拍卖缺解锁凭据 " + unverifiedLots + " 笔，无法归期，已排除");
        overview.add("股票净现金流 " + stockNet + " 点（单列）");
        for (var e : sources.entrySet())
            overview.add(
                    e.getKey() + "  " + e.getValue() + " 点  ·  " + percent(e.getValue(), issued));
        var sales = sales(c, wallets, start, until);
        overview.addAll(investment(c));
        return new Report(
                at, List.copyOf(overview), List.copyOf(daily), List.copyOf(distribution), sales);
    }

    static String percent(long x, long base) {
        return base <= 0 ? "样本不足" : String.format(Locale.ROOT, "%.1f%%", 100.0 * x / base);
    }

    private static List<String> sales(
            Connection c, Map<UUID, Wallet> wallets, LocalDate from, LocalDateTime until)
            throws SQLException {
        var result = new ArrayList<String>();
        try (var q =
                c.prepareStatement(
                        """
                        SELECT o.offer_id,SUM(o.quantity),SUM(o.total_price)
                        FROM shop_order o JOIN contribution_account a ON a.player_uuid=o.player_uuid
                        WHERE o.created_at>=? AND o.created_at<? AND LEFT(a.player_name_normalized,4)<>'bot_'
                        GROUP BY o.offer_id ORDER BY SUM(o.quantity) DESC,o.offer_id LIMIT 20
                        """)) {
            q.setObject(1, from.atStartOfDay());
            q.setObject(2, until);
            try (var r = q.executeQuery()) {
                while (r.next())
                    result.add(
                            "#"
                                    + r.getString(1)
                                    + "  ·  "
                                    + r.getLong(2)
                                    + " 份  ·  "
                                    + r.getLong(3)
                                    + " 点");
            }
        }
        var delays = new ArrayList<Long>();
        int unknown = 0;
        // shop_order.delivery_id is a direct purchase receipt. Matching on the player alone
        // would also count auction wins, lottery prizes and unrelated physical purchases.
        try (var q =
                c.prepareStatement(
                        """
                        SELECT a.player_uuid,a.created_at,MIN(o.created_at)
                          FROM contribution_account a JOIN shop_order o ON o.player_uuid=a.player_uuid
                          JOIN player_cosmetic p ON p.receipt_id=o.delivery_id AND p.player_uuid=o.player_uuid
                         WHERE p.cosmetic_key LIKE 'skin/%' AND o.created_at<?
                         GROUP BY a.player_uuid,a.created_at
                        """)) {
            q.setObject(1, until);
            try (var r = q.executeQuery()) {
                while (r.next())
                    if (wallets.containsKey(bytesUuid(r.getBytes(1)))) {
                        var elapsed =
                                Duration.between(
                                        r.getObject(2, LocalDateTime.class),
                                        r.getObject(3, LocalDateTime.class));
                        if (elapsed.isNegative()) unknown++;
                        else delays.add(elapsed.toMillis());
                    }
            }
        }
        delays.sort(null);
        int size = delays.size();
        String median =
                size == 0
                        ? "暂无记录"
                        : String.format(
                                Locale.ROOT,
                                "%.2f 小时",
                                (delays.get((size - 1) / 2) / 2.0 + delays.get(size / 2) / 2.0)
                                        / 3600000d);
        if (result.isEmpty()) result.add("近 30 天暂无直购");
        result.addFirst("首次直购皮肤 · 建账后中位用时 " + median + "  ·  " + size + " 人");
        if (unknown > 0) result.add("首购早于建账 " + unknown + " 人，已排除");
        return List.copyOf(result);
    }

    /** Account deltas already include fees. EXIT includes project proceeds awaiting payment. */
    private static List<String> investment(Connection c) throws SQLException {
        try (var s = c.createStatement();
                var r =
                        s.executeQuery(
                                """
                                SELECT SUM(CASE WHEN t.side='BUY' THEN -t.account_delta ELSE 0 END),
                                       SUM(t.account_delta),COUNT(DISTINCT t.player_uuid),SUM(t.fee),
                                       (SELECT SUM(CAST(p.quantity AS DECIMAL(30,0))*l.price)
                                          FROM stock_position p JOIN stock_company f ON f.stock_id=p.stock_id
                                          JOIN stock_listing l ON l.stock_id=p.stock_id),
                                       (SELECT SUM(m.distributed) FROM market_payout m JOIN stock_company f ON f.stock_id=m.stock_id),
                                       (SELECT SUM(u.amount-u.claimed) FROM stock_refund u JOIN stock_company f ON f.stock_id=u.stock_id)
                                  FROM stock_trade t JOIN stock_company f ON f.stock_id=t.stock_id
                                """)) {
            r.next();
            long cost = r.getLong(1), value = r.getLong(5), dividends = r.getLong(6);
            long profit = r.getLong(2) + value + dividends;
            return List.of(
                    "公司市场累计净收益 " + profit + " 点  ·  " + percent(profit, cost),
                    "全部交易者 " + r.getLong(3) + " 人  ·  含费买入 " + cost + " 点",
                    "持仓市值 " + value + "  ·  已分红 " + dividends + "  ·  费用 " + r.getLong(4),
                    "含待领权益 " + r.getLong(7) + " 点  ·  以留存的分红记录为准");
        }
    }
}
