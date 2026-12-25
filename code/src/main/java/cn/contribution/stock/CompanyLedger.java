package cn.contribution.stock;

import static cn.contribution.account.AccountService.bytesUuid;
import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.industry.BuiltInIndustry;
import cn.contribution.industry.CompanyWork;
import cn.contribution.telemetry.Telemetry;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** The caller owns the market lock and the transaction, including rollover and payouts. */
final class CompanyLedger {
    private CompanyLedger() {}

    private static final int WEEK = 168;
    private static final int UNITS = 20;
    private static final int CHART_DAYS = 360;

    record Definition(
            String key,
            String name,
            String icon,
            BuiltInIndustry industry,
            String business,
            int base) {}

    static final List<Definition> DEFINITIONS =
            List.of(
                    new Definition(
                            "sky",
                            "天际建筑",
                            "brick",
                            BuiltInIndustry.CONSTRUCTION_LANDSCAPING,
                            "建筑施工、园林布置与装饰",
                            32),
                    new Definition(
                            "deep",
                            "深岩矿业",
                            "iron_ingot",
                            BuiltInIndustry.MINING_METALLURGY,
                            "掘进与一般采矿的基础工作量",
                            30),
                    new Definition(
                            "rare",
                            "远古资源",
                            "netherite_scrap",
                            BuiltInIndustry.MINING_METALLURGY,
                            "矿物采集与真实掘进配对产生的勘探奖励",
                            38),
                    new Definition(
                            "fire",
                            "烈焰能源",
                            "blaze_powder",
                            BuiltInIndustry.ENERGY_CHEMICAL,
                            "燃料与化工生产",
                            33),
                    new Definition(
                            "mill",
                            "精工制造",
                            "iron_pickaxe",
                            BuiltInIndustry.PROCESSING_MANUFACTURING,
                            "加工、锻造与工具制造",
                            34),
                    new Definition(
                            "red",
                            "红石智造",
                            "redstone",
                            BuiltInIndustry.TECHNOLOGY_MAGIC,
                            "红石元件、设备调试与附魔",
                            36),
                    new Definition(
                            "farm",
                            "麦浪农业",
                            "wheat",
                            BuiltInIndustry.AGRICULTURE_FORESTRY_LIVESTOCK_FISHERY,
                            "农林采集、繁育与钓鱼",
                            28),
                    new Definition(
                            "camp",
                            "远征补给",
                            "golden_apple",
                            BuiltInIndustry.MILITARY_FOOD_MEDICINE,
                            "武器、食物与药品",
                            31),
                    new Definition(
                            "rail",
                            "星轨物流",
                            "minecart",
                            BuiltInIndustry.CIRCULATION_SERVICES,
                            "交通出行与交易",
                            35),
                    new Definition(
                            "book",
                            "典藏书社",
                            "book",
                            BuiltInIndustry.CULTURE_EDUCATION_LIVELIHOOD,
                            "教育、文化与生活互动",
                            29));

    // The first UTC Monday after the Thursday Unix epoch started at hour 96.
    private static long monday(long hour) {
        return hour - Math.floorMod(hour - 96, WEEK);
    }

    private static int budget(int units) {
        return units < 1000 * UNITS ? 0 : Math.min(12, Math.max(1, units / (2000 * UNITS)));
    }

    static void refresh(Connection c, long utcHour) throws SQLException {
        if (utcHour < 0) throw new SQLException("Negative company hour");
        long previous = CompanyWork.lockHour(c);
        if (previous < 0) {
            initialize(c, utcHour);
            return;
        }
        if (previous >= utcHour) return;
        MarketJournal.start(c, previous);
        var windows = closeWork(c, previous, utcHour);
        var firms = companies(c);
        for (var firm : firms) {
            Window window = windows.computeIfAbsent(firm.key, ignored -> new Window());
            update(c, firm, window, previous, utcHour);
        }
        ProjectMarket.refresh(c, previous, utcHour, windows);
        MarketJournal.alerts(c, utcHour, 0);
        if (monday(previous) < monday(utcHour)) {
            MarketJournal.award(c, previous, utcHour);
            // No trades can occur during catch-up. All subsequent Mondays have the same holdings.
            try (var q =
                    c.prepareStatement(
                            "UPDATE stock_position SET eligible=quantity WHERE eligible<>quantity"
                                    + " AND stock_id IN (SELECT stock_id FROM stock_company WHERE"
                                    + " company_key NOT LIKE 'p-%')")) {
                q.executeUpdate();
            }
        }
        try (var q =
                c.prepareStatement("UPDATE company_clock SET epoch_hour=? WHERE singleton_id=1")) {
            q.setLong(1, utcHour);
            q.executeUpdate();
        }
    }

    private static void initialize(Connection c, long hour) throws SQLException {
        long day = hour / 24;
        try (var clock =
                        c.prepareStatement(
                                "INSERT INTO company_clock (singleton_id,epoch_hour) VALUES (1,?)");
                var listing =
                        c.prepareStatement(
                                "INSERT INTO stock_listing (item_id,item_name,industry_id,"
                                    + "listed_day,initial_price,price,high_price,low_price,wave_base,ou_noise,status,last_price_day)"
                                    + " VALUES (?,?,?,?,?,?,?,?,0,0,'ACTIVE',?)",
                                PreparedStatement.RETURN_GENERATED_KEYS);
                var firm =
                        c.prepareStatement(
                                "INSERT INTO stock_company (stock_id,company_key,fair,business)"
                                        + " VALUES (?,?,?,?)");
                var daily =
                        c.prepareStatement(
                                "INSERT INTO stock_daily_price (stock_id,game_day,price,status)"
                                        + " VALUES (?,?,?,'ACTIVE')")) {
            clock.setLong(1, hour);
            clock.executeUpdate();
            for (var d : DEFINITIONS) {
                listing.setString(1, "minecraft:" + d.icon);
                listing.setString(2, d.name);
                listing.setString(3, "contribution:" + d.industry.path());
                listing.setLong(4, day);
                for (int i = 5; i <= 8; i++) listing.setInt(i, d.base);
                listing.setLong(9, day);
                listing.executeUpdate();
                try (var keys = listing.getGeneratedKeys()) {
                    if (!keys.next()) throw new SQLException("Missing company listing ID");
                    firm.setLong(1, keys.getLong(1));
                    daily.setLong(1, keys.getLong(1));
                    MarketTape.observe(c, keys.getLong(1), hour, d.base, d.base, true);
                }
                firm.setString(2, d.key);
                firm.setInt(3, d.base);
                firm.setString(4, d.business);
                firm.addBatch();
                daily.setLong(2, day);
                daily.setInt(3, d.base);
                daily.addBatch();
            }
            firm.executeBatch();
            daily.executeBatch();
        }
    }

    private record Firm(
            long id,
            String key,
            String name,
            int base,
            int supply,
            int price,
            int lastBudget,
            int lastDividend,
            int fair,
            int points24,
            int points168,
            int budget,
            long lastPriceDay) {}

    private static List<Firm> companies(Connection c) throws SQLException {
        List<Firm> result = new ArrayList<>();
        try (var q =
                        c.prepareStatement(
                                "SELECT"
                                    + " f.stock_id,f.company_key,s.item_name,s.initial_price,f.supply,s.price,f.last_budget,f.last_dividend"
                                    + ",f.fair,f.points24,f.points168,f.budget,s.last_price_day"
                                    + " FROM stock_company f JOIN stock_listing s ON"
                                    + " s.stock_id=f.stock_id WHERE f.company_key NOT LIKE 'p-%'"
                                    + " ORDER BY f.stock_id FOR UPDATE");
                var rows = q.executeQuery()) {
            while (rows.next()) {
                result.add(
                        new Firm(
                                rows.getLong(1),
                                rows.getString(2),
                                rows.getString(3),
                                rows.getInt(4),
                                rows.getInt(5),
                                rows.getInt(6),
                                rows.getInt(7),
                                rows.getInt(8),
                                rows.getInt(9),
                                rows.getInt(10),
                                rows.getInt(11),
                                rows.getInt(12),
                                rows.getLong(13)));
            }
        }
        if (result.size() != DEFINITIONS.size())
            throw new SQLException("Incomplete company market");
        return result;
    }

    /**
     * The UTC clock lock serializes this close with the statistics writer. Leave later hours open.
     */
    private static Map<String, Window> closeWork(Connection c, long previous, long hour)
            throws SQLException {
        Map<String, Window> windows = new HashMap<>();
        try (var aggregate =
                        c.prepareStatement(
                                "INSERT INTO stock_company_hour (epoch_hour,company_key,units)"
                                    + " SELECT epoch_hour,company_key,LEAST(SUM(units),40000) FROM"
                                    + " company_work WHERE epoch_hour>=? AND epoch_hour<? GROUP BY"
                                    + " epoch_hour,company_key");
                var remove = c.prepareStatement("DELETE FROM company_work WHERE epoch_hour<?");
                var read =
                        c.prepareStatement(
                                "SELECT epoch_hour,company_key,units FROM stock_company_hour"
                                        + " WHERE epoch_hour>=? AND epoch_hour<? FOR UPDATE");
                var expire =
                        c.prepareStatement("DELETE FROM stock_company_hour WHERE epoch_hour<?")) {
            aggregate.setLong(1, previous);
            aggregate.setLong(2, hour);
            aggregate.executeUpdate();
            remove.setLong(1, hour);
            remove.executeUpdate();
            var daily = new HashMap<MarketJournal.Day, Long>();
            read.setLong(1, previous - WEEK);
            read.setLong(2, hour);
            try (var rows = read.executeQuery()) {
                while (rows.next()) {
                    if (rows.getLong(1) >= previous)
                        daily.merge(
                                new MarketJournal.Day(rows.getString(2), rows.getLong(1) / 24),
                                rows.getLong(3),
                                Long::sum);
                    windows.computeIfAbsent(rows.getString(2), ignored -> new Window())
                            .add(
                                    rows.getLong(1),
                                    rows.getInt(3),
                                    previous,
                                    hour,
                                    rows.getString(2));
                }
            }
            MarketJournal.writeWork(c, daily);
            expire.setLong(1, hour - WEEK);
            expire.executeUpdate();
        }
        return windows;
    }

    /** Sparse changes keep ten years without activity as cheap as one year without activity. */
    record Points(int day, int week) {}

    static final class Window {
        private final TreeMap<Long, Points> timeline = new TreeMap<>();

        Points at(long hour) {
            var row = timeline.floorEntry(hour);
            return row == null ? new Points(0, 0) : row.getValue();
        }

        private static final class Delta {
            int day;
            int week;
            int priceDay;
            int priceWeek;
        }

        final TreeMap<Long, Delta> changes = new TreeMap<>();
        final TreeMap<Long, Integer> weeks = new TreeMap<>();
        long closedUnits;

        void add(long workHour, int units, long previous, long hour, String key) {
            // A small batch can make a difference without amplifying a solo hour beyond 1,000
            // points.
            int factor =
                    switch (key) {
                        case "mill" -> 8;
                        case "camp" -> 3;
                        default -> 1;
                    };
            int priced = Math.min(units * factor, Math.max(units, 1000 * UNITS));
            if (workHour >= previous) closedUnits += units;
            // A contribution made in hour H enters the quote at H+1 and exits at H+25 / H+169.
            long start = workHour + 1;
            long first = previous + 1;
            if (start + WEEK > first) {
                Delta entry =
                        changes.computeIfAbsent(Math.max(start, first), ignored -> new Delta());
                entry.week += units;
                entry.priceWeek += priced;
                if (start + 24 > first) {
                    entry.day += units;
                    entry.priceDay += priced;
                }
                if (start + 24 > first && start + 24 <= hour) {
                    var expiry = changes.computeIfAbsent(start + 24, ignored -> new Delta());
                    expiry.day -= units;
                    expiry.priceDay -= priced;
                }
                if (start + WEEK <= hour) {
                    var expiry = changes.computeIfAbsent(start + WEEK, ignored -> new Delta());
                    expiry.week -= units;
                    expiry.priceWeek -= priced;
                }
            }
            weeks.merge(monday(workHour), units, Integer::sum);
        }
    }

    private static void update(Connection c, Firm firm, Window window, long previous, long hour)
            throws SQLException {
        int dayUnits = 0, weekUnits = 0, pricedDay = 0, pricedWeek = 0;
        int fair = firm.base;
        int high = firm.price, low = firm.price;
        var closes = new TreeMap<Long, Integer>();
        // The last live sample may have expired entirely before the next quote.
        window.changes.putIfAbsent(previous + 1, new Window.Delta());
        int contestClose = firm.fair;
        long contestBoundary = monday(previous) + WEEK;
        for (var event : window.changes.entrySet()) {
            dayUnits += event.getValue().day;
            weekUnits += event.getValue().week;
            pricedDay += event.getValue().priceDay;
            pricedWeek += event.getValue().priceWeek;
            window.timeline.put(event.getKey(), new Points(dayUnits / UNITS, weekUnits / UNITS));
            fair = CompanyPricing.value(firm.base, pricedDay / UNITS, pricedWeek / UNITS);
            if (event.getKey() <= contestBoundary) contestClose = fair;
            int price = fair + CompanyPricing.premium(firm.supply);
            closes.put(event.getKey() / 24, price);
            high = Math.max(high, price);
            low = Math.min(low, price);
        }
        int lastBudget = firm.lastBudget, lastDividend = firm.lastDividend;
        long currentWeek = monday(hour);
        if (monday(previous) < currentWeek) {
            MarketJournal.settle(c, monday(previous), firm.id, contestClose);
            lastBudget = 0;
            lastDividend = 0;
            for (var week : window.weeks.subMap(monday(previous), currentWeek).entrySet()) {
                int available = budget(week.getValue());
                if (available == 0) continue;
                long boundary = week.getKey() + WEEK;
                int distributed =
                        distribute(c, firm, boundary, available, week.getKey() == monday(previous));
                if (boundary == currentWeek) {
                    lastBudget = available;
                    lastDividend = distributed;
                }
            }
        }
        long day = hour / 24;
        int price = closes.lastEntry().getValue();
        // Only publish a real quote. Catch-up closes for quiet past days remain close-only.
        if (day != previous / 24 || price != firm.price || fair != firm.fair)
            MarketTape.observe(c, firm.id, hour, price, fair, hour % 24 == 0);
        int currentBudget = budget(window.weeks.getOrDefault(currentWeek, 0));
        // Keep the sparse timeline for projects and reports even when this company has
        // nothing to persist. Work can change the windows without crossing a price step.
        if (fair != firm.fair
                || dayUnits / UNITS != firm.points24
                || weekUnits / UNITS != firm.points168
                || currentBudget != firm.budget
                || lastBudget != firm.lastBudget
                || lastDividend != firm.lastDividend) {
            try (var market =
                    c.prepareStatement(
                            "UPDATE stock_company SET"
                                + " fair=?,points24=?,points168=?,budget=?,last_budget=?,last_dividend=?"
                                + " WHERE stock_id=?")) {
                market.setInt(1, fair);
                market.setInt(2, dayUnits / UNITS);
                market.setInt(3, weekUnits / UNITS);
                market.setInt(4, currentBudget);
                market.setInt(5, lastBudget);
                market.setInt(6, lastDividend);
                market.setLong(7, firm.id);
                market.executeUpdate();
            }
        }
        // Always close a new UTC day, and retain intraday highs/lows on a round trip.
        if (day != previous / 24
                || day != firm.lastPriceDay
                || high != firm.price
                || low != firm.price) {
            try (var listing =
                            c.prepareStatement(
                                    "UPDATE stock_listing SET"
                                        + " price=?,high_price=GREATEST(high_price,?),low_price=LEAST(low_price,?),last_price_day=?"
                                        + " WHERE stock_id=?");
                    var daily =
                            c.prepareStatement(
                                    "INSERT INTO stock_daily_price (stock_id,game_day,price,status)"
                                            + " VALUES (?,?,?,'ACTIVE') ON DUPLICATE KEY UPDATE"
                                            + " price=VALUES(price)")) {
                listing.setInt(1, price);
                listing.setInt(2, high);
                listing.setInt(3, low);
                listing.setLong(4, day);
                listing.setLong(5, firm.id);
                listing.executeUpdate();
                // Keep all turning days. Fill quiet days only as far back as the 360-day trend
                // needs.
                for (long d = Math.max(closes.firstKey(), day - CHART_DAYS); d <= day; d++) {
                    if (!closes.containsKey(d)) closes.put(d, closes.floorEntry(d).getValue());
                }
                daily.setLong(1, firm.id);
                for (var close : closes.entrySet()) {
                    daily.setLong(2, close.getKey());
                    daily.setInt(3, close.getValue());
                    daily.addBatch();
                }
                daily.executeBatch();
            }
        }
        if (Telemetry.enabled()) {
            // Use the actual covered interval. Do not create synthetic hours after downtime.
            Telemetry.committed(
                    "company_hour",
                    null,
                    "company",
                    knownKey(firm.key),
                    "stock_id",
                    firm.id,
                    "epoch_hour",
                    hour,
                    "elapsed_hours",
                    hour - previous,
                    "work_units",
                    window.closedUnits,
                    "points_24h",
                    dayUnits / UNITS,
                    "points_168h",
                    weekUnits / UNITS,
                    "fair",
                    fair,
                    "price",
                    price,
                    "supply",
                    firm.supply,
                    "budget",
                    currentBudget);
        }
    }

    private static String knownKey(String key) {
        for (var definition : DEFINITIONS) if (definition.key.equals(key)) return definition.key;
        return "unknown";
    }

    private record Holder(byte[] player, int shares) {}

    private static int distribute(
            Connection c, Firm firm, long boundary, int available, boolean firstWeek)
            throws SQLException {
        List<Holder> holders = new ArrayList<>();
        long total = 0;
        try (var q =
                c.prepareStatement(
                        "SELECT player_uuid,quantity,eligible FROM stock_position WHERE stock_id=?"
                                + " AND quantity>0 ORDER BY player_uuid FOR UPDATE")) {
            q.setLong(1, firm.id);
            try (var rows = q.executeQuery()) {
                while (rows.next()) {
                    int shares = rows.getInt(2);
                    if (firstWeek) shares = Math.min(shares, rows.getInt(3));
                    if (shares <= 0) continue;
                    total += shares;
                    holders.add(new Holder(rows.getBytes(1), shares));
                }
            }
        }
        int distributed = 0, credited = 0, recipients = 0;
        for (var holder : holders) {
            int award = CompanyPricing.dividend(available, holder.shares, total);
            int paid = award == 0 ? 0 : credit(c, firm, boundary, holder.player, award);
            if (Telemetry.enabled()) {
                Telemetry.committed(
                        "stock_dividend",
                        bytesUuid(holder.player),
                        "company",
                        knownKey(firm.key),
                        "stock_id",
                        firm.id,
                        "epoch_hour",
                        boundary,
                        "eligible_shares",
                        holder.shares,
                        "award",
                        award,
                        "paid",
                        paid,
                        "pending",
                        award - paid);
            }
            if (award == 0) continue;
            credited += paid;
            distributed += award;
            recipients++;
        }
        if (Telemetry.enabled()) {
            Telemetry.committed(
                    "company_dividend",
                    null,
                    "company",
                    knownKey(firm.key),
                    "stock_id",
                    firm.id,
                    "epoch_hour",
                    boundary,
                    "budget",
                    available,
                    "eligible_shares",
                    total,
                    "eligible_holders",
                    holders.size(),
                    "recipients",
                    recipients,
                    "distributed",
                    distributed,
                    "paid",
                    credited,
                    "pending",
                    distributed - credited);
        }
        MarketJournal.payout(c, firm.id, boundary, available, distributed);
        return distributed;
    }

    private static int credit(Connection c, Firm firm, long boundary, byte[] player, int award)
            throws SQLException {
        int balance;
        String name;
        try (var account =
                c.prepareStatement(
                        "SELECT player_name,balance FROM contribution_account"
                                + " WHERE player_uuid=? FOR UPDATE")) {
            account.setBytes(1, player);
            try (var rows = account.executeQuery()) {
                if (!rows.next()) throw new SQLException("Company shareholder has no account");
                balance = rows.getInt(2);
                name = rows.getString(1);
            }
        }
        int paid = Math.min(award, Integer.MAX_VALUE - balance);
        UUID owner = bytesUuid(player);
        cn.contribution.mail.PostOffice.send(
                c,
                owner,
                "stock:dividend:" + boundary + ":" + firm.id + ":" + owner,
                "stock",
                firm.name + " · 周分红",
                "本次分配 "
                        + award
                        + " 点，到账 "
                        + paid
                        + " 点。"
                        + (paid == award
                                ? ""
                                : "余款 " + (award - paid) + " 点可在腾出余额后用 /stock claim 领取。"),
                "stock portfolio");
        if (paid < award) {
            try (var refund =
                            c.prepareStatement(
                                    "INSERT INTO stock_refund (player_uuid,stock_id,amount,claimed)"
                                            + " VALUES (?,?,?,0) ON DUPLICATE KEY UPDATE"
                                            + " amount=amount+VALUES(amount)");
                    var notice =
                            c.prepareStatement(
                                    "INSERT INTO stock_notice"
                                        + " (player_uuid,stock_id,game_day,kind,message,delivered_at)"
                                        + " VALUES (?,?,?,'DIVIDEND',?,NULL)")) {
                refund.setBytes(1, player);
                refund.setLong(2, firm.id);
                refund.setInt(3, award - paid);
                refund.executeUpdate();
                notice.setBytes(1, player);
                notice.setLong(2, firm.id);
                notice.setLong(3, boundary / 24);
                notice.setString(
                        4,
                        "[股票] "
                                + firm.name
                                + " 周分红中有 "
                                + (award - paid)
                                + " 点超过余额上限，腾出余额后可用 /stock claim 领取");
                notice.executeUpdate();
            }
        }
        if (paid == 0) return 0;
        byte[] request =
                ("company-dividend|" + firm.id + "|" + boundary + "|" + owner)
                        .getBytes(StandardCharsets.UTF_8);
        try (var update =
                        c.prepareStatement(
                                "UPDATE contribution_account SET balance=?,"
                                        + "updated_at=CURRENT_TIMESTAMP(6) WHERE player_uuid=?");
                var ledger =
                        c.prepareStatement(
                                "INSERT INTO contribution_transaction (transaction_id,"
                                    + "idempotency_id,request_hash,player_uuid,player_name,amount,income_delta,balance_before,balance_after,type,source,reason,operator,server_id,created_at,note)"
                                    + " VALUES"
                                    + " (?,?,?,?,?,?,0,?,?,'STOCK','contribution:stock',?,'stock-market','stock-main',"
                                    + "CURRENT_TIMESTAMP(6),NULL)")) {
            update.setInt(1, balance + paid);
            update.setBytes(2, player);
            update.executeUpdate();
            ledger.setBytes(1, uuidBytes(UUID.randomUUID()));
            ledger.setBytes(2, uuidBytes(UUID.nameUUIDFromBytes(request)));
            ledger.setBytes(3, MessageDigest.getInstance("SHA-256").digest(request));
            ledger.setBytes(4, player);
            ledger.setString(5, name);
            ledger.setInt(6, paid);
            ledger.setInt(7, balance);
            ledger.setInt(8, balance + paid);
            ledger.setString(9, firm.name + "周分红");
            ledger.executeUpdate();
            Telemetry.wallet(owner, "STOCK", paid, 0, balance + paid, "STOCK_DIVIDEND");
            return paid;
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /** A single ten-row snapshot. No trade, account or activity history reads on the UI path. */
    static List<StockView.News> news(Connection c, long untilClock) throws SQLException {
        List<StockView.News> news = new ArrayList<>();
        int budget = 0, distributed = 0;
        try (var q =
                        c.prepareStatement(
                                "SELECT"
                                    + " s.item_name,f.points24,f.points168,f.budget,f.last_budget,f.last_dividend"
                                    + " FROM stock_company f JOIN stock_listing s ON"
                                    + " s.stock_id=f.stock_id WHERE f.company_key NOT LIKE 'p-%'"
                                    + " ORDER BY f.points24 DESC,f.points168 DESC,f.stock_id");
                var rows = q.executeQuery()) {
            while (rows.next()) {
                budget += rows.getInt(5);
                distributed += rows.getInt(6);
                if (news.size() >= 2 || rows.getInt(3) == 0) continue;
                String text =
                        rows.getString(1)
                                + " 近24小时 "
                                + rows.getInt(2)
                                + " 分，近7天 "
                                + rows.getInt(3)
                                + " 分，本周分红预算 "
                                + rows.getInt(4)
                                + " 点";
                news.add(new StockView.News(text, untilClock, true));
            }
        }
        if (budget > 0) {
            news.add(
                    new StockView.News(
                            "上周全市场分红预算 " + budget + " 点，已分配 " + distributed + " 点",
                            untilClock,
                            true));
        }
        news.addAll(0, ProjectMarket.news(c, untilClock));
        return List.copyOf(news);
    }
}
