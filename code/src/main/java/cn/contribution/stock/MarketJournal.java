package cn.contribution.stock;

import java.sql.*;
import java.util.*;

/** These hooks run under the existing market lock. They never change quotes, money or shares. */
final class MarketJournal {
    private MarketJournal() {}

    static long monday(long hour) {
        return hour - Math.floorMod(hour - 96, 168);
    }

    static void start(Connection c, long hour) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "INSERT INTO market_report_clock(singleton_id,since_hour) VALUES(1,?) ON"
                                + " DUPLICATE KEY UPDATE singleton_id=1")) {
            q.setLong(1, hour);
            q.executeUpdate();
        }
    }

    record Day(String key, long day) {}

    static void writeWork(Connection c, Map<Day, Long> work) throws SQLException {
        if (work.isEmpty()) return;
        try (var q =
                c.prepareStatement(
                        "INSERT INTO market_work_day(company_key,quote_day,units) VALUES(?,?,?) ON"
                                + " DUPLICATE KEY UPDATE units=units+VALUES(units)")) {
            for (var row : work.entrySet()) {
                q.setString(1, row.getKey().key());
                q.setLong(2, row.getKey().day());
                q.setLong(3, row.getValue());
                q.addBatch();
            }
            q.executeBatch();
        }
    }

    static void payout(Connection c, long id, long boundary, int available, int distributed)
            throws SQLException {
        try (var q =
                c.prepareStatement(
                        "INSERT INTO market_payout(stock_id,week_end,budget,distributed)"
                                + " VALUES(?,?,?,?)")) {
            q.setLong(1, id);
            q.setLong(2, boundary);
            q.setInt(3, available);
            q.setInt(4, distributed);
            q.executeUpdate();
        }
    }

    static void award(Connection c, long previous, long hour) throws SQLException {
        long boundary = monday(previous) + 168;
        // On a gap of two weeks there could be no sales during the second week.
        try (var q =
                c.prepareStatement(
                        "INSERT INTO market_badge(player_uuid,stock_id,granted_hour) SELECT"
                            + " p.player_uuid,p.stock_id,CASE WHEN p.eligible>0 THEN ? ELSE ? END"
                            + " FROM stock_position p JOIN stock_company s ON p.stock_id=s.stock_id"
                            + " WHERE s.company_key NOT LIKE 'p-%' AND p.quantity>0 AND"
                            + " (p.eligible>0 OR ?=1) ON DUPLICATE KEY UPDATE"
                            + " granted_hour=LEAST(granted_hour,VALUES(granted_hour))")) {
            q.setLong(1, boundary);
            q.setLong(2, boundary + 168);
            q.setInt(3, hour >= boundary + 168 ? 1 : 0);
            q.executeUpdate();
        }
    }

    static void settle(Connection c, long week, long stock, int price) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "UPDATE market_contest SET close_price=? WHERE week_start=? AND stock_id=?"
                                + " AND close_price IS NULL")) {
            q.setInt(1, price);
            q.setLong(2, week);
            q.setLong(3, stock);
            q.executeUpdate();
        }
    }

    private record Trigger(
            byte[] player,
            long id,
            int direction,
            String name,
            int price,
            int target,
            boolean closed) {}

    /**
     * Evaluate once per published price change. Delisted project alerts expire with their issue.
     */
    static void alerts(Connection c, long hour, long stock) throws SQLException {
        var alerts = new ArrayList<Trigger>();
        String sql =
                "SELECT"
                    + " w.player_uuid,w.stock_id,w.direction,l.item_name,l.price,w.target_price,l.status"
                    + " FROM market_watch w JOIN stock_listing l ON l.stock_id=w.stock_id WHERE"
                    + " w.direction IN (-1,1)"
                        + (stock > 0 ? " AND w.stock_id=?" : "")
                        + " AND (l.status='DELISTED' OR (w.direction=1 AND l.price>=w.target_price)"
                        + " OR (w.direction=-1 AND l.price<=w.target_price))";
        try (var q = c.prepareStatement(sql)) {
            if (stock > 0) q.setLong(1, stock);
            try (var r = q.executeQuery()) {
                while (r.next())
                    alerts.add(
                            new Trigger(
                                    r.getBytes(1),
                                    r.getLong(2),
                                    r.getInt(3),
                                    r.getString(4),
                                    r.getInt(5),
                                    r.getInt(6),
                                    "DELISTED".equals(r.getString(7))));
            }
        }
        if (alerts.isEmpty()) return;
        try (var notice =
                        c.prepareStatement(
                                "INSERT INTO"
                                    + " stock_notice(player_uuid,stock_id,game_day,kind,message,delivered_at)"
                                    + " VALUES(?,?,?,?,?,NULL) ON DUPLICATE KEY UPDATE"
                                    + " message=VALUES(message),delivered_at=NULL");
                var reset =
                        c.prepareStatement(
                                "UPDATE market_watch SET direction=0,triggered_at=? WHERE"
                                        + " player_uuid=? AND stock_id=?")) {
            for (var a : alerts) {
                String text =
                        a.closed()
                                ? a.name() + " 已退市，该期价格提醒已停止"
                                : a.name()
                                        + " · 报价 "
                                        + a.price()
                                        + " 点，已"
                                        + (a.direction() > 0 ? "达到上限 " : "触及下限 ")
                                        + a.target()
                                        + " 点。/stock watch";
                cn.contribution.mail.PostOffice.send(
                        c,
                        cn.contribution.account.AccountService.bytesUuid(a.player()),
                        "stock:watch:" + java.util.UUID.randomUUID(),
                        "stock",
                        "自选股提醒",
                        text,
                        "stock watch");
                notice.setBytes(1, a.player());
                notice.setLong(2, a.id());
                notice.setLong(3, hour);
                notice.setString(4, a.direction() > 0 ? "WATCH_UP" : "WATCH_DOWN");
                notice.setString(5, text);
                notice.addBatch();
                reset.setLong(1, hour);
                reset.setBytes(2, a.player());
                reset.setLong(3, a.id());
                reset.addBatch();
            }
            notice.executeBatch();
            reset.executeBatch();
        }
    }
}
