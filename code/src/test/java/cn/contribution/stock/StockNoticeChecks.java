package cn.contribution.stock;

import cn.contribution.account.AccountService;
import cn.contribution.database.DatabaseService;

import java.util.List;
import java.util.UUID;

/** Exercises the same queue in the embedded and isolated MySQL integration suites. */
final class StockNoticeChecks {
    static void verify(DatabaseService db) {
        var player = UUID.randomUUID();
        var switching = UUID.randomUUID();
        var both = List.of(player, switching);
        db.transaction(
                        c -> {
                            try (var q =
                                    c.prepareStatement(
                                            "INSERT INTO stock_notice (player_uuid, stock_id,"
                                                    + " game_day, kind, message) VALUES (?, ?, 1,"
                                                    + " 'WATCH_UP', ?)")) {
                                for (int i = 0; i < 103; i++) {
                                    q.setBytes(
                                            1,
                                            AccountService.uuidBytes(i == 0 ? switching : player));
                                    q.setLong(2, i);
                                    q.setString(3, "price " + i);
                                    q.addBatch();
                                }
                                q.executeBatch();
                            }
                            return null;
                        })
                .join();

        var first = db.transaction(c -> StockNotices.pending(c, both)).join();
        require(
                first.size() == 100 && first.getFirst().player().equals(switching),
                "bounded sorted read");
        db.transaction(
                        c -> {
                            try (var q =
                                    c.prepareStatement(
                                            "UPDATE stock_notice SET message='updated' WHERE"
                                                    + " player_uuid=? AND stock_id=1")) {
                                q.setBytes(1, AccountService.uuidBytes(player));
                                require(q.executeUpdate() == 1, "replace while in flight");
                            }
                            return null;
                        })
                .join();

        StockNotices.dispatch(db, first, n -> n.player().equals(player)).join();
        var rest = db.transaction(c -> StockNotices.pending(c, both)).join();
        require(rest.size() == 5, "skipped, replaced and unpolled messages survive");
        require(
                rest.getFirst().player().equals(switching),
                "switching player must still receive notice");
        require(
                rest.get(1).message().equals("updated"),
                "old acknowledgement cannot consume a new alert");
        StockNotices.dispatch(db, rest, n -> false).join();
        require(
                db.transaction(c -> StockNotices.pending(c, both)).join().equals(rest),
                "offline retry");
        StockNotices.dispatch(db, rest, n -> true).join();
        require(
                db.transaction(c -> StockNotices.pending(c, both)).join().isEmpty(),
                "no replay after ack");
        db.transaction(
                        c -> {
                            try (var q =
                                    c.prepareStatement(
                                            "DELETE FROM stock_notice WHERE player_uuid IN"
                                                    + " (?,?)")) {
                                q.setBytes(1, AccountService.uuidBytes(player));
                                q.setBytes(2, AccountService.uuidBytes(switching));
                                require(q.executeUpdate() == 103, "test rows only");
                            }
                            return null;
                        })
                .join();
        System.out.println(
                "STOCK_NOTICES_PASS: 103 notices, handoff, replacement, acknowledgement");
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
