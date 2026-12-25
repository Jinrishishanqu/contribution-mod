package cn.contribution.stock;

import static cn.contribution.account.AccountService.*;

import cn.contribution.database.DatabaseService;
import cn.contribution.profile.ProfileService;

import java.sql.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Read-side market analysis. The only writes here affect the viewer's reminders or paper entry. */
public final class MarketInsights {
    public record Quote(
            long id,
            String key,
            String name,
            int price,
            int fair,
            int supply,
            int day,
            int week,
            int budget,
            int previous,
            int distributed,
            boolean closing,
            boolean watching,
            int direction,
            int target) {
        public boolean project() {
            return key.startsWith("p-");
        }

        public String alert() {
            if (!watching) return "";
            if (direction == 0) return target > 0 ? " · 已提醒" : " · 已关注";
            return " · " + (direction > 0 ? "≥" : "≤") + target + " 提醒";
        }
    }

    public record Daily(long hour, List<Quote> quotes, List<String> headlines) {}

    public record Quarter(
            String label,
            long start,
            long end,
            long work,
            long budget,
            long payout,
            int opening,
            int close,
            boolean covered) {}

    public record Report(Quote quote, long hour, Quarter current, Quarter last) {}

    public record Ticket(String name, String kind, long hour, long id) {}

    public record Album(
            String owner, String message, List<Ticket> tickets, boolean more, boolean self) {}

    public record PlayerResult(
            String name, String company, int entry, int mark, boolean settled, boolean mine) {
        public int points() {
            return 500 + (500 / entry) * (mark - entry);
        }
    }

    public record Contest(
            long week, List<Quote> options, List<PlayerResult> standings, PlayerResult mine) {}

    private final DatabaseService db;

    public MarketInsights(DatabaseService db) {
        this.db = db;
    }

    private static List<Quote> quotes(Connection c, UUID id) throws SQLException {
        var data = new ArrayList<Quote>();
        try (var q =
                c.prepareStatement(
                        "SELECT"
                            + " s.stock_id,f.company_key,s.item_name,s.price,f.fair,f.supply,f.points24,f.points168,f.budget,f.last_budget,f.last_dividend,s.status,w.stock_id,w.direction,w.target_price"
                            + " FROM stock_company f JOIN stock_listing s ON f.stock_id=s.stock_id"
                            + " LEFT JOIN market_watch w ON w.stock_id=f.stock_id AND"
                            + " w.player_uuid=? WHERE s.status<>'DELISTED' ORDER BY s.stock_id")) {
            q.setBytes(1, uuidBytes(id));
            try (var r = q.executeQuery()) {
                while (r.next())
                    data.add(
                            new Quote(
                                    r.getLong(1),
                                    r.getString(2),
                                    r.getString(3),
                                    r.getInt(4),
                                    r.getInt(5),
                                    r.getInt(6),
                                    r.getInt(7),
                                    r.getInt(8),
                                    r.getInt(9),
                                    r.getInt(10),
                                    r.getInt(11),
                                    "RETIRING".equals(r.getString(12)),
                                    r.getObject(13) != null,
                                    r.getInt(14),
                                    r.getInt(15)));
            }
        }
        return List.copyOf(data);
    }

    public CompletableFuture<Daily> news(UUID viewer) {
        return db.transaction(
                c -> {
                    long hour = CompanyMarket.hour(c);
                    var rows = quotes(c, viewer);
                    var text = new ArrayList<String>();
                    if (hour >= 0) {
                        var regular = rows.stream().filter(f -> !f.project()).toList();
                        regular.stream()
                                .filter(f -> f.day() > 0)
                                .max(Comparator.comparingInt(Quote::day))
                                .ifPresent(
                                        f -> {
                                            int previous = f.week() - f.day();
                                            String prior =
                                                    previous > 0
                                                            ? "，此前六天日均 "
                                                                    + String.format(
                                                                            Locale.ROOT,
                                                                            "%.1f",
                                                                            previous / 6.0)
                                                            : "，此前六天暂无有效分";
                                            text.add(
                                                    "活跃榜首 · "
                                                            + f.name()
                                                            + " 近 24 小时 "
                                                            + f.day()
                                                            + " 分"
                                                            + prior);
                                        });
                        regular.stream()
                                .filter(
                                        f ->
                                                f.week() > 0
                                                        && f.week() - f.day() > 0
                                                        && f.day() * 6 < f.week() - f.day())
                                .max(Comparator.comparingInt(f -> f.week() - 7 * f.day()))
                                .ifPresent(
                                        f ->
                                                text.add(
                                                        "活动放缓 · "
                                                                + f.name()
                                                                + " 近 24 小时 "
                                                                + f.day()
                                                                + " 分，低于此前六天日均 "
                                                                + String.format(
                                                                        Locale.ROOT,
                                                                        "%.1f",
                                                                        (f.week() - f.day()) / 6.0)
                                                                + " 分"));
                        regular.stream()
                                .filter(f -> f.price() > f.fair())
                                .max(Comparator.comparingInt(f -> f.price() - f.fair()))
                                .ifPresent(
                                        f ->
                                                text.add(
                                                        "持仓溢价 · "
                                                                + f.name()
                                                                + " 现价 "
                                                                + f.price()
                                                                + "，其中 "
                                                                + (f.price() - f.fair())
                                                                + " 点来自持股量"));
                        text.add(
                                "全市场周分红 · 本周预算 "
                                        + regular.stream().mapToInt(Quote::budget).sum()
                                        + "，上周分配 "
                                        + regular.stream().mapToInt(Quote::distributed).sum()
                                        + " 点");
                        ProjectMarket.news(c, Long.MAX_VALUE).forEach(n -> text.add(n.text()));
                    }
                    return new Daily(hour, rows, List.copyOf(text));
                });
    }

    public CompletableFuture<Report> report(UUID viewer, long stock) {
        return db.transaction(
                c -> {
                    long hour = CompanyMarket.hour(c);
                    var row =
                            quotes(c, viewer).stream()
                                    .filter(f -> f.id() == stock)
                                    .findFirst()
                                    .orElse(null);
                    if (row == null || hour < 0) return null;
                    if (row.project()) return new Report(row, hour, null, null);
                    LocalDate now = LocalDate.ofEpochDay(hour / 24);
                    LocalDate first =
                            LocalDate.of(now.getYear(), 1 + ((now.getMonthValue() - 1) / 3) * 3, 1);
                    long since = hour;
                    try (var q =
                                    c.prepareStatement(
                                            "SELECT since_hour FROM market_report_clock WHERE"
                                                    + " singleton_id=1");
                            var r = q.executeQuery()) {
                        if (r.next()) since = r.getLong(1);
                    }
                    return new Report(
                            row,
                            hour,
                            quarter(c, row, first, hour, since),
                            quarter(c, row, first.minusMonths(3), first.toEpochDay() * 24, since));
                });
    }

    private static Quarter quarter(Connection c, Quote row, LocalDate first, long until, long since)
            throws SQLException {
        long from = Math.max(first.toEpochDay() * 24, since);
        String label = first.getYear() + " Q" + ((first.getMonthValue() - 1) / 3 + 1);
        if (from >= until) return new Quarter(label, 0, 0, 0, 0, 0, 0, 0, false);
        long work = 0, budget = 0, paid = 0;
        try (var q =
                c.prepareStatement(
                        "SELECT COALESCE(SUM(units),0) FROM market_work_day WHERE company_key=? AND"
                                + " quote_day>=? AND quote_day<?")) {
            q.setString(1, row.key());
            q.setLong(2, from / 24);
            q.setLong(3, (until + 23) / 24);
            try (var r = q.executeQuery()) {
                r.next();
                work = r.getLong(1) / 20;
            }
        }
        try (var q =
                c.prepareStatement(
                        "SELECT COALESCE(SUM(budget),0),COALESCE(SUM(distributed),0) FROM"
                            + " market_payout WHERE stock_id=? AND week_end>? AND week_end<=?")) {
            q.setLong(1, row.id());
            q.setLong(2, from);
            q.setLong(3, until);
            try (var r = q.executeQuery()) {
                r.next();
                budget = r.getLong(1);
                paid = r.getLong(2);
            }
        }
        int opening = 0, close = 0;
        try (var q =
                c.prepareStatement(
                        "SELECT price FROM stock_daily_price WHERE stock_id=? AND game_day>=? AND"
                                + " game_day<? ORDER BY game_day")) {
            q.setLong(1, row.id());
            q.setLong(2, from / 24);
            q.setLong(3, (until + 23) / 24);
            try (var r = q.executeQuery()) {
                while (r.next()) {
                    if (opening == 0) opening = r.getInt(1);
                    close = r.getInt(1);
                }
            }
        }
        return new Quarter(label, from, until, work, budget, paid, opening, close, true);
    }

    private static boolean lock(Connection c, UUID player) throws SQLException {
        try (var q =
                        c.prepareStatement(
                                "SELECT singleton_id FROM stock_market_state WHERE singleton_id=1"
                                        + " FOR UPDATE");
                var r = q.executeQuery()) {
            if (!r.next()) return false;
        }
        try (var q =
                c.prepareStatement(
                        "SELECT player_name FROM contribution_account WHERE player_uuid=? FOR"
                                + " UPDATE")) {
            q.setBytes(1, uuidBytes(player));
            try (var r = q.executeQuery()) {
                return r.next() && !r.getString(1).toLowerCase(Locale.ROOT).startsWith("bot_");
            }
        }
    }

    public CompletableFuture<String> watch(
            UUID player, long stock, boolean remove, int direction, int target) {
        return db.transaction(
                c -> {
                    if (!lock(c, player)) return "账户不可用";
                    if (remove) {
                        try (var q =
                                c.prepareStatement(
                                        "DELETE FROM market_watch WHERE player_uuid=? AND"
                                                + " stock_id=?")) {
                            q.setBytes(1, uuidBytes(player));
                            q.setLong(2, stock);
                            q.executeUpdate();
                        }
                        return "已移出自选，未触发的提醒已取消";
                    }
                    var row =
                            quotes(c, player).stream()
                                    .filter(f -> f.id() == stock)
                                    .findFirst()
                                    .orElse(null);
                    if (row == null) return "该股票不在市";
                    if (direction < -1
                            || direction > 1
                            || target < 0
                            || (direction == 0) != (target == 0)) return "提醒参数无效";
                    if (direction != 0
                            && (direction > 0 ? row.price() >= target : row.price() <= target))
                        return "当前报价 " + row.price() + " 已满足目标，请修改提醒价";
                    try (var q =
                            c.prepareStatement(
                                    "INSERT INTO"
                                        + " market_watch(player_uuid,stock_id,direction,target_price)"
                                        + " VALUES(?,?,?,?) ON DUPLICATE KEY UPDATE"
                                        + " direction=VALUES(direction),target_price=VALUES(target_price),triggered_at=NULL")) {
                        q.setBytes(1, uuidBytes(player));
                        q.setLong(2, stock);
                        q.setInt(3, direction);
                        q.setInt(4, target);
                        q.executeUpdate();
                    }
                    return row.name()
                            + (direction == 0
                                    ? " 已加入自选，价格提醒关闭"
                                    : " 已设置一次性提醒，报价"
                                            + (direction > 0 ? "达到 " : "降至 ")
                                            + target
                                            + " 点时通知");
                });
    }

    public CompletableFuture<InvestmentRecord> record(UUID viewer) {
        return db.transaction(c -> InvestmentRecord.load(c, viewer));
    }

    public CompletableFuture<InvestmentReport> investment(UUID viewer, int page) {
        return db.transaction(c -> InvestmentReport.load(c, viewer, page));
    }

    public CompletableFuture<StockAnalysis.Chart> chart(
            UUID viewer, long stock, int days, int page) {
        return db.transaction(c -> StockAnalysis.chart(c, viewer, stock, days, page));
    }

    public CompletableFuture<StockAnalysis.Comparison> compare(int days, List<Long> ids) {
        List<Long> chosen = List.copyOf(ids);
        return db.transaction(c -> StockAnalysis.compare(c, days, chosen));
    }

    public CompletableFuture<List<CompanyEvents.Event>> events(long stock) {
        return db.transaction(
                c -> {
                    long today = CompanyMarket.quoteDay(c);
                    if (today < 0) return List.of();
                    return CompanyEvents.range(c, stock, today - 364, today);
                });
    }

    public record Badge(String name, String icon, int color) {}

    public static Badge display(Connection c, UUID owner) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT f.company_key FROM profile_pin p JOIN market_badge b ON"
                            + " b.player_uuid=p.player_uuid AND b.stock_id=p.stock_id JOIN"
                            + " stock_company f ON f.stock_id=b.stock_id WHERE p.player_uuid=?")) {
            q.setBytes(1, uuidBytes(owner));
            try (var rows = q.executeQuery()) {
                if (!rows.next()) return null;
                String key = rows.getString(1);
                int color =
                        switch (key) {
                            case "sky", "fire", "red" -> 0xFF9276;
                            case "rare", "book" -> 0xDDBBFF;
                            case "farm", "camp" -> 0xB7EA88;
                            default -> 0x8FD8FC;
                        };
                for (var d : CompanyLedger.DEFINITIONS)
                    if (d.key().equals(key)) return new Badge(d.name(), d.icon(), color);
                return null;
            }
        }
    }

    public CompletableFuture<String> pin(UUID owner, long id) {
        return db.transaction(
                c -> {
                    if (!lock(c, owner)) return "账户不可用";
                    if (id == 0) {
                        try (var q =
                                c.prepareStatement("DELETE FROM profile_pin WHERE player_uuid=?")) {
                            q.setBytes(1, uuidBytes(owner));
                            q.executeUpdate();
                        }
                        return "已摘下主页股东徽章";
                    }
                    try (var q =
                            c.prepareStatement(
                                    "SELECT 1 FROM market_badge WHERE player_uuid=? AND"
                                            + " stock_id=?")) {
                        q.setBytes(1, uuidBytes(owner));
                        q.setLong(2, id);
                        try (var r = q.executeQuery()) {
                            if (!r.next()) return "尚未获得该公司的股东徽章";
                        }
                    }
                    try (var q =
                            c.prepareStatement(
                                    "INSERT INTO profile_pin(player_uuid,stock_id) VALUES(?,?) ON"
                                            + " DUPLICATE KEY UPDATE stock_id=VALUES(stock_id)")) {
                        q.setBytes(1, uuidBytes(owner));
                        q.setLong(2, id);
                        q.executeUpdate();
                    }
                    return "股东徽章已展示在你的公开主页";
                });
    }

    public CompletableFuture<Album> album(UUID viewer, String name, int index) {
        return db.transaction(
                c -> {
                    String column = name == null ? "player_uuid" : "player_name_normalized";
                    String label;
                    UUID owner;
                    try (var q =
                            c.prepareStatement(
                                    "SELECT player_uuid,player_name FROM contribution_account WHERE"
                                            + " "
                                            + column
                                            + "=?")) {
                        if (name == null) q.setBytes(1, uuidBytes(viewer));
                        else q.setString(1, name.toLowerCase(Locale.ROOT));
                        try (var r = q.executeQuery()) {
                            if (!r.next()) return new Album("", "玩家不存在", List.of(), false, false);
                            owner = bytesUuid(r.getBytes(1));
                            label = r.getString(2);
                        }
                    }
                    if (!ProfileService.canSeeCollection(c, owner, viewer))
                        return new Album("", "这位玩家未公开图鉴", List.of(), false, false);
                    var data = new ArrayList<Ticket>();
                    // A project ticket belongs to an issue, even if the player later sold all
                    // shares.
                    try (var q =
                            c.prepareStatement(
                                    "SELECT l.item_name,b.granted_hour,l.stock_id,1 AS permanent"
                                        + " FROM market_badge b JOIN stock_listing l ON"
                                        + " l.stock_id=b.stock_id WHERE b.player_uuid=? UNION ALL"
                                        + " SELECT s.item_name,MIN(t.game_day),s.stock_id,0 AS"
                                        + " permanent FROM stock_trade t JOIN stock_project p ON"
                                        + " p.stock_id=t.stock_id JOIN stock_listing s ON"
                                        + " s.stock_id=p.stock_id WHERE t.player_uuid=? AND"
                                        + " t.side='BUY' GROUP BY s.item_name,s.stock_id ORDER BY 2"
                                        + " DESC,3 DESC LIMIT 9 OFFSET ?")) {
                        q.setBytes(1, uuidBytes(owner));
                        q.setBytes(2, uuidBytes(owner));
                        q.setInt(3, (index - 1) * 8);
                        try (var r = q.executeQuery()) {
                            while (r.next())
                                data.add(
                                        new Ticket(
                                                r.getString(1),
                                                r.getInt(4) == 1 ? "股东徽章" : "项目票根",
                                                r.getLong(2),
                                                r.getLong(3)));
                        }
                    }
                    boolean more = data.size() > 8;
                    if (more) data.removeLast();
                    return new Album(label, "", List.copyOf(data), more, viewer.equals(owner));
                });
    }

    public CompletableFuture<String> enter(
            UUID player, long id, long expectedWeek, int expectedPrice) {
        return db.transaction(
                c -> {
                    if (!lock(c, player)) return "账户不可用";
                    long hour = CompanyMarket.hour(c);
                    if (hour < 0
                            || hour != CompanyMarket.now(c)
                            || MarketJournal.monday(hour) != expectedWeek)
                        return "场次已变化或市场正在追赶，请刷新";
                    var pick =
                            quotes(c, player).stream()
                                    .filter(q -> q.id() == id && !q.project())
                                    .findFirst()
                                    .orElse(null);
                    if (pick == null || pick.fair() != expectedPrice) return "模拟报价已变动，请重新选择";
                    try (var q =
                            c.prepareStatement(
                                    "SELECT 1 FROM market_contest WHERE player_uuid=? AND"
                                            + " week_start=?")) {
                        q.setBytes(1, uuidBytes(player));
                        q.setLong(2, expectedWeek);
                        try (var r = q.executeQuery()) {
                            if (r.next()) return "本周已选定公司，不能重复报名或改选";
                        }
                    }
                    try (var q =
                            c.prepareStatement(
                                    "INSERT INTO"
                                        + " market_contest(player_uuid,week_start,stock_id,entry_price)"
                                        + " VALUES(?,?,?,?)")) {
                        q.setBytes(1, uuidBytes(player));
                        q.setLong(2, expectedWeek);
                        q.setLong(3, id);
                        q.setInt(4, pick.fair());
                        q.executeUpdate();
                    }
                    return "已用模拟资金选择 " + pick.name() + " · " + (500 / pick.fair()) + " 股。贡献值与持仓未变动";
                });
    }

    public CompletableFuture<Contest> contest(UUID player, boolean last) {
        return db.transaction(
                c -> {
                    long hour = CompanyMarket.hour(c);
                    if (hour < 0) return new Contest(-1, List.of(), List.of(), null);
                    long week = MarketJournal.monday(hour) - (last ? 168 : 0);
                    var standings = new ArrayList<PlayerResult>();
                    PlayerResult mine = null;
                    try (var q =
                            c.prepareStatement(
                                    "SELECT"
                                        + " a.player_name,l.item_name,t.entry_price,COALESCE(t.close_price,f.fair),t.close_price,t.player_uuid"
                                        + " FROM market_contest t JOIN contribution_account a ON"
                                        + " a.player_uuid=t.player_uuid JOIN stock_listing l ON"
                                        + " l.stock_id=t.stock_id JOIN stock_company f ON"
                                        + " f.stock_id=t.stock_id WHERE t.week_start=?")) {
                        q.setLong(1, week);
                        try (var r = q.executeQuery()) {
                            while (r.next()) {
                                var score =
                                        new PlayerResult(
                                                r.getString(1),
                                                r.getString(2),
                                                r.getInt(3),
                                                r.getInt(4),
                                                r.getObject(5) != null,
                                                player.equals(bytesUuid(r.getBytes(6))));
                                if (score.mine()) mine = score;
                                standings.add(score);
                            }
                        }
                    }
                    standings.sort(
                            Comparator.comparingInt(PlayerResult::points)
                                    .reversed()
                                    .thenComparing(PlayerResult::name));
                    var choices =
                            last || mine != null
                                    ? List.<Quote>of()
                                    : quotes(c, player).stream().filter(f -> !f.project()).toList();
                    return new Contest(week, choices, standings.stream().limit(10).toList(), mine);
                });
    }
}
