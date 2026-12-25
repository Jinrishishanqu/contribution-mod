package cn.contribution.industry;

import cn.contribution.account.AccountIdentityService;
import cn.contribution.account.AccountService;
import cn.contribution.api.AccountTarget;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;
import cn.contribution.industry.activity.*;
import cn.contribution.reward.RewardConfigGuard;
import cn.contribution.telemetry.Telemetry;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;

public final class ActivityChecks {
    private static final ActivityRule STONE = ActivityRules.byKey("mine/minecraft:stone");
    private static final ActivityRule NETHER = ActivityRules.byKey("mine/minecraft:netherrack");
    private static final ActivityRule DEBRIS =
            ActivityRules.byKey("premium/minecraft:ancient_debris");

    public static void main(String[] args) throws Exception {
        ActivityEconomyChecks.verify();
        testMath();
        Telemetry.start(
                Files.createTempDirectory(Path.of("build"), "activity-observations-"),
                "test",
                "26.3",
                true);
        try {
            testTransactions();
        } finally {
            Telemetry.stop();
        }
        System.out.println("Activity settlement, restart, replay and cutover checks passed");
    }

    private static void testMath() throws Exception {
        var progress = new ActivityLedger.Progress();
        progress.accept(15, NETHER, 15);
        check(progress.earned == 0, "no rounding up");
        progress = ActivityLedger.Progress.decode(progress.earned, progress.encode());
        progress.accept(16, NETHER, 15985);
        check(progress.earned == 20000, "netherrack carry");
        progress.accept(16, STONE, 16000);
        check(progress.earned == 164000, "mixed group 8.2");
        progress.accept(17, STONE, 16000);
        check(progress.earned == 324000, "next hour full allowance");
        var ore = new ActivityLedger.Progress();
        ore.accept(1, DEBRIS, 4);
        check(ore.earned == 80, "ore alone has no premium");
        ore.accept(1, NETHER, 2000);
        check(ore.earned == (125 + 1000) * 20, "prospecting");
        var reverse = new ActivityLedger.Progress();
        reverse.accept(1, NETHER, 2000);
        reverse.accept(1, DEBRIS, 4);
        check(reverse.earned == ore.earned, "ore and excavation order");
        reverse.accept(1, DEBRIS, 4000);
        check(reverse.earned == (125 + 4004 + 1000) * 20, "ore bonus never exceeds excavation");
        var fractions = new ActivityLedger.Progress();
        fractions.accept(1, ActivityRules.event("contribution:culture/bell"), 1001);
        check(fractions.earned == 20002, "sub-point discount preserved");
        fractions.accept(1, ActivityRules.distance("elytra"), 99_999_999);
        fractions.accept(2, ActivityRules.distance("elytra"), 1);
        check(fractions.earned == 20042, "distance carry");
        for (int hour = 3; hour < 200; hour++) fractions.accept(hour, STONE, 1);
        check(fractions.hours.size() == 24, "bounded hourly state");
        long before = fractions.earned;
        fractions.accept(1, STONE, 1000);
        check(fractions.earned - before == 4000, "old replay does not reset hourly quota");
        var cooldown = new ExpiringDedup<Long>(128, 1200);
        check(
                cooldown.accept(1L, 0)
                        && !cooldown.accept(1L, 100)
                        && cooldown.accept(2L, 100)
                        && !cooldown.accept(1L, 1200)
                        && cooldown.accept(1L, 2400),
                "sliding cooldown");
    }

    private static void testTransactions() throws Exception {
        var config = new ServerConfig();
        config.database.mode = "embedded";
        Path root = Files.createTempDirectory(Path.of("build"), "activity-tests-");
        var snapshot = new RuleSnapshot();
        snapshot.events.putAll(GameEventRules.loadBuiltIn().entries());
        var journal = root.resolve("journal");
        var dbPath = root.resolve("db");
        var player = UUID.randomUUID();
        var activeOnly = UUID.randomUUID();
        var key =
                new StatisticsService.PlayerIndustryKey(
                        player, BuiltInIndustry.MINING_METALLURGY.path());
        var legacy =
                new StatisticsService.Batch(
                        UUID.randomUUID(),
                        1,
                        snapshot.hash(),
                        Map.of(),
                        Map.of(),
                        Map.of(key, 375L),
                        Map.of());
        var modern =
                new StatisticsService.Batch(
                        UUID.randomUUID(),
                        2,
                        snapshot.hash(),
                        Map.of(),
                        Map.of(),
                        Map.of(key, 16000L),
                        Map.of(),
                        Map.of(),
                        Map.of(
                                new ActivityLedger.Key(player, 200, STONE),
                                16000L,
                                new ActivityLedger.Key(activeOnly, 200, NETHER),
                                16000L),
                        true);
        try (var db = new DatabaseService(config, dbPath)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "startup");
            RewardConfigGuard.initialize(db, config).join();
            var accounts = new AccountService(db, config.serverId);
            accounts.registerPlayer(player, "MinerTest").join();
            accounts.registerPlayer(activeOnly, "OnlyActivity").join();
            var stats = new StatisticsService(db, config, journal, snapshot);
            try {
                var empty = stats.activityReceipt(player).join();
                check(
                        empty.hourUnits() == 0
                                && empty.pendingCredits() == 0
                                && empty.pointsToNext().intValueExact() == 1000,
                        "empty receipt must not create any work");
                stats.writeJournal(legacy);
                stats.writeJournal(modern);
                for (var batch : List.of(modern, legacy)) {
                    var restored =
                            StatisticsService.readJournal(journal.resolve(batch.id() + ".bin"));
                    check(
                            restored.modern() == batch.modern()
                                    && restored.activity().equals(batch.activity()),
                            "versioned recovery");
                    db.transaction(
                                    c -> {
                                        stats.writeBatch(c, restored);
                                        stats.writeBatch(c, batch);
                                        return null;
                                    })
                            .join();
                }
                var unissued =
                        db.transaction(c -> ActivityLedger.receipt(c, player, 200, config)).join();
                check(
                        unissued.hourUnits() == 160_000
                                && unissued.dayUnits() == 160_000
                                && unissued.earnedUnits() == 160_000
                                && unissued.pendingCredits() == 9
                                && unissued.pointsToNext().intValueExact() == 500,
                        "committed work includes legacy fraction in payout only");
                var pay = new DevelopmentRewardService(db, config);
                db.transaction(c -> pay.processPage(c, null)).join();
                pay.settlePlayer(player).join();
                var issued = stats.activityReceipt(player).join();
                check(
                        issued.paidCredits() == 9
                                && issued.pendingCredits() == 0
                                && issued.pointsToNext().intValueExact() == 500,
                        "activity receipt follows actual settlement");
                check(
                        accounts.account(AccountTarget.byUuid(player))
                                        .join()
                                        .orElseThrow()
                                        .balance()
                                == 9,
                        "legacy 1.5 plus new 8 once");
                check(
                        accounts.account(AccountTarget.byUuid(activeOnly))
                                        .join()
                                        .orElseThrow()
                                        .balance()
                                == 1,
                        "only new events");
                check(
                        stats.playerSummaryData(player)
                                        .join()
                                        .development(BuiltInIndustry.MINING_METALLURGY)
                                == 16375,
                        "legacy statistics retained");
            } finally {
                stats.close();
            }
        }
        try (var db = new DatabaseService(config, dbPath)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "reopen");
            var stats = new StatisticsService(db, config, journal, snapshot);
            try {
                var next =
                        new StatisticsService.Batch(
                                UUID.randomUUID(),
                                3,
                                snapshot.hash(),
                                Map.of(),
                                Map.of(),
                                Map.of(),
                                Map.of(),
                                Map.of(),
                                Map.of(new ActivityLedger.Key(player, 200, STONE), 2500L),
                                true);
                db.transaction(
                                c -> {
                                    stats.writeBatch(c, modern);
                                    stats.writeBatch(c, next);
                                    return null;
                                })
                        .join();
                new DevelopmentRewardService(db, config).settlePlayer(player).join();
                var accounts = new AccountService(db, config.serverId);
                check(
                        accounts.account(AccountTarget.byUuid(player))
                                        .join()
                                        .orElseThrow()
                                        .balance()
                                == 10,
                        "restart and old fraction");
                check(
                        stats.activitySummary(player).join().contains("8.5"),
                        "display includes actual earned units");
                var restarted = stats.activityReceipt(player).join();
                check(
                        restarted.paidCredits() == 10
                                && restarted.pointsToNext().intValueExact() == 1000,
                        "exact legacy plus new boundary after restart");
                verifyDatedWork(db, config, stats, snapshot, journal, accounts, player);
                ActivityObservationChecks.verify(db, player);
            } finally {
                stats.close();
            }
        }
    }

    private static void verifyDatedWork(
            DatabaseService db,
            ServerConfig config,
            StatisticsService stats,
            RuleSnapshot snapshot,
            Path journal,
            AccountService accounts,
            UUID oldPlayer)
            throws Exception {
        var worker = UUID.randomUUID();
        var ore = UUID.randomUUID();
        accounts.registerPlayer(worker, "DayWorker").join();
        accounts.registerPlayer(ore, "DayProspector").join();
        String mining = "contribution:mining_metallurgy";
        String culture = "contribution:culture_education_livelihood";
        var bell = ActivityRules.event("contribution:culture/bell");
        check(
                new ActivityLedger.Key(oldPlayer, 200, STONE)
                        .canonical()
                        .equals("Key[uuid=" + oldPlayer + ", hour=200, rule=" + STONE + "]"),
                "CSU6 key encoding");
        check(
                db.transaction(
                                c -> {
                                    try (var q =
                                                    c.prepareStatement(
                                                            "SELECT COUNT(*) FROM stock_work");
                                            var rows = q.executeQuery()) {
                                        rows.next();
                                        return rows.getInt(1) == 0;
                                    }
                                })
                        .join(),
                "undated CSU6 journals do not guess the stock day");
        var dated =
                work(
                        snapshot,
                        4,
                        Map.of(
                                new ActivityLedger.Key(worker, 201, STONE, 10), 6000L,
                                new ActivityLedger.Key(worker, 201, STONE, 11), 20L,
                                new ActivityLedger.Key(worker, 201, bell, 11), 5L,
                                new ActivityLedger.Key(ore, 201, NETHER, 11), 500L,
                                new ActivityLedger.Key(ore, 201, DEBRIS, 11), 1L));
        stats.writeJournal(dated);
        var restored = StatisticsService.readJournal(journal.resolve(dated.id() + ".bin"));
        check(
                restored.activity().equals(dated.activity())
                        && restored.affectsThrough(10)
                        && !restored.affectsThrough(9),
                "CSU7 activity-only batch date");
        var pending = new StatisticsService(db, config, journal, snapshot);
        try {
            pending.recordHealth();
            check(
                    pending.isDrainedThrough(9) && !pending.isDrainedThrough(10),
                    "pending journal prevents premature close");
        } finally {
            pending.close();
        }
        db.transaction(
                        c -> {
                            try (var clock =
                                    c.prepareStatement(
                                            "INSERT INTO company_clock(singleton_id,epoch_hour)"
                                                    + " VALUES (1,201)")) {
                                clock.executeUpdate();
                            }
                            stats.writeBatch(c, restored);
                            stats.writeBatch(c, dated);
                            MarketWorkChecks.expectWork(
                                    c, worker, Map.of("201/deep", 20_000L, "201/book", 100L));
                            MarketWorkChecks.expectWork(
                                    c, ore, Map.of("201/deep", 640L, "201/rare", 4_980L));
                            check(
                                    units(c, worker, 10, mining) == 20_000,
                                    "per-player industry cap");
                            check(
                                    units(c, worker, 11, mining) == 80,
                                    "same-hour marginal rate across game days");
                            check(units(c, worker, 11, culture) == 100, "industry separated");
                            check(
                                    units(c, ore, 11, mining) == 5620,
                                    "extraction bonus included once");
                            try (var q =
                                    c.prepareStatement(
                                            "SELECT game_day FROM statistics_batch WHERE"
                                                    + " batch_id=?")) {
                                q.setBytes(1, AccountService.uuidBytes(dated.id()));
                                try (var row = q.executeQuery()) {
                                    check(
                                            row.next() && row.getLong(1) == 11,
                                            "max activity day in batch metadata");
                                }
                            }
                            try (var seal =
                                            c.prepareStatement(
                                                    "INSERT INTO"
                                                        + " statistics_day_close(server_id,game_day,config_hash,closed_at)"
                                                        + " VALUES (?,10,?,CURRENT_TIMESTAMP(6))");
                                    var remove =
                                            c.prepareStatement(
                                                    "DELETE FROM stock_work WHERE game_day=10")) {
                                seal.setString(1, config.serverId);
                                seal.setBytes(2, snapshot.hash());
                                seal.executeUpdate();
                                remove.executeUpdate();
                            }
                            stats.writeBatch(
                                    c,
                                    work(
                                            snapshot,
                                            5,
                                            Map.of(
                                                    new ActivityLedger.Key(worker, 201, STONE, 10),
                                                            10L,
                                                    new ActivityLedger.Key(worker, 202, bell, 11),
                                                            1000L)));
                            check(units(c, worker, 10, mining) == 0, "sealed work never recreated");
                            check(
                                    units(c, worker, 11, culture) == 20_000,
                                    "cap shared across batches and hours");
                            return null;
                        })
                .join();
        var other = new ServerConfig();
        other.serverId = "second";
        other.mainServer = false;
        var secondary =
                new StatisticsService(db, other, journal.resolveSibling("second"), snapshot);
        try {
            db.transaction(
                            c -> {
                                secondary.writeBatch(
                                        c,
                                        work(
                                                snapshot,
                                                6,
                                                Map.of(
                                                        new ActivityLedger.Key(
                                                                worker, 201, STONE, 11),
                                                        20L)));
                                check(
                                        units(c, worker, 11, mining) == 160,
                                        "shared account and day across servers");
                                return null;
                            })
                    .join();
        } finally {
            secondary.close();
        }
        var target = UUID.randomUUID();
        db.transaction(
                        c -> {
                            try (var update =
                                            c.prepareStatement(
                                                    "UPDATE player_activity_credit SET"
                                                        + " support_units=5000,"
                                                        + " earned_units=earned_units+5000 WHERE"
                                                        + " player_uuid=?");
                                    var extra =
                                            c.prepareStatement(
                                                    "INSERT INTO"
                                                        + " stock_work(game_day,industry_id,player_uuid,units)"
                                                        + " VALUES (11,?,?,19900)")) {
                                update.setBytes(1, AccountService.uuidBytes(worker));
                                update.executeUpdate();
                                extra.setString(1, mining);
                                extra.setBytes(2, AccountService.uuidBytes(target));
                                extra.executeUpdate();
                            }
                            try (var extra =
                                    c.prepareStatement(
                                            "INSERT INTO"
                                                + " company_work(epoch_hour,company_key,player_uuid,units)"
                                                + " VALUES (201,'book',?,19950)")) {
                                extra.setBytes(1, AccountService.uuidBytes(target));
                                extra.executeUpdate();
                            }
                            seedCompanyPosition(c, worker);
                            return null;
                        })
                .join();
        var identity = new AccountIdentityService(db);
        check(identity.migrate(worker, target).join().startsWith("已迁移"), "migrate account");
        check(stats.activitySummary(target).join().contains("扶持累计 0.25"), "support included once");
        check(
                stats.activityReceipt(target).join().supportUnits() == 5000,
                "receipt preserves support after migration");
        db.transaction(
                        c -> {
                            check(
                                    units(c, worker, 11, mining) == 0
                                            && units(c, target, 11, mining) == 20_000,
                                    "work moves with capped merge");
                            MarketWorkChecks.expectWork(c, worker, Map.of());
                            MarketWorkChecks.expectWork(
                                    c,
                                    target,
                                    Map.of(
                                            "201/deep",
                                            20_000L,
                                            "201/book",
                                            20_000L,
                                            "202/book",
                                            20_000L));
                            checkSupply(c, target, 4, 3, 31);
                            try (var q =
                                    c.prepareStatement(
                                            "UPDATE contribution_account SET"
                                                    + " player_name_normalized='bot_retired' WHERE"
                                                    + " player_uuid=?")) {
                                q.setBytes(1, AccountService.uuidBytes(target));
                                q.executeUpdate();
                            }
                            return null;
                        })
                .join();
        check(
                identity.removeBotAccounts().join() == 1
                        && db.transaction(c -> units(c, target, 11, mining)).join() == 0,
                "bot cleanup removes unsettled work");
        db.transaction(
                        c -> {
                            MarketWorkChecks.expectWork(c, target, Map.of());
                            MarketWorkChecks.expectWork(
                                    c, ore, Map.of("201/deep", 640L, "201/rare", 4_980L));
                            checkSupply(c, target, 0, 0, 30);
                            return null;
                        })
                .join();
    }

    private static void seedCompanyPosition(Connection c, UUID player) throws SQLException {
        try (var query = c.createStatement()) {
            query.executeUpdate(
                    "INSERT INTO stock_listing(stock_id,item_id,item_name,industry_id,"
                        + "listed_day,initial_price,price,high_price,low_price,wave_base,ou_noise,status,last_price_day)"
                        + " VALUES(1,'minecraft:iron_ingot','深岩矿业','contribution:mining_metallurgy',"
                        + "8,30,31,31,30,0,0,'ACTIVE',8)");
            query.executeUpdate(
                    "INSERT INTO stock_daily_price(stock_id,game_day,price,status)"
                            + " VALUES(1,8,31,'ACTIVE')");
            query.executeUpdate(
                    "INSERT INTO stock_company(stock_id,company_key,fair,supply,business)"
                            + " VALUES(1,'deep',30,4,'采矿')");
        }
        try (var insert =
                c.prepareStatement(
                        "INSERT INTO"
                            + " stock_position(player_uuid,stock_id,quantity,bought_day,bought_quantity,eligible)"
                            + " VALUES(?,1,4,201,1,3)")) {
            insert.setBytes(1, AccountService.uuidBytes(player));
            insert.executeUpdate();
        }
    }

    private static void checkSupply(Connection c, UUID owner, int supply, int eligible, int price)
            throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT f.supply,s.price,d.price,p.quantity,p.eligible FROM stock_company f"
                            + " JOIN stock_listing s ON s.stock_id=f.stock_id JOIN"
                            + " stock_daily_price d ON d.stock_id=f.stock_id AND d.game_day=8 LEFT"
                            + " JOIN stock_position p ON p.stock_id=f.stock_id AND p.player_uuid=?"
                            + " WHERE f.stock_id=1")) {
            q.setBytes(1, AccountService.uuidBytes(owner));
            try (var rows = q.executeQuery()) {
                check(
                        rows.next()
                                && rows.getInt(1) == supply
                                && rows.getInt(2) == price
                                && rows.getInt(3) == price
                                && rows.getInt(4) == supply
                                && rows.wasNull() == (supply == 0)
                                && rows.getInt(5) == eligible,
                        "identity changes keep supply, price, position and dividend eligibility"
                                + " consistent");
            }
        }
    }

    private static StatisticsService.Batch work(
            RuleSnapshot rules, long sequence, Map<ActivityLedger.Key, Long> inputs) {
        return new StatisticsService.Batch(
                UUID.randomUUID(),
                sequence,
                rules.hash(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                inputs,
                true);
    }

    private static long units(Connection c, UUID player, long day, String id) throws SQLException {
        try (var query =
                c.prepareStatement(
                        "SELECT units FROM stock_work WHERE player_uuid=? AND game_day=? AND"
                                + " industry_id=?")) {
            query.setBytes(1, AccountService.uuidBytes(player));
            query.setLong(2, day);
            query.setString(3, id);
            try (var row = query.executeQuery()) {
                return row.next() ? row.getLong(1) : 0;
            }
        }
    }

    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
    }
}
