package cn.contribution.industry;

import cn.contribution.account.AccountService;
import cn.contribution.industry.activity.ActivityRules;

import java.sql.Connection;
import java.sql.SQLException;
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
            ActivityLedger.apply(c, Map.of(today, 700L), "survival");
            ActivityLedger.apply(c, Map.of(today, 500L, tomorrow, 1L), "survival");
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
        } finally {
            c.rollback(clean);
        }
    }
}
