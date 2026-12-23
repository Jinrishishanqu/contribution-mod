package cn.contribution.industry;

import cn.contribution.account.AccountService;
import cn.contribution.industry.activity.ActivityRules;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Exercises the real ledger and the engine's upsert without changing subsequent market fixtures.
 */
public final class MarketWorkChecks {
    private MarketWorkChecks() {}

    public static void verify(Connection c) throws SQLException {
        var clean = c.setSavepoint();
        try {
            UUID player = UUID.randomUUID();
            var stone = ActivityRules.byKey("mine/minecraft:stone");
            var today = new ActivityLedger.Key(player, 100, stone, 1);
            var tomorrow = new ActivityLedger.Key(player, 100, stone, 2);
            try (var reset = c.prepareStatement("DELETE FROM company_clock WHERE singleton_id=1")) {
                reset.executeUpdate();
            }
            ActivityLedger.apply(c, Map.of(today, 700L), "survival");
            ActivityLedger.apply(c, Map.of(today, 500L, tomorrow, 1L), "survival");
            expectWork(c, player, Map.of());
            try (var q =
                    c.prepareStatement(
                            "SELECT game_day,units,earned_units,support_units FROM stock_work w"
                                + " JOIN player_activity_credit a ON a.player_uuid=w.player_uuid"
                                + " WHERE w.player_uuid=? AND industry_id=? ORDER BY game_day")) {
                q.setBytes(1, AccountService.uuidBytes(player));
                q.setString(2, "contribution:mining_metallurgy");
                try (var rows = q.executeQuery()) {
                    if (!rows.next()
                            || rows.getLong(1) != 1
                            || rows.getLong(2) != 20_000
                            || rows.getLong(3) != 24_020
                            || rows.getLong(4) != 0
                            || !rows.next()
                            || rows.getLong(1) != 2
                            || rows.getLong(2) != 20
                            || rows.next()) {
                        throw new AssertionError(
                                "Daily work cap must not reduce personal earnings or carry to"
                                        + " tomorrow");
                    }
                }
            }
            checkHours(c);
        } finally {
            c.rollback(clean);
        }
    }

    private static void checkHours(Connection c) throws SQLException {
        try (var start =
                c.prepareStatement(
                        "INSERT INTO company_clock (singleton_id,epoch_hour) VALUES (1,100)")) {
            start.executeUpdate();
        }
        UUID miner = UUID.randomUUID();
        var nether = ActivityRules.byKey("mine/minecraft:netherrack");
        var debris = ActivityRules.byKey("premium/minecraft:ancient_debris");
        var stone = ActivityRules.byKey("mine/minecraft:stone");
        var ore = new ActivityLedger.Key(miner, 100, debris, 1);
        var rock = new ActivityLedger.Key(miner, 100, nether, 2);
        ActivityLedger.apply(c, Map.of(ore, 1L), "survival");
        expectWork(c, miner, Map.of("100/deep", 20L));
        ActivityLedger.apply(
                c,
                Map.of(
                        rock,
                        498L,
                        new ActivityLedger.Key(miner, 99, stone, 1),
                        10L,
                        new ActivityLedger.Key(miner, 101, stone, 2),
                        2L),
                "second");
        expectWork(c, miner, Map.of("100/deep", 640L, "100/rare", 4_980L, "101/deep", 40L));
        expectEarned(c, miner, 5_860L);
        // The already closed UTC hour keeps its personal credit, never today's work.
        try (var close =
                c.prepareStatement(
                        "UPDATE company_clock SET epoch_hour=101 WHERE singleton_id=1")) {
            close.executeUpdate();
        }
        ActivityLedger.apply(c, Map.of(rock, 16L), "survival");
        expectWork(c, miner, Map.of("100/deep", 640L, "100/rare", 4_980L, "101/deep", 40L));
        expectEarned(c, miner, 5_880L);
        // Same UTC hour and company on two servers, across two world-day boundaries.
        ActivityLedger.apply(
                c, Map.of(new ActivityLedger.Key(miner, 101, stone, 3), 700L), "second");
        ActivityLedger.apply(
                c, Map.of(new ActivityLedger.Key(miner, 101, stone, 4), 400L), "survival");
        expectWork(c, miner, Map.of("100/deep", 640L, "100/rare", 4_980L, "101/deep", 20_000L));
        expectEarned(c, miner, 27_880L);

        UUID builder = UUID.randomUUID();
        var actions = new HashMap<ActivityLedger.Key, Long>();
        for (String id :
                new String[] {
                    "stone", "campfire", "crafting_table", "repeater", "bamboo", "tnt", "hopper"
                }) {
            actions.put(
                    new ActivityLedger.Key(
                            builder, 101, ActivityRules.byKey("place/minecraft:" + id), 4),
                    1L);
        }
        actions.put(
                new ActivityLedger.Key(
                        builder, 101, ActivityRules.event("contribution:culture/bell"), 4),
                1L);
        actions.put(new ActivityLedger.Key(builder, 101, stone, 4), 1L);
        ActivityLedger.apply(c, actions, "survival");
        expectWork(
                c,
                builder,
                Map.of(
                        "101/sky",
                        60L,
                        "101/fire",
                        60L,
                        "101/mill",
                        60L,
                        "101/red",
                        160L,
                        "101/farm",
                        40L,
                        "101/camp",
                        60L,
                        "101/rail",
                        160L,
                        "101/book",
                        20L,
                        "101/deep",
                        20L));

        // This player's interaction budget is exhausted after two hours. Another company's
        // fresh counter must not receive the otherwise valid kills discarded by the day cap.
        UUID fighter = UUID.randomUUID();
        var bell = ActivityRules.event("contribution:culture/bell");
        var combat = ActivityRules.event("contribution:entity/kill_hostile");
        ActivityLedger.apply(
                c,
                Map.of(
                        new ActivityLedger.Key(fighter, 101, bell, 4), 6_000L,
                        new ActivityLedger.Key(fighter, 102, bell, 4), 6_000L,
                        new ActivityLedger.Key(fighter, 103, combat, 4), 1_000L,
                        new ActivityLedger.Key(fighter, 120, combat, 4), 1L),
                "survival");
        expectWork(c, fighter, Map.of("101/book", 20_000L, "102/book", 20_000L, "120/camp", 40L));
        expectEarned(c, fighter, 60_040L);
    }

    static void expectWork(Connection c, UUID player, Map<String, Long> expected)
            throws SQLException {
        var actual = new HashMap<String, Long>();
        try (var query =
                c.prepareStatement(
                        "SELECT epoch_hour,company_key,units FROM company_work WHERE"
                                + " player_uuid=?")) {
            query.setBytes(1, AccountService.uuidBytes(player));
            try (var rows = query.executeQuery()) {
                while (rows.next()) {
                    actual.put(rows.getLong(1) + "/" + rows.getString(2), rows.getLong(3));
                }
            }
        }
        if (!actual.equals(expected))
            throw new AssertionError("Company work " + actual + " expected " + expected);
    }

    private static void expectEarned(Connection c, UUID player, long expected) throws SQLException {
        try (var query =
                c.prepareStatement(
                        "SELECT earned_units FROM player_activity_credit WHERE player_uuid=?")) {
            query.setBytes(1, AccountService.uuidBytes(player));
            try (var rows = query.executeQuery()) {
                if (!rows.next() || rows.getLong(1) != expected) {
                    throw new AssertionError("Company limits changed personal credit " + expected);
                }
            }
        }
    }
}
