package cn.contribution.stock;

import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.ContributionMod;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;
import cn.contribution.industry.BuiltInIndustry;
import cn.contribution.industry.RuleManager;
import cn.contribution.telemetry.Telemetry;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Shared-DB stock market. No client classes, inventory items or cross-server caches. */
public final class StockService {
    private final DatabaseService database;
    private final String serverId;
    private final boolean mainServer;
    private boolean ticking;
    private boolean coverageChecked;
    private long settledDay = -1;
    private long retirementClosed = -1;
    private long legacyDue = Long.MIN_VALUE;
    private volatile Headlines headlines;

    private record Headlines(long from, long until, List<StockView.News> items) {}

    private long lastCompanyPoll = -1;
    private long retryClockAfter;

    private List<StockView.News> clockNews(Connection c, long clock) throws SQLException {
        var cache = headlines;
        if (cache != null && clock >= cache.from && clock < cache.until) return cache.items;
        var items = CompanyMarket.news(c, clock);
        long until = clock + 1200;
        for (var item : items) until = Math.min(until, item.untilClock());
        headlines = new Headlines(clock, until, items);
        return items;
    }

    private boolean clockPublishing;
    private int nextClockTick;
    private int nextTick;
    private int nextPendingNoticeTick;
    private boolean replicaClockPolling;
    private int nextReplicaClockTick;
    private boolean noticePolling;
    private int nextNoticeTick;
    private final Random swanRandom = new Random();
    private final OnlinePlayerSnapshot onlinePlayers = new OnlinePlayerSnapshot();

    public StockService(DatabaseService database, ServerConfig config) {
        this.database = database;
        this.serverId = config.serverId;
        this.mainServer = config.mainServer;
    }

    public void tick(MinecraftServer server) {
        if (!mainServer) {
            tickReplicaClock(server);
            return;
        }
        publishClock(server);
        if (ticking
                || server.getTickCount() < nextTick
                || database.state() != DatabaseState.AVAILABLE
                || !RuleManager.historyReady()) return;
        nextTick = server.getTickCount() + 20;
        long clock = server.overworld().getOverworldClockTime();
        long today = RuleManager.day(server);
        int time = (int) Math.floorMod(clock, 24000);
        long wall = System.currentTimeMillis();
        long wallHour = wall / 3_600_000L;
        if (coverageChecked
                && settledDay == today
                && (time < 8000 || retirementClosed >= today)
                && lastCompanyPoll == wallHour
                && wall < retryClockAfter
                && clock < legacyDue) return;
        ticking = true;
        boolean repairCoverage = !coverageChecked;
        database.transaction(
                        connection -> {
                            long storedDay;
                            long closedDay;
                            try (PreparedStatement query =
                                            connection.prepareStatement(
                                                    "SELECT game_day, last_retirement_close_day,"
                                                        + " clock_server_id FROM stock_market_state"
                                                        + " WHERE singleton_id = 1 FOR UPDATE");
                                    ResultSet rows = query.executeQuery()) {
                                rows.next();
                                storedDay = rows.getLong(1);
                                closedDay = rows.getLong(2);
                                String owner = rows.getString(3);
                                if (owner != null && !owner.equals(serverId))
                                    throw new SQLException(
                                            "Market clock is owned by server_id="
                                                    + owner
                                                    + ", not "
                                                    + serverId);
                            }
                            if (storedDay > today)
                                throw new SQLException("Market clock is ahead of the main world");
                            long pending =
                                    StockSwanService.finishLegacy(connection, clock, swanRandom);
                            boolean transitioned = false;
                            long dbHour = wallHour;
                            if (today >= 2
                                    && (CompanyMarket.hour(connection) >= 0
                                            || CompanyMarket.readyForSwitch(connection, pending))) {
                                dbHour = CompanyMarket.now(connection);
                                transitioned = CompanyMarket.refresh(connection, today, dbHour);
                                storedDay = today;
                                closedDay = today;
                            } else {
                                if (storedDay >= 0 && storedDay < today && closedDay < storedDay) {
                                    StockSettlement.closeRetirements(connection, storedDay);
                                    closedDay = storedDay;
                                }
                                if (storedDay < today) {
                                    long target = storedDay < 0 ? today : storedDay + 1;
                                    boolean existingWorldFirstRun =
                                            storedDay < 0
                                                    && RuleManager.firstDay(connection) >= target;
                                    if (target >= 2
                                            && !existingWorldFirstRun
                                            && !StockSettlement.industryReady(
                                                    connection, target - 1))
                                        return new TickResult(
                                                0, storedDay, closedDay, pending, dbHour);
                                    if (target >= 2) {
                                        if (existingWorldFirstRun)
                                            StockSettlement.initialize(connection, target);
                                        else StockSettlement.run(connection, target);
                                    }
                                    storedDay = target;
                                    transitioned = true;
                                }
                                if (repairCoverage && storedDay >= 2)
                                    StockSettlement.initialize(connection, storedDay);
                                if (storedDay == today && time >= 8000 && closedDay < today) {
                                    StockSettlement.closeRetirements(connection, today);
                                    closedDay = today;
                                }
                            }
                            try (PreparedStatement update =
                                    connection.prepareStatement(
                                            "UPDATE stock_market_state SET game_day = ?, day_time ="
                                                + " ?, last_retirement_close_day = ?, updated_at ="
                                                + " CURRENT_TIMESTAMP(6) WHERE singleton_id = 1")) {
                                update.setLong(1, storedDay);
                                update.setInt(2, storedDay == today ? time : 0);
                                update.setLong(3, closedDay);
                                update.executeUpdate();
                            }
                            return new TickResult(
                                    transitioned ? 2 : 1, storedDay, closedDay, pending, dbHour);
                        })
                .whenComplete(
                        (done, error) ->
                                server.execute(
                                        () -> {
                                            ticking = false;
                                            if (error != null) {
                                                nextTick = server.getTickCount() + 600;
                                                ContributionMod.LOGGER.warn(
                                                        "Stock market daily transition is pending:"
                                                                + " {}",
                                                        error.toString());
                                            } else if (done.state() == 0) {
                                                nextTick = server.getTickCount() + 100;
                                                if (server.getTickCount()
                                                        >= nextPendingNoticeTick) {
                                                    nextPendingNoticeTick =
                                                            server.getTickCount() + 1200;
                                                    ContributionMod.LOGGER.warn(
                                                            "Stock market day {} is waiting for"
                                                                + " industry_daily_settlement day"
                                                                + " {}. Check statistics_day_close"
                                                                + " for all configured"
                                                                + " statisticsServers.",
                                                            today,
                                                            today - 1);
                                                }
                                            } else {
                                                coverageChecked = true;
                                                lastCompanyPoll = wallHour;
                                                retryClockAfter =
                                                        done.dbHour() == wallHour
                                                                ? Long.MAX_VALUE
                                                                : wall + 10_000;
                                                settledDay = done.day();
                                                retirementClosed = done.closed();
                                                legacyDue = done.legacyDue();
                                                headlines = null;
                                                if (done.state() == 2)
                                                    server.getPlayerList()
                                                            .getPlayers()
                                                            .forEach(
                                                                    player ->
                                                                            claim(
                                                                                    player
                                                                                            .getUUID(),
                                                                                    UUID
                                                                                            .randomUUID()));
                                            }
                                        }));
    }

    private record TickResult(int state, long day, long closed, long legacyDue, long dbHour) {}

    /** Heartbeats do not inherit settlement readiness, rollback or retry delays. */
    private void publishClock(MinecraftServer server) {
        if (clockPublishing
                || server.getTickCount() < nextClockTick
                || database.state() != DatabaseState.AVAILABLE) return;
        clockPublishing = true;
        nextClockTick = server.getTickCount() + 20;
        long clock = server.overworld().getOverworldClockTime();
        long day = Math.max(0, Math.floorDiv(clock, 24_000));
        int time = (int) Math.floorMod(clock, 24_000);
        long revision = StockUiNetwork.nextClockRevision();
        database.transaction(
                        connection -> {
                            StockMarketClock.publish(connection, serverId, clock);
                            return clockNews(connection, clock);
                        })
                .whenComplete(
                        (news, error) ->
                                server.execute(
                                        () -> {
                                            clockPublishing = false;
                                            if (error != null) {
                                                ContributionMod.LOGGER.warn(
                                                        "Stock market heartbeat failed: {}",
                                                        error.toString());
                                                return;
                                            }
                                            StockUiNetwork.broadcastClock(
                                                    server.getPlayerList().getPlayers(),
                                                    day,
                                                    time,
                                                    news,
                                                    revision);
                                        }));
    }

    /** One shared-clock read per secondary server, never one query per player. */
    private void tickReplicaClock(MinecraftServer server) {
        if (replicaClockPolling
                || server.getTickCount() < nextReplicaClockTick
                || database.state() != DatabaseState.AVAILABLE
                || server.getPlayerList().getPlayers().isEmpty()) return;
        replicaClockPolling = true;
        nextReplicaClockTick = server.getTickCount() + 20;
        long revision = StockUiNetwork.nextClockRevision();
        database.transaction(
                        connection -> {
                            try (PreparedStatement query =
                                            connection.prepareStatement(
                                                    "SELECT observed_day, observed_time,"
                                                        + " observed_at > CURRENT_TIMESTAMP(6) -"
                                                        + " INTERVAL '5' SECOND FROM"
                                                        + " stock_market_state WHERE singleton_id ="
                                                        + " 1");
                                    ResultSet rows = query.executeQuery()) {
                                rows.next();
                                long day = rows.getBoolean(3) ? rows.getLong(1) : -1;
                                int time = day < 0 ? -1 : rows.getInt(2);
                                return new ClockResult(
                                        day,
                                        time,
                                        day < 0
                                                ? List.of()
                                                : clockNews(connection, day * 24_000 + time));
                            }
                        })
                .whenComplete(
                        (clock, error) ->
                                server.execute(
                                        () -> {
                                            replicaClockPolling = false;
                                            if (error == null)
                                                StockUiNetwork.broadcastClock(
                                                        server.getPlayerList().getPlayers(),
                                                        clock.day(),
                                                        clock.time(),
                                                        clock.news(),
                                                        revision);
                                        }));
    }

    private record ClockResult(long day, int time, List<StockView.News> news) {}

    public void invalidateOnlinePlayers() {
        onlinePlayers.invalidate();
    }

    private void refreshOnlinePlayers(MinecraftServer server) {
        int tick = server.getTickCount();
        if (!onlinePlayers.needsRefresh(tick)) return;
        onlinePlayers.replace(
                server.getPlayerList().getPlayers().stream()
                        .map(
                                player ->
                                        new StockSwanService.Player(
                                                player.getUUID(), player.getGameProfile().name()))
                        .toList(),
                tick);
    }

    public void requestRecovery() {
        coverageChecked = false;
        nextTick = 0;
        nextClockTick = 0;
        nextReplicaClockTick = 0;
    }

    /**
     * One bounded off-thread notice query per server every ten seconds, including non-main servers.
     */
    public void tickNotices(MinecraftServer server) {
        if (noticePolling
                || server.getTickCount() < nextNoticeTick
                || database.state() != DatabaseState.AVAILABLE) return;
        nextNoticeTick = server.getTickCount() + 200;
        refreshOnlinePlayers(server);
        List<UUID> online = onlinePlayers.ids();
        if (online.isEmpty()) return;
        noticePolling = true;
        database.transaction(
                        connection -> {
                            String markers =
                                    String.join(
                                            ",", java.util.Collections.nCopies(online.size(), "?"));
                            List<Notice> notices = new ArrayList<>();
                            try (PreparedStatement query =
                                    connection.prepareStatement(
                                            "SELECT player_uuid, stock_id, game_day, kind, message"
                                                + " FROM stock_notice WHERE delivered_at IS NULL"
                                                + " AND player_uuid IN ("
                                                    + markers
                                                    + ") ORDER BY game_day, stock_id LIMIT 100 FOR"
                                                    + " UPDATE")) {
                                for (int i = 0; i < online.size(); i++)
                                    query.setBytes(i + 1, uuidBytes(online.get(i)));
                                try (ResultSet rows = query.executeQuery()) {
                                    while (rows.next())
                                        notices.add(
                                                new Notice(
                                                        cn.contribution.account.AccountService
                                                                .bytesUuid(rows.getBytes(1)),
                                                        rows.getLong(2),
                                                        rows.getLong(3),
                                                        rows.getString(4),
                                                        rows.getString(5)));
                                }
                            }
                            try (PreparedStatement update =
                                    connection.prepareStatement(
                                            "UPDATE stock_notice SET delivered_at ="
                                                + " CURRENT_TIMESTAMP(6) WHERE player_uuid = ? AND"
                                                + " stock_id = ? AND game_day = ? AND kind = ? AND"
                                                + " delivered_at IS NULL")) {
                                for (Notice notice : notices) {
                                    update.setBytes(1, uuidBytes(notice.player()));
                                    update.setLong(2, notice.stock());
                                    update.setLong(3, notice.day());
                                    update.setString(4, notice.kind());
                                    update.addBatch();
                                }
                                if (!notices.isEmpty()) update.executeBatch();
                            }
                            return notices;
                        })
                .whenComplete(
                        (notices, error) ->
                                server.execute(
                                        () -> {
                                            noticePolling = false;
                                            if (error != null) return;
                                            for (Notice notice : notices) {
                                                ServerPlayer player =
                                                        server.getPlayerList()
                                                                .getPlayer(notice.player());
                                                if (player != null)
                                                    player.sendSystemMessage(
                                                            Component.literal(notice.message()));
                                            }
                                        }));
    }

    private record Notice(UUID player, long stock, long day, String kind, String message) {}

    public CompletableFuture<StockView.Market> market(UUID player) {
        return database.transaction(
                connection -> loadMarket(connection, player, marketClock(connection, player)));
    }

    private record MarketClock(
            long day,
            long clockDay,
            int time,
            boolean fresh,
            long hour,
            Integer balance,
            long remainingBuy) {
        long tradeDay() {
            return hour < 0 ? day : hour;
        }

        long chartDay() {
            return hour < 0 ? day : hour / 24;
        }
    }

    // The account, rolling quota and clock share one read. A missing account still has a
    // market clock and must remain distinguishable from a zero-balance account.
    private static MarketClock marketClock(Connection connection, UUID player) throws SQLException {
        try (var query =
                connection.prepareStatement(
                        "SELECT game_day, observed_day, observed_time, observed_at >"
                                + " CURRENT_TIMESTAMP(6) - INTERVAL '5' SECOND,"
                                + " COALESCE(cc.epoch_hour,-1), CURRENT_TIMESTAMP(6),a.balance,("
                                + StockTrading.PURCHASED_24H
                                + ") FROM stock_market_state m LEFT JOIN company_clock cc ON"
                                + " cc.singleton_id=m.singleton_id LEFT JOIN contribution_account a"
                                + " ON a.player_uuid=? WHERE m.singleton_id=1")) {
            byte[] id = uuidBytes(player);
            query.setBytes(1, id);
            query.setBytes(2, id);
            try (var rows = query.executeQuery()) {
                rows.next();
                long day = rows.getLong(1), observed = rows.getLong(2), hour = rows.getLong(5);
                int time = rows.getInt(3);
                boolean fresh = rows.getBoolean(4);
                if (hour >= 0)
                    fresh &=
                            day >= 2
                                    && day <= (time < 2000 ? observed - 1 : observed)
                                    && hour == CompanyMarket.utcHour(rows, 6);
                int balance = rows.getInt(7);
                return new MarketClock(
                        day,
                        observed,
                        time,
                        fresh,
                        hour,
                        rows.wasNull() ? null : balance,
                        StockTrading.remaining(rows.getLong(8)));
            }
        }
    }

    private record QuoteState(
            StockView.PriceRange range,
            String industryId,
            int boughtToday,
            boolean bought,
            boolean sold) {
        StockOrder quote(StockOrder.Window window, StockView.Listing listing, long industryValue) {
            return window.quote(listing, industryValue, boughtToday, bought, sold);
        }
    }

    // Extend the existing price-range read with the position and two unique daily action keys.
    // No trade-history pass, even when the position was sold down to zero.
    private static Map<Long, QuoteState> quoteStates(
            Connection connection, UUID player, long day, List<Long> ids) throws SQLException {
        var states = new HashMap<Long, QuoteState>();
        if (ids.isEmpty()) return states;
        String sql =
                "SELECT"
                    + " s.stock_id,s.high_price,s.low_price,s.industry_id,p.bought_day,p.bought_quantity,"
                    + " b.stock_id IS NOT NULL,d.stock_id IS NOT NULL FROM stock_listing s LEFT"
                    + " JOIN stock_position p ON p.player_uuid=? AND p.stock_id=s.stock_id LEFT"
                    + " JOIN stock_trade b ON b.player_uuid=? AND b.stock_id=s.stock_id AND"
                    + " b.game_day=? AND b.side='BUY' LEFT JOIN stock_trade d ON d.player_uuid=?"
                    + " AND d.stock_id=s.stock_id AND d.game_day=? AND d.side='SELL' WHERE"
                    + " s.stock_id IN ("
                        + String.join(",", java.util.Collections.nCopies(ids.size(), "?"))
                        + ")";
        try (var query = connection.prepareStatement(sql)) {
            var id = uuidBytes(player);
            query.setBytes(1, id);
            query.setBytes(2, id);
            query.setLong(3, day);
            query.setBytes(4, id);
            query.setLong(5, day);
            for (int i = 0; i < ids.size(); i++) query.setLong(i + 6, ids.get(i));
            try (var rows = query.executeQuery()) {
                while (rows.next()) {
                    states.put(
                            rows.getLong(1),
                            new QuoteState(
                                    new StockView.PriceRange(rows.getInt(2), rows.getInt(3)),
                                    rows.getString(4),
                                    rows.getLong(5) == day ? rows.getInt(6) : 0,
                                    rows.getBoolean(7),
                                    rows.getBoolean(8)));
                }
            }
        }
        return states;
    }

    private static Map<Long, StockOrder> orders(
            StockView.Market market, Integer balance, Map<Long, QuoteState> states) {
        long total = 0;
        var industries = new HashMap<String, Long>();
        for (var listing : market.listings()) {
            if (listing.owned() <= 0) continue;
            long value = (long) listing.price() * listing.owned();
            total += value;
            industries.merge(states.get(listing.id()).industryId(), value, Long::sum);
        }
        var window =
                new StockOrder.Window(
                        market.day(),
                        market.clockDay(),
                        market.clockTime(),
                        market.clockFresh(),
                        balance,
                        market.remainingBuy(),
                        total);
        var orders = new HashMap<Long, StockOrder>();
        for (var listing : market.listings()) {
            var state = states.get(listing.id());
            orders.put(
                    listing.id(),
                    state.quote(window, listing, industries.getOrDefault(state.industryId(), 0L)));
        }
        return orders;
    }

    // A direct detail request needs only this player's open positions, not the whole dashboard.
    private static StockOrder detailOrder(
            Connection connection,
            UUID player,
            MarketClock clock,
            StockView.Listing listing,
            QuoteState state)
            throws SQLException {
        long total = 0, industryValue = 0;
        try (var query =
                connection.prepareStatement(
                        "SELECT s.industry_id,s.price,p.quantity FROM stock_position p JOIN"
                            + " stock_listing s ON s.stock_id=p.stock_id WHERE p.player_uuid=? AND"
                            + " p.quantity>0 AND s.status<>'DELISTED'")) {
            query.setBytes(1, uuidBytes(player));
            try (var rows = query.executeQuery()) {
                while (rows.next()) {
                    long value = rows.getLong(2) * rows.getLong(3);
                    total += value;
                    if (state.industryId().equals(rows.getString(1))) industryValue += value;
                }
            }
        }
        var window =
                new StockOrder.Window(
                        clock.day(),
                        clock.clockDay(),
                        clock.time(),
                        clock.fresh(),
                        clock.balance(),
                        clock.remainingBuy(),
                        total);
        return state.quote(window, listing, industryValue);
    }

    private static StockView.Market loadMarket(
            Connection connection, UUID player, MarketClock clock) throws SQLException {
        List<StockView.Listing> listings = new ArrayList<>();
        try (PreparedStatement query =
                connection.prepareStatement(
                        "SELECT s.stock_id, s.item_id, s.item_name, s.industry_id, s.price,"
                            + " s.initial_price, s.status, COALESCE(p.quantity, 0), s.listed_day,"
                            + " sc.fair,sc.supply,sc.points24,sc.points168,sc.budget,COALESCE(p.eligible,0),sc.business,cc.epoch_hour"
                            + " FROM stock_listing s LEFT JOIN stock_position p ON"
                            + " p.stock_id=s.stock_id AND p.player_uuid=? LEFT JOIN stock_company"
                            + " sc ON sc.stock_id=s.stock_id LEFT JOIN company_clock cc ON"
                            + " cc.singleton_id=1 WHERE s.status <> 'DELISTED' ORDER BY"
                            + " s.industry_id, s.item_name")) {
            query.setBytes(1, uuidBytes(player));
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) listings.add(listing(rows));
            }
        }
        return new StockView.Market(
                clock.chartDay(),
                clock.time(),
                List.copyOf(listings),
                clock.clockDay(),
                clock.time(),
                clock.fresh(),
                clock.remainingBuy(),
                StockSignal.board(connection, clock.day()));
    }

    public CompletableFuture<StockView.Dashboard> dashboard(UUID player) {
        return database.transaction(
                connection -> {
                    var clock = marketClock(connection, player);
                    StockView.Market market = loadMarket(connection, player, clock);
                    var states =
                            quoteStates(
                                    connection,
                                    player,
                                    clock.tradeDay(),
                                    market.listings().stream().map(StockView.Listing::id).toList());
                    Map<Long, List<StockView.PricePoint>> curves = new HashMap<>();
                    var ranges = new HashMap<Long, StockView.PriceRange>();
                    states.forEach(
                            (id, state) -> {
                                curves.put(id, new ArrayList<>());
                                ranges.put(id, state.range());
                            });
                    try (PreparedStatement query =
                            connection.prepareStatement(
                                    "SELECT p.stock_id, p.game_day, p.price FROM stock_daily_price"
                                        + " p JOIN stock_listing s ON s.stock_id = p.stock_id WHERE"
                                        + " s.status <> 'DELISTED' AND p.game_day >= ? ORDER BY"
                                        + " p.stock_id, p.game_day")) {
                        query.setLong(1, Math.max(0, market.day() - 29));
                        try (ResultSet rows = query.executeQuery()) {
                            while (rows.next()) {
                                List<StockView.PricePoint> points = curves.get(rows.getLong(1));
                                if (points != null)
                                    points.add(
                                            new StockView.PricePoint(
                                                    rows.getLong(2), rows.getInt(3)));
                            }
                        }
                    }
                    var directions = new HashMap<Long, Integer>();
                    var flat = new ArrayList<Long>();
                    for (var listing : market.listings()) {
                        int direction = StockChart.lastMovement(curves.get(listing.id()));
                        directions.put(listing.id(), direction);
                        if (direction == 0) flat.add(listing.id());
                    }
                    if (!flat.isEmpty()) earlierDirections(connection, flat, directions);
                    var balance = clock.balance();
                    return new StockView.Dashboard(
                            market,
                            curves,
                            ranges,
                            portfolio(connection, player, market, balance),
                            directions,
                            market.clockFresh() || clock.hour() >= 0
                                    ? CompanyMarket.news(
                                            connection,
                                            market.clockDay() * 24_000 + market.clockTime(),
                                            clock.hour())
                                    : List.of(),
                            orders(market, balance, states));
                });
    }

    public CompletableFuture<StockView.Detail> detail(UUID player, String symbol, int days) {
        if (days != 7 && days != 30 && days != 360 && days != -1)
            return CompletableFuture.failedFuture(
                    new IllegalArgumentException("Invalid chart range"));
        return database.transaction(
                connection -> {
                    StockView.Listing listing = findListing(connection, player, symbol, false);
                    if (listing == null) return null;
                    var clock = marketClock(connection, player);
                    var state =
                            quoteStates(connection, player, clock.tradeDay(), List.of(listing.id()))
                                    .get(listing.id());
                    var order = detailOrder(connection, player, clock, listing, state);
                    List<StockView.PricePoint> prices = new ArrayList<>();
                    try (PreparedStatement query =
                            connection.prepareStatement(
                                    "SELECT game_day, price FROM stock_daily_price WHERE stock_id ="
                                            + " ? ORDER BY game_day DESC LIMIT 361")) {
                        query.setLong(1, listing.id());
                        try (ResultSet rows = query.executeQuery()) {
                            while (rows.next())
                                prices.add(
                                        new StockView.PricePoint(rows.getLong(1), rows.getInt(2)));
                        }
                    }
                    java.util.Collections.reverse(prices);
                    java.util.Map<Integer, StockView.PriceTrend> trends = new java.util.HashMap<>();
                    for (int span : new int[] {7, 30, 360})
                        if (prices.size() > span) {
                            int old = prices.get(prices.size() - 1 - span).price();
                            int change = listing.price() - old;
                            trends.put(
                                    span,
                                    new StockView.PriceTrend(
                                            span, change, old == 0 ? 0 : change * 100.0 / old));
                        }
                    List<StockView.PricePoint> displayed =
                            days == -1
                                    ? (prices.size() < 361
                                            ? List.copyOf(prices)
                                            : allHistory(connection, listing.id()))
                                    : List.copyOf(
                                            prices.subList(
                                                    Math.max(0, prices.size() - days),
                                                    prices.size()));
                    int direction = StockChart.lastMovement(prices);
                    if (direction == 0)
                        direction =
                                lastMovementDirection(connection, listing.id(), listing.price());
                    int previousPrice =
                            prices.size() >= 2
                                    ? prices.get(prices.size() - 2).price()
                                    : listing.price();
                    return new StockView.Detail(
                            listing,
                            displayed,
                            days,
                            state.range(),
                            positionInfo(connection, player, listing.id()),
                            java.util.Map.copyOf(trends),
                            direction,
                            previousPrice,
                            order);
                });
    }

    private static List<StockView.PricePoint> allHistory(Connection connection, long stockId)
            throws SQLException {
        int count;
        try (PreparedStatement query =
                connection.prepareStatement(
                        "SELECT COUNT(*) FROM stock_daily_price WHERE stock_id = ?")) {
            query.setLong(1, stockId);
            try (ResultSet rows = query.executeQuery()) {
                rows.next();
                count = rows.getInt(1);
            }
        }
        StockChart.ExtremaSampler sample = new StockChart.ExtremaSampler(count, 512);
        try (PreparedStatement query =
                connection.prepareStatement(
                        "SELECT game_day, price FROM stock_daily_price WHERE stock_id = ? ORDER BY"
                                + " game_day")) {
            query.setLong(1, stockId);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next())
                    sample.accept(new StockView.PricePoint(rows.getLong(1), rows.getInt(2)));
            }
        }
        return sample.finish();
    }

    /** One round trip for all flat sparklines. Each correlated lookup stops at the first change. */
    private static void earlierDirections(
            Connection connection, List<Long> ids, Map<Long, Integer> directions)
            throws SQLException {
        String sql =
                "SELECT s.stock_id,s.price,(SELECT p.price FROM stock_daily_price p WHERE"
                    + " p.stock_id=s.stock_id AND p.price<>s.price ORDER BY p.game_day DESC LIMIT"
                    + " 1) FROM stock_listing s WHERE s.stock_id IN ("
                        + String.join(",", java.util.Collections.nCopies(ids.size(), "?"))
                        + ")";
        try (var query = connection.prepareStatement(sql)) {
            for (int i = 0; i < ids.size(); i++) query.setLong(i + 1, ids.get(i));
            try (var rows = query.executeQuery()) {
                while (rows.next()) {
                    int previous = rows.getInt(3);
                    if (!rows.wasNull())
                        directions.put(rows.getLong(1), Integer.compare(rows.getInt(2), previous));
                }
            }
        }
    }

    private static int lastMovementDirection(Connection connection, long stockId, int price)
            throws SQLException {
        try (PreparedStatement query =
                connection.prepareStatement(
                        "SELECT price FROM stock_daily_price WHERE stock_id = ? AND price <> ? "
                                + "ORDER BY game_day DESC LIMIT 1")) {
            query.setLong(1, stockId);
            query.setInt(2, price);
            try (ResultSet rows = query.executeQuery()) {
                return rows.next() ? Integer.compare(price, rows.getInt(1)) : 0;
            }
        }
    }

    private static StockView.Portfolio portfolio(
            Connection connection, UUID player, StockView.Market market, Integer balance)
            throws SQLException {
        java.util.Map<Long, StockView.PositionInfo> positions = loadBasis(connection, player, null);
        long value = 0;
        long cost = 0;
        for (StockView.Listing listing : market.listings()) {
            StockView.PositionInfo position = positions.get(listing.id());
            if (listing.owned() == 0) continue;
            value += (long) listing.price() * listing.owned();
            if (position != null) cost += position.costBasis();
        }
        long realized =
                positions.values().stream().mapToLong(StockView.PositionInfo::realizedProfit).sum();
        return new StockView.Portfolio(
                balance == null ? 0 : balance, value, cost, value - cost, realized, positions);
    }

    private static StockView.PositionInfo positionInfo(
            Connection connection, UUID player, long stockId) throws SQLException {
        return loadBasis(connection, player, stockId)
                .getOrDefault(stockId, new StockView.PositionInfo(0, 0, -1, -1, 0, 0));
    }

    /** Weighted-average acquisition cost, including purchase fees; no main-thread history scan. */
    private static java.util.Map<Long, StockView.PositionInfo> loadBasis(
            Connection connection, UUID player, Long stockId) throws SQLException {
        java.util.Map<Long, Basis> basis = new java.util.HashMap<>();
        String sql =
                "SELECT t.stock_id,t.game_day,t.side,t.quantity,t.price,t.account_delta,sc.stock_id"
                        + " FROM stock_trade t LEFT JOIN stock_company sc ON sc.stock_id=t.stock_id"
                        + " WHERE t.player_uuid=?"
                        + (stockId == null ? "" : " AND t.stock_id = ?")
                        + " ORDER BY t.stock_id, CASE WHEN t.side='EXIT' THEN 1 ELSE 0 END,"
                        + " t.created_at, t.trade_id";
        try (PreparedStatement query = connection.prepareStatement(sql)) {
            query.setBytes(1, uuidBytes(player));
            if (stockId != null) query.setLong(2, stockId);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    long id = rows.getLong(1);
                    long day = rows.getLong(2);
                    if (rows.getObject(7) != null) day /= 24;
                    String side = rows.getString(3);
                    int quantity = rows.getInt(4);
                    Basis value = basis.computeIfAbsent(id, ignored -> new Basis());
                    if ("BUY".equals(side)) {
                        if (value.quantity == 0) value.firstBuyDay = day;
                        value.quantity += quantity;
                        value.costBasis -= rows.getInt(6);
                        value.lastBuyDay = day;
                        value.lastBuyPrice = rows.getInt(5);
                    } else if (value.quantity > 0) {
                        long removed =
                                rows.getObject(7) != null
                                        ? value.costBasis * quantity / value.quantity
                                        : Math.min(
                                                value.costBasis,
                                                Math.round(
                                                        value.costBasis
                                                                * (quantity
                                                                        / (double)
                                                                                value.quantity)));
                        value.quantity -= quantity;
                        value.costBasis -= removed;
                        value.realizedProfit += rows.getInt(6) - removed;
                    }
                }
            }
        }
        try (PreparedStatement query =
                connection.prepareStatement(
                        "SELECT stock_id, amount FROM stock_refund WHERE player_uuid = ? AND NOT"
                                + " EXISTS(SELECT 1 FROM stock_company sc WHERE"
                                + " sc.stock_id=stock_refund.stock_id)"
                                + (stockId == null ? "" : " AND stock_id = ?"))) {
            query.setBytes(1, uuidBytes(player));
            if (stockId != null) query.setLong(2, stockId);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    Basis value = basis.get(rows.getLong(1));
                    if (value == null) continue;
                    value.realizedProfit += rows.getLong(2) - value.costBasis;
                    value.quantity = 0;
                    value.costBasis = 0;
                }
            }
        }
        java.util.Map<Long, StockView.PositionInfo> result = new java.util.HashMap<>();
        basis.forEach(
                (id, value) ->
                        result.put(
                                id,
                                new StockView.PositionInfo(
                                        value.quantity,
                                        value.costBasis,
                                        value.firstBuyDay,
                                        value.lastBuyDay,
                                        value.lastBuyPrice,
                                        value.realizedProfit)));
        return java.util.Map.copyOf(result);
    }

    private static final class Basis {
        int quantity;
        long costBasis;
        long firstBuyDay = -1;
        long lastBuyDay = -1;
        int lastBuyPrice;
        long realizedProfit;
    }

    private record ExpectedQuote(int price, long day) {}

    /** Only validated quantities and listing IDs can enter the observation stream. */
    private record TradeAttempt(UUID player, boolean buy, int quantity) {
        StockView.TradeResult reject(long stockId, String code, String message) {
            if (Telemetry.enabled()) {
                Telemetry.committed(
                        "stock_reject",
                        player,
                        "stock_id",
                        stockId,
                        "buy",
                        buy,
                        "quantity",
                        quantity,
                        "code",
                        code);
            }
            return fail(message);
        }

        StockView.TradeResult outside(String code, String message) {
            if (Telemetry.enabled()) {
                Telemetry.event(
                        "stock_reject",
                        player,
                        "stock_id",
                        0,
                        "buy",
                        buy,
                        "quantity",
                        quantity,
                        "code",
                        code);
            }
            return fail(message);
        }
    }

    public CompletableFuture<StockView.TradeResult> trade(
            UUID player, String symbol, int quantity, boolean buy, UUID idempotency) {
        return submit(player, symbol, quantity, buy, idempotency, null);
    }

    public CompletableFuture<StockView.TradeResult> tradeAt(
            UUID player,
            String symbol,
            int quantity,
            boolean buy,
            UUID requestId,
            int expectedPrice,
            long expectedDay) {
        return submit(
                player,
                symbol,
                quantity,
                buy,
                requestId,
                new ExpectedQuote(expectedPrice, expectedDay));
    }

    private CompletableFuture<StockView.TradeResult> submit(
            UUID player,
            String symbol,
            int quantity,
            boolean buy,
            UUID idempotency,
            ExpectedQuote expected) {
        if (player == null
                || idempotency == null
                || symbol == null
                || symbol.isBlank()
                || symbol.length() > 128
                || quantity < 1
                || quantity > StockTrading.MAX_SHARES)
            return CompletableFuture.completedFuture(
                    new TradeAttempt(player, buy, 0).outside("invalid", "股票、数量或请求 ID 无效"));
        TradeAttempt attempt = new TradeAttempt(player, buy, quantity);
        byte[] hash = hash(player + "|" + symbol + "|" + quantity + "|" + buy);
        return database.transaction(
                        connection ->
                                tradeLocked(
                                        connection, attempt, symbol, idempotency, hash, expected))
                .exceptionallyCompose(
                        error ->
                                database.transaction(
                                                connection -> {
                                                    StockView.TradeResult replay =
                                                            replay(
                                                                    connection,
                                                                    idempotency,
                                                                    hash,
                                                                    attempt);
                                                    return replay == null
                                                            ? attempt.reject(
                                                                    0,
                                                                    "unavailable",
                                                                    "数据暂时不可用；请保留请求 ID 并重试")
                                                            : replay;
                                                })
                                        .exceptionally(
                                                ignored ->
                                                        attempt.outside(
                                                                "unavailable",
                                                                "数据暂时不可用；请保留请求 ID 并重试")));
    }

    /**
     * Reserves a batch identity before any constituent trade begins. A changed retry is rejected.
     */
    public CompletableFuture<Boolean> openBatch(
            UUID player, UUID batchId, String symbols, int quantity, boolean buy) {
        byte[] requestHash = hash(player + "|" + symbols + "|" + quantity + "|" + buy);
        return database.transaction(
                connection -> {
                    try (PreparedStatement query =
                            connection.prepareStatement(
                                    "SELECT player_uuid, request_hash FROM stock_batch_request"
                                            + " WHERE batch_id = ? FOR UPDATE")) {
                        query.setBytes(1, uuidBytes(batchId));
                        try (ResultSet rows = query.executeQuery()) {
                            if (rows.next())
                                return player.equals(
                                                cn.contribution.account.AccountService.bytesUuid(
                                                        rows.getBytes(1)))
                                        && MessageDigest.isEqual(requestHash, rows.getBytes(2));
                        }
                    }
                    try (PreparedStatement insert =
                            connection.prepareStatement(
                                    "INSERT INTO stock_batch_request (batch_id, player_uuid,"
                                            + " request_hash, created_at) VALUES (?, ?, ?,"
                                            + " CURRENT_TIMESTAMP(6))")) {
                        insert.setBytes(1, uuidBytes(batchId));
                        insert.setBytes(2, uuidBytes(player));
                        insert.setBytes(3, requestHash);
                        insert.executeUpdate();
                    }
                    return true;
                });
    }

    private StockView.TradeResult tradeLocked(
            Connection connection,
            TradeAttempt attempt,
            String symbol,
            UUID requestId,
            byte[] hash,
            ExpectedQuote expected)
            throws SQLException {
        UUID player = attempt.player;
        int quantity = attempt.quantity;
        boolean buy = attempt.buy;
        // Lock first. An earlier consistent read would pin a stale MySQL snapshot while
        // waiting for a concurrent purchase on another server, bypassing rolling limits.
        long day;
        int time;
        long clockDay;
        boolean fresh;
        try (PreparedStatement query =
                        connection.prepareStatement(
                                "SELECT game_day, observed_time, observed_day, observed_at >"
                                        + " CURRENT_TIMESTAMP(6) - INTERVAL '5' SECOND FROM"
                                        + " stock_market_state WHERE singleton_id = 1 FOR UPDATE");
                ResultSet rows = query.executeQuery()) {
            rows.next();
            day = rows.getLong(1);
            time = rows.getInt(2);
            clockDay = rows.getLong(3);
            fresh = rows.getBoolean(4);
        }
        StockView.TradeResult replay = replay(connection, requestId, hash, attempt);
        if (replay != null) return replay;
        if (accountRequestExists(connection, requestId))
            return attempt.reject(0, "conflict", "请求 ID 已用于其他账户操作");
        if (!fresh) return attempt.reject(0, "clock_stale", "主服务器市场时钟暂不可用，交易已暂停");
        long accountingDay = time < 2000 ? clockDay - 1 : clockDay;
        if (day > accountingDay) return attempt.reject(0, "clock_ahead", "市场时钟超前于当前游戏日，交易已暂停");
        if (day < accountingDay && CompanyMarket.hour(connection) < 0)
            return attempt.reject(0, "day_pending", "当前游戏日的行业与股价核算尚未完成，交易已暂停");
        if (day < 2) return attempt.reject(0, "not_open", "股市尚未开放，将在第 3 个游戏日上市");
        Account account = lockAccount(connection, player);
        if (account == null) return attempt.reject(0, "account", "未找到玩家账户，请重新进入服务器");
        StockView.Listing stock = findListing(connection, player, symbol, true);
        if (stock == null) return attempt.reject(0, "listing", "未找到这支股票");
        boolean company = stock.report() != null;
        if (company) {
            day = stock.report().hour();
            if (day != CompanyMarket.now(connection))
                return attempt.reject(stock.id(), "hour_pending", "等待整点业绩更新，请稍后刷新");
        }
        long gross = stock.gross(buy, quantity);
        if (expected != null
                && (expected.day() != day || expected.price() != (company ? gross : stock.price())))
            return attempt.reject(stock.id(), "quote_changed", "报价已变，请刷新后重试");
        if (buy && !stock.status().equals("ACTIVE"))
            return attempt.reject(stock.id(), "sell_only", "退市期只允许卖出");
        if (!StockTrading.canTrade(stock, time))
            return attempt.reject(stock.id(), "retiring_closed", "待退市股票仅可在退市日 08:00 至 14:00 前卖出");
        try (PreparedStatement query =
                connection.prepareStatement(
                        "SELECT 1 FROM stock_trade WHERE player_uuid = ? AND stock_id = ? AND"
                                + " game_day = ? AND side = ?")) {
            query.setBytes(1, uuidBytes(player));
            query.setLong(2, stock.id());
            query.setLong(3, day);
            query.setString(4, buy ? "BUY" : "SELL");
            try (ResultSet rows = query.executeQuery()) {
                if (rows.next())
                    return attempt.reject(
                            stock.id(),
                            "frequency",
                            (company ? "本小时" : "今天") + "已对这支股票执行过一次" + (buy ? "买入" : "卖出"));
            }
        }
        Position position = lockPosition(connection, player, stock.id());
        int owned = position == null ? 0 : position.quantity;
        int boughtToday =
                position == null || position.boughtDay != day ? 0 : position.boughtQuantity;
        if (buy && owned + quantity > StockTrading.MAX_SHARES)
            return attempt.reject(
                    stock.id(), "share_limit", "每支股票最多持有 " + StockTrading.MAX_SHARES + " 股");
        if (!buy && quantity > owned - boughtToday)
            return attempt.reject(
                    stock.id(),
                    quantity <= owned ? "locked" : "shares",
                    company ? "可卖持仓不足，本小时买入的股票下个整点后可卖" : "可卖持仓不足，当日买入的股票当天不能卖出");
        long fee = StockTrading.fee(buy, gross);
        long delta = buy ? -gross - fee : gross - fee;
        if (delta < Integer.MIN_VALUE || delta > Integer.MAX_VALUE)
            return attempt.reject(stock.id(), "amount_limit", "交易金额超过单次变动范围");
        long nextBalance = account.balance + delta;
        long nextIncome = account.income;
        if (nextBalance < 0) return attempt.reject(stock.id(), "balance", "余额不足，本次交易未发起");
        if (nextBalance > Integer.MAX_VALUE || nextIncome > Integer.MAX_VALUE)
            return attempt.reject(stock.id(), "balance_limit", "余额或历史总收入超过上限");
        if (buy) {
            StockTrading.BuyLimit reason =
                    StockTrading.buyLimit(
                            connection, player, stock.id(), gross, stock.markIncrease(quantity));
            if (reason != null) return attempt.reject(stock.id(), reason.code(), reason.message());
        }
        if (buy && position == null) {
            try (PreparedStatement insert =
                    connection.prepareStatement(
                            "INSERT INTO stock_position (player_uuid, stock_id, quantity,"
                                    + " bought_day, bought_quantity) VALUES (?, ?, ?, ?, ?)")) {
                insert.setBytes(1, uuidBytes(player));
                insert.setLong(2, stock.id());
                insert.setInt(3, quantity);
                insert.setLong(4, day);
                insert.setInt(5, quantity);
                insert.executeUpdate();
            }
        } else {
            try (PreparedStatement update =
                    connection.prepareStatement(
                            "UPDATE stock_position SET quantity = ?, bought_day = ?,"
                                    + " bought_quantity = ?, eligible=GREATEST(0,eligible-?)"
                                    + " WHERE player_uuid = ? AND stock_id = ?")) {
                update.setInt(1, owned + (buy ? quantity : -quantity));
                update.setLong(2, day);
                update.setInt(3, buy ? boughtToday + quantity : boughtToday);
                update.setInt(4, company && !buy ? quantity : 0);
                update.setBytes(5, uuidBytes(player));
                update.setLong(6, stock.id());
                update.executeUpdate();
            }
        }
        if (company) {
            CompanyMarket.changeSupply(connection, stock.id(), buy ? quantity : -quantity, day);
        }
        try (PreparedStatement update =
                connection.prepareStatement(
                        "UPDATE contribution_account SET balance = ?, total_income = ?, updated_at"
                                + " = CURRENT_TIMESTAMP(6) WHERE player_uuid = ?")) {
            update.setInt(1, (int) nextBalance);
            update.setInt(2, (int) nextIncome);
            update.setBytes(3, uuidBytes(player));
            update.executeUpdate();
        }
        UUID tradeId = UUID.randomUUID();
        try (PreparedStatement insert =
                connection.prepareStatement(
                        "INSERT INTO stock_trade (trade_id, idempotency_id, request_hash,"
                            + " player_uuid, stock_id, game_day, side, quantity, price, gross, fee,"
                            + " account_delta, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,"
                            + " ?, CURRENT_TIMESTAMP(6))")) {
            insert.setBytes(1, uuidBytes(tradeId));
            insert.setBytes(2, uuidBytes(requestId));
            insert.setBytes(3, hash);
            insert.setBytes(4, uuidBytes(player));
            insert.setLong(5, stock.id());
            insert.setLong(6, day);
            insert.setString(7, buy ? "BUY" : "SELL");
            insert.setInt(8, quantity);
            insert.setInt(9, stock.price());
            insert.setLong(10, gross);
            insert.setLong(11, fee);
            insert.setInt(12, (int) delta);
            insert.executeUpdate();
        }
        // A one-point sale is fully consumed by the fee. The stock trade remains replayable;
        // the account ledger requires a real, nonzero balance movement.
        if (delta != 0)
            accountTransaction(
                    connection,
                    tradeId,
                    requestId,
                    hash,
                    player,
                    account.name,
                    (int) delta,
                    0,
                    account.balance,
                    (int) nextBalance,
                    buy ? "SPEND" : "STOCK",
                    (buy ? "买入 " : "卖出 ") + stock.name() + " × " + quantity);
        if (Telemetry.enabled()) {
            int eligible =
                    company ? Math.max(0, stock.report().eligible() - (buy ? 0 : quantity)) : 0;
            Telemetry.committed(
                    "stock_trade",
                    player,
                    "stock_id",
                    stock.id(),
                    "hourly",
                    company,
                    "buy",
                    buy,
                    "quantity",
                    quantity,
                    "price",
                    stock.price(),
                    "gross",
                    gross,
                    "fee",
                    fee,
                    "balance",
                    nextBalance,
                    "held",
                    owned + (buy ? quantity : -quantity),
                    "locked",
                    boughtToday + (buy ? quantity : 0),
                    "eligible",
                    eligible);
        }
        return new StockView.TradeResult(
                true,
                buy ? "买入成功" : "卖出成功",
                stock.id(),
                quantity,
                stock.price(),
                fee,
                (int) nextBalance,
                false,
                gross);
    }

    public CompletableFuture<String> claim(UUID player, UUID requestId) {
        return database.transaction(
                        connection -> {
                            try (PreparedStatement old =
                                    connection.prepareStatement(
                                            "SELECT type,source FROM contribution_transaction WHERE"
                                                + " idempotency_id=? UNION ALL SELECT type,source"
                                                + " FROM contribution_transaction_archive WHERE"
                                                + " idempotency_id=? LIMIT 1")) {
                                byte[] key = uuidBytes(requestId);
                                old.setBytes(1, key);
                                old.setBytes(2, key);
                                try (ResultSet row = old.executeQuery()) {
                                    if (row.next())
                                        return "REFUND".equals(row.getString(1))
                                                        && "contribution:stock"
                                                                .equals(row.getString(2))
                                                ? "股票余款已领取；本次未重复发放"
                                                : "请求 ID 已用于其他账户操作";
                                }
                            }
                            Account account = lockAccount(connection, player);
                            if (account == null) return "账户未就绪";
                            long room = Integer.MAX_VALUE - (long) account.balance;
                            if (room == 0) return "余额已达上限；股票余款保留待领";
                            long total = 0;
                            try (PreparedStatement query =
                                    connection.prepareStatement(
                                            "SELECT stock_id, amount, claimed FROM stock_refund"
                                                    + " WHERE player_uuid = ? AND amount > claimed"
                                                    + " ORDER BY stock_id FOR UPDATE")) {
                                query.setBytes(1, uuidBytes(player));
                                try (ResultSet rows = query.executeQuery()) {
                                    while (rows.next() && total < room) {
                                        long part =
                                                Math.min(
                                                        rows.getLong(2) - rows.getLong(3),
                                                        room - total);
                                        try (PreparedStatement update =
                                                connection.prepareStatement(
                                                        "UPDATE stock_refund SET claimed = claimed"
                                                                + " + ? WHERE player_uuid = ? AND"
                                                                + " stock_id = ?")) {
                                            update.setLong(1, part);
                                            update.setBytes(2, uuidBytes(player));
                                            update.setLong(3, rows.getLong(1));
                                            update.executeUpdate();
                                        }
                                        total += part;
                                    }
                                }
                            }
                            if (total == 0) return "暂无待领取的股票余款";
                            int paid = (int) total;
                            try (PreparedStatement update =
                                    connection.prepareStatement(
                                            "UPDATE contribution_account SET balance = balance + ?,"
                                                    + " updated_at = CURRENT_TIMESTAMP(6) WHERE"
                                                    + " player_uuid = ?")) {
                                update.setInt(1, paid);
                                update.setBytes(2, uuidBytes(player));
                                update.executeUpdate();
                            }
                            accountTransaction(
                                    connection,
                                    UUID.randomUUID(),
                                    requestId,
                                    hash(player + "|refund"),
                                    player,
                                    account.name,
                                    paid,
                                    0,
                                    account.balance,
                                    account.balance + paid,
                                    "REFUND",
                                    "领取股票余款");
                            return "已领取股票余款 " + paid + " 贡献值";
                        })
                .exceptionally(error -> "股票余款领取结果待核实。先检查账户流水，仍有余款时再执行 /stock claim");
    }

    private static StockView.TradeResult replay(
            Connection connection, UUID requestId, byte[] hash, TradeAttempt attempt)
            throws SQLException {
        try (PreparedStatement query =
                connection.prepareStatement(
                        "SELECT t.request_hash, t.stock_id, t.quantity, t.price, t.fee,"
                                + " t.player_uuid, a.balance, t.gross FROM stock_trade t JOIN"
                                + " contribution_account a ON a.player_uuid = t.player_uuid WHERE"
                                + " t.idempotency_id = ?")) {
            query.setBytes(1, uuidBytes(requestId));
            try (ResultSet rows = query.executeQuery()) {
                if (!rows.next()) return null;
                if (!MessageDigest.isEqual(hash, rows.getBytes(1)))
                    return attempt.reject(0, "conflict", "请求 ID 已用于另一笔交易");
                return new StockView.TradeResult(
                        true,
                        "该交易此前已完成，未重复扣款",
                        rows.getLong(2),
                        rows.getInt(3),
                        rows.getInt(4),
                        rows.getLong(5),
                        rows.getInt(7),
                        true,
                        rows.getLong(8));
            }
        }
    }

    private static boolean accountRequestExists(Connection connection, UUID requestId)
            throws SQLException {
        try (PreparedStatement query =
                connection.prepareStatement(
                        "SELECT 1 FROM contribution_transaction WHERE idempotency_id=?"
                                + " UNION ALL SELECT 1 FROM contribution_transaction_archive"
                                + " WHERE idempotency_id=? LIMIT 1")) {
            byte[] key = uuidBytes(requestId);
            query.setBytes(1, key);
            query.setBytes(2, key);
            try (ResultSet rows = query.executeQuery()) {
                return rows.next();
            }
        }
    }

    private static Account lockAccount(Connection connection, UUID player) throws SQLException {
        try (PreparedStatement query =
                connection.prepareStatement(
                        "SELECT player_name, balance, total_income FROM contribution_account WHERE"
                                + " player_uuid = ? FOR UPDATE")) {
            query.setBytes(1, uuidBytes(player));
            try (ResultSet rows = query.executeQuery()) {
                return rows.next()
                        ? new Account(rows.getString(1), rows.getInt(2), rows.getInt(3))
                        : null;
            }
        }
    }

    private static Position lockPosition(Connection connection, UUID player, long stock)
            throws SQLException {
        try (PreparedStatement query =
                connection.prepareStatement(
                        "SELECT quantity, bought_day, bought_quantity FROM stock_position WHERE"
                                + " player_uuid = ? AND stock_id = ? FOR UPDATE")) {
            query.setBytes(1, uuidBytes(player));
            query.setLong(2, stock);
            try (ResultSet rows = query.executeQuery()) {
                return rows.next()
                        ? new Position(rows.getInt(1), rows.getLong(2), rows.getInt(3))
                        : null;
            }
        }
    }

    private static StockView.Listing findListing(
            Connection connection, UUID player, String symbol, boolean activeOnly)
            throws SQLException {
        String condition =
                symbol.matches("[0-9]{1,18}")
                        ? "s.stock_id = ?"
                        : "(s.item_id = ? OR s.item_name = ?)";
        try (PreparedStatement query =
                connection.prepareStatement(
                        "SELECT s.stock_id, s.item_id, s.item_name, s.industry_id, s.price,"
                            + " s.initial_price, s.status, COALESCE(p.quantity, 0), s.listed_day,"
                            + " sc.fair,sc.supply,sc.points24,sc.points168,sc.budget,COALESCE(p.eligible,0),sc.business,cc.epoch_hour"
                            + " FROM stock_listing s LEFT JOIN stock_position p ON"
                            + " p.stock_id=s.stock_id AND p.player_uuid=? LEFT JOIN stock_company"
                            + " sc ON sc.stock_id=s.stock_id LEFT JOIN company_clock cc ON"
                            + " cc.singleton_id=1 WHERE "
                                + condition
                                + (activeOnly ? " AND s.status <> 'DELISTED'" : "")
                                + " ORDER BY s.stock_id DESC LIMIT 1")) {
            query.setBytes(1, uuidBytes(player));
            if (condition.equals("s.stock_id = ?")) query.setLong(2, Long.parseLong(symbol));
            else {
                query.setString(
                        2, symbol.startsWith("minecraft:") ? symbol : "minecraft:" + symbol);
                query.setString(3, symbol);
            }
            try (ResultSet rows = query.executeQuery()) {
                return rows.next() ? listing(rows) : null;
            }
        }
    }

    private static StockView.Listing listing(ResultSet rows) throws SQLException {
        String industry = rows.getString(4);
        for (BuiltInIndustry value : BuiltInIndustry.values())
            if (industry.equals("contribution:" + value.path())) industry = value.displayName();
        return new StockView.Listing(
                rows.getLong(1),
                rows.getString(2),
                rows.getString(3),
                industry,
                rows.getInt(5),
                rows.getInt(6),
                rows.getString(7),
                rows.getInt(8),
                rows.getLong(9),
                rows.getObject(10) == null
                        ? null
                        : new StockView.Company(
                                rows.getInt(10),
                                rows.getInt(11),
                                rows.getInt(12),
                                rows.getInt(13),
                                rows.getInt(14),
                                rows.getInt(15),
                                rows.getString(16),
                                rows.getLong(17)));
    }

    private void accountTransaction(
            Connection connection,
            UUID transaction,
            UUID requestId,
            byte[] hash,
            UUID player,
            String playerName,
            int delta,
            int incomeDelta,
            int before,
            int after,
            String type,
            String reason)
            throws SQLException {
        try (PreparedStatement insert =
                connection.prepareStatement(
                        "INSERT INTO contribution_transaction (transaction_id, idempotency_id,"
                            + " request_hash, player_uuid, player_name, amount, income_delta,"
                            + " balance_before, balance_after, type, source, reason, operator,"
                            + " server_id, created_at, note) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?,"
                            + " ?, ?, ?, ?, CURRENT_TIMESTAMP(6), NULL)")) {
            insert.setBytes(1, uuidBytes(transaction));
            insert.setBytes(2, uuidBytes(requestId));
            insert.setBytes(3, hash);
            insert.setBytes(4, uuidBytes(player));
            insert.setString(5, playerName);
            insert.setInt(6, delta);
            insert.setInt(7, incomeDelta);
            insert.setInt(8, before);
            insert.setInt(9, after);
            insert.setString(10, type);
            insert.setString(11, "contribution:stock");
            insert.setString(12, reason);
            insert.setString(13, "stock-market");
            insert.setString(14, serverId);
            insert.executeUpdate();
            if (Telemetry.enabled()) {
                String flow =
                        switch (type) {
                            case "REFUND" -> "STOCK_REFUND";
                            case "SPEND" -> "STOCK_BUY";
                            case "STOCK" -> "STOCK_SELL";
                            default -> type;
                        };
                Telemetry.wallet(player, type, delta, incomeDelta, after, flow);
            }
        }
    }

    private static byte[] hash(String text) {
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static StockView.TradeResult fail(String message) {
        return new StockView.TradeResult(false, message, 0, 0, 0, 0, 0, false);
    }

    private record Account(String name, int balance, int income) {}

    private record Position(int quantity, long boughtDay, int boughtQuantity) {}
}
