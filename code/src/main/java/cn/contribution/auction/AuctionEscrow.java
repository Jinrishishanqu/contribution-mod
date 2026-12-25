package cn.contribution.auction;

import static cn.contribution.account.AccountService.bytesUuid;
import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.account.EconomyLedger;
import cn.contribution.auction.AuctionCatalog.Entry;
import cn.contribution.shop.Cosmetic;
import cn.contribution.telemetry.Telemetry;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.UUID;

/** All calls run within the transaction that owns the auction_state row. */
final class AuctionEscrow {
    private AuctionEscrow() {}

    private static UUID token(UUID request, String purpose) {
        return UUID.nameUUIDFromBytes(
                ("contribution:auction:" + request + ":" + purpose)
                        .getBytes(StandardCharsets.UTF_8));
    }

    private static void transfer(Connection c, UUID player, int delta, UUID id, String server)
            throws SQLException {
        boolean refund = delta > 0;
        var result =
                EconomyLedger.change(
                        c,
                        player,
                        delta,
                        false,
                        refund ? "AUCTION_REFUND" : "AUCTION_BID",
                        "contribution:auction",
                        refund ? "拍卖退还托管" : "拍卖出价托管",
                        server,
                        id);
        // Replay is handled by the durable bid receipt, even after the ledger is archived.
        if (!result.success() || "重复请求".equals(result.message()))
            throw new SQLException("Auction transfer failed: " + result.message());
    }

    record Account(String name, int balance) {}

    static Account account(Connection c, UUID player, boolean lock) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT player_name,balance FROM contribution_account"
                                + " WHERE player_uuid=?"
                                + (lock ? " FOR UPDATE" : ""))) {
            q.setBytes(1, uuidBytes(player));
            try (var r = q.executeQuery()) {
                return r.next() ? new Account(r.getString(1), r.getInt(2)) : null;
            }
        }
    }

    static String replay(Connection c, UUID player, long lot, int amount, UUID request)
            throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT lot_id,player_uuid,amount FROM auction_bid WHERE request_id=?")) {
            q.setBytes(1, uuidBytes(request));
            try (var r = q.executeQuery()) {
                if (!r.next()) return null;
                return lot == r.getLong(1)
                                && player.equals(bytesUuid(r.getBytes(2)))
                                && amount == r.getInt(3)
                        ? "这笔出价已提交，请刷新查看最新结果"
                        : "出价凭据已用于其他请求";
            }
        }
    }

    static String place(
            Connection c,
            Entry lot,
            UUID player,
            Account bidder,
            int amount,
            UUID request,
            long now,
            String server)
            throws SQLException {
        int debit = amount - (lot.mine(player) ? lot.price() : 0);
        if (bidder.balance() < debit) return "余额不足，本次需要托管 " + debit + " 点";
        transfer(c, player, -debit, token(request, "bid"), server);
        try (var q =
                c.prepareStatement(
                        "INSERT INTO"
                            + " auction_bid(request_id,lot_id,player_uuid,amount,debited,bid_at)"
                            + " VALUES(?,?,?,?,?,?)")) {
            q.setBytes(1, uuidBytes(request));
            q.setLong(2, lot.id());
            q.setBytes(3, uuidBytes(player));
            q.setInt(4, amount);
            q.setInt(5, debit);
            q.setLong(6, now);
            q.executeUpdate();
        }
        if (lot.leader() != null && !lot.mine(player)) refund(c, lot, server, "outbid");
        try (var q =
                c.prepareStatement(
                        "UPDATE auction_lot SET"
                            + " price=?,leader_uuid=?,leader_name=?,leader_request=? WHERE lot_id=?"
                            + " AND phase='OPEN'")) {
            q.setInt(1, amount);
            q.setBytes(2, uuidBytes(player));
            q.setString(3, bidder.name());
            q.setBytes(4, uuidBytes(request));
            q.setLong(5, lot.id());
            if (q.executeUpdate() != 1) throw new SQLException("Missing auction lot");
        }
        event(player, "bid", lot.key(), amount);
        return "已出价 " + amount + " 点，本次托管 " + debit + " 点。被超越时自动退款。";
    }

    private static void refund(Connection c, Entry lot, String server, String action)
            throws SQLException {
        Account a = account(c, lot.leader(), true);
        if (a != null && a.balance() <= Integer.MAX_VALUE - lot.price()) {
            transfer(c, lot.leader(), lot.price(), token(lot.request(), "refund"), server);
        } else {
            try (var q =
                    c.prepareStatement(
                            "UPDATE auction_bid SET refund_due=amount WHERE request_id=? AND"
                                    + " refund_due=0")) {
                q.setBytes(1, uuidBytes(lot.request()));
                if (q.executeUpdate() != 1) throw new SQLException("Missing refund receipt");
            }
        }
        boolean paid = a != null && a.balance() <= Integer.MAX_VALUE - lot.price();
        cn.contribution.mail.PostOffice.send(
                c,
                lot.leader(),
                "auction:" + action + ":" + lot.request(),
                "auction",
                action.equals("outbid") ? "出价被超越" : "重复外观退款",
                "「"
                        + lot.name()
                        + "」的 "
                        + lot.price()
                        + " 点托管款"
                        + (paid ? "已退回账户。" : "因余额不足以容纳退款而暂存，可在拍卖页领取。"),
                "shop auction");
        event(lot.leader(), action, lot.key(), lot.price());
    }

    static long pending(Connection c, UUID player) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT COALESCE(SUM(refund_due),0) FROM auction_bid WHERE player_uuid=?"
                                + " AND refund_due>0")) {
            q.setBytes(1, uuidBytes(player));
            try (var r = q.executeQuery()) {
                r.next();
                return r.getLong(1);
            }
        }
    }

    private record Due(UUID request, int amount, String key) {}

    static String collect(Connection c, UUID player, String server) throws SQLException {
        Account a = account(c, player, true);
        if (a == null) return "账户不存在";
        int room = Integer.MAX_VALUE - a.balance();
        if (room == 0) return "余额已达上限，消费后再领取";
        var due = new ArrayList<Due>();
        try (var q =
                c.prepareStatement(
                        "SELECT b.request_id,b.refund_due,l.cosmetic_key FROM auction_bid b"
                                + " JOIN auction_lot l ON l.lot_id=b.lot_id WHERE b.player_uuid=?"
                                + " AND b.refund_due>0 ORDER BY b.refund_due,b.bid_no LIMIT 32")) {
            q.setBytes(1, uuidBytes(player));
            try (var r = q.executeQuery()) {
                while (r.next())
                    due.add(new Due(bytesUuid(r.getBytes(1)), r.getInt(2), r.getString(3)));
            }
        }
        if (due.isEmpty()) return "暂无待领取的拍卖退款";
        int paid = 0;
        try (var q =
                c.prepareStatement(
                        "UPDATE auction_bid SET refund_due=? WHERE request_id=? AND"
                                + " refund_due=?")) {
            for (var d : due) {
                int amount = Math.min(d.amount(), room - paid);
                if (amount == 0) break;
                transfer(c, player, amount, token(d.request(), "claim:" + d.amount()), server);
                q.setInt(1, d.amount() - amount);
                q.setBytes(2, uuidBytes(d.request()));
                q.setInt(3, d.amount());
                if (q.executeUpdate() != 1) throw new SQLException("Auction refund changed");
                paid += amount;
                cn.contribution.mail.PostOffice.send(
                        c,
                        player,
                        "auction:claim:" + d.request() + ":" + d.amount(),
                        "auction",
                        "拍卖退款到账",
                        "领回 " + amount + " 点此前暂存的退款。",
                        "shop auction");
                event(player, "claimed", d.key(), amount);
            }
        }
        return "已领取拍卖退款 " + paid + " 点，剩余待领 " + pending(c, player) + " 点";
    }

    static void close(Connection c, Entry lot, String server) throws SQLException {
        String phase;
        if (lot.leader() == null) {
            phase = "UNSOLD";
        } else if (!Cosmetic.catalog().containsKey(lot.key())
                || AuctionCatalog.owned(c, lot.leader(), lot.key())) {
            refund(c, lot, server, "duplicate");
            phase = "REFUNDED";
        } else {
            try (var q =
                    c.prepareStatement(
                            "INSERT INTO"
                                + " player_cosmetic(player_uuid,cosmetic_key,receipt_id,unlocked_at)"
                                + " VALUES(?,?,?,CURRENT_TIMESTAMP(6))")) {
                q.setBytes(1, uuidBytes(lot.leader()));
                q.setString(2, lot.key());
                q.setBytes(3, uuidBytes(token(lot.request(), "unlock")));
                q.executeUpdate();
            }
            cn.contribution.mail.PostOffice.send(
                    c,
                    lot.leader(),
                    "auction:won:" + lot.request(),
                    "auction",
                    "竞拍成功",
                    "你以 " + lot.price() + " 点拍得「" + lot.name() + "」，已自动解锁。",
                    "profile album");
            event(lot.leader(), "won", lot.key(), lot.price());
            phase = "WON";
        }
        try (var q =
                c.prepareStatement(
                        "UPDATE auction_lot SET phase=? WHERE lot_id=? AND phase='OPEN'")) {
            q.setString(1, phase);
            q.setLong(2, lot.id());
            if (q.executeUpdate() != 1) throw new SQLException("Auction already closed");
        }
    }

    private static void event(UUID player, String action, String key, int amount) {
        Telemetry.committed("auction", player, "action", action, "cosmetic", key, "amount", amount);
    }
}
