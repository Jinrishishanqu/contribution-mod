package cn.contribution.stock;

import static cn.contribution.account.AccountService.bytesUuid;
import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.telemetry.Telemetry;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Final sale of a project. The caller holds the market and hour locks and marks the listing closed.
 */
final class ProjectRedemption {
    private ProjectRedemption() {}

    private record Holder(byte[] player, int shares) {}

    static void clear(Connection c, long stockId, long closeHour, int fair, int supply)
            throws SQLException {
        if (c.getAutoCommit() || closeHour < 0 || fair <= 0 || supply < 0)
            throw new SQLException("Invalid project settlement context");

        int issued, currentFair, price;
        boolean delisted;
        try (var q =
                c.prepareStatement(
                        "SELECT f.supply,f.fair,s.price,s.status FROM stock_company f JOIN"
                                + " stock_listing s ON s.stock_id=f.stock_id WHERE f.stock_id=? FOR"
                                + " UPDATE")) {
            q.setLong(1, stockId);
            try (var row = q.executeQuery()) {
                if (!row.next()) throw new SQLException("Missing project listing");
                issued = row.getInt(1);
                currentFair = row.getInt(2);
                price = row.getInt(3);
                delisted = "DELISTED".equals(row.getString(4));
            }
        }
        List<Holder> holders = new ArrayList<>();
        long shares = 0;
        try (var q =
                c.prepareStatement(
                        "SELECT player_uuid,quantity FROM stock_position WHERE stock_id=? AND"
                                + " quantity>0 ORDER BY player_uuid FOR UPDATE")) {
            q.setLong(1, stockId);
            try (var rows = q.executeQuery()) {
                while (rows.next()) {
                    int held = rows.getInt(2);
                    shares += held;
                    holders.add(new Holder(rows.getBytes(1), held));
                }
            }
        }
        if (issued != shares) throw new SQLException("Project supply does not match holdings");
        // A retry may still carry the old quote. Zero supply plus no open holdings is final.
        if (issued > 0) {
            if (delisted || issued != supply || currentFair != fair)
                throw new SQLException("Stale project settlement quote");
            distribute(c, stockId, closeHour, fair, price, issued, holders);
            try (var q =
                    c.prepareStatement(
                            "UPDATE stock_company SET supply=0 WHERE stock_id=? AND supply=?")) {
                q.setLong(1, stockId);
                q.setInt(2, issued);
                if (q.executeUpdate() != 1) throw new SQLException("Project supply changed");
            }
        }
        // Also discard zero-quantity lots left by voluntary sales.
        try (var q = c.prepareStatement("DELETE FROM stock_position WHERE stock_id=?")) {
            q.setLong(1, stockId);
            q.executeUpdate();
        }
    }

    private static void distribute(
            Connection c, long id, long hour, int fair, int price, int supply, List<Holder> holders)
            throws SQLException {
        long pool = CompanyPricing.gross(fair, supply, false, supply);
        try (var account =
                        c.prepareStatement(
                                "SELECT player_name,balance FROM contribution_account"
                                        + " WHERE player_uuid=? FOR UPDATE");
                var trade =
                        c.prepareStatement(
                                "INSERT INTO stock_trade (trade_id,idempotency_id,"
                                    + "request_hash,player_uuid,stock_id,game_day,side,quantity,price,gross,fee,account_delta,created_at)"
                                    + " VALUES"
                                    + " (?,?,?,?,?,?,'EXIT',?,?,?,?,?,CURRENT_TIMESTAMP(6))");
                var payment =
                        c.prepareStatement(
                                "UPDATE contribution_account SET balance=?,"
                                        + "updated_at=CURRENT_TIMESTAMP(6) WHERE player_uuid=?");
                var ledger =
                        c.prepareStatement(
                                "INSERT INTO contribution_transaction (transaction_id,"
                                    + "idempotency_id,request_hash,player_uuid,player_name,amount,income_delta,"
                                    + "balance_before,balance_after,type,source,reason,operator,server_id,created_at,note)"
                                    + " VALUES"
                                    + " (?,?,?,?,?,?,0,?,?,'REFUND','contribution:stock',?,'stock-market',"
                                    + "'stock-main',CURRENT_TIMESTAMP(6),NULL)");
                var refund =
                        c.prepareStatement(
                                "INSERT INTO stock_refund (player_uuid,stock_id,amount,claimed)"
                                        + " VALUES (?,?,?,0) ON DUPLICATE KEY UPDATE"
                                        + " amount=amount+VALUES(amount)");
                var notice =
                        c.prepareStatement(
                                "INSERT INTO stock_notice"
                                    + " (player_uuid,stock_id,game_day,kind,message,delivered_at)"
                                    + " VALUES (?,?,?,'PROJECT_EXIT',?,NULL)")) {
            for (var holder : holders) {
                // Each holder pays one sell fee on their own floored allocation.
                long gross = CompanyPricing.redemptionShare(pool, supply, holder.shares);
                long fee = StockTrading.fee(false, gross);
                long proceeds = gross - fee;
                if (proceeds < 0 || proceeds > Integer.MAX_VALUE)
                    throw new SQLException("Project proceeds exceed trade history range");

                String name;
                int before;
                account.setBytes(1, holder.player);
                try (var row = account.executeQuery()) {
                    if (!row.next()) throw new SQLException("Project holder has no account");
                    name = row.getString(1);
                    before = row.getInt(2);
                }
                int paid = (int) Math.min(proceeds, Integer.MAX_VALUE - (long) before);
                int pending = (int) proceeds - paid;
                UUID player = bytesUuid(holder.player);
                byte[] transaction = uuidBytes(UUID.randomUUID());
                byte[] request = uuidBytes(UUID.randomUUID());
                byte[] hash = fingerprint(request);

                // EXIT closes the entire cost basis exactly once, including proceeds still owed.
                // StockService excludes company refund rows when it reconstructs realized profit.
                trade.setBytes(1, transaction);
                trade.setBytes(2, request);
                trade.setBytes(3, hash);
                trade.setBytes(4, holder.player);
                trade.setLong(5, id);
                trade.setLong(6, hour);
                trade.setInt(7, holder.shares);
                trade.setInt(8, price);
                trade.setLong(9, gross);
                trade.setLong(10, fee);
                trade.setInt(11, (int) proceeds);
                trade.executeUpdate();
                if (paid != 0) {
                    payment.setInt(1, before + paid);
                    payment.setBytes(2, holder.player);
                    if (payment.executeUpdate() != 1)
                        throw new SQLException("Missing project payee");
                    ledger.setBytes(1, transaction);
                    ledger.setBytes(2, request);
                    ledger.setBytes(3, hash);
                    ledger.setBytes(4, holder.player);
                    ledger.setString(5, name);
                    ledger.setInt(6, paid);
                    ledger.setInt(7, before);
                    ledger.setInt(8, before + paid);
                    ledger.setString(9, "项目股 #" + id + " 到期清算");
                    ledger.executeUpdate();
                    if (Telemetry.enabled())
                        Telemetry.wallet(player, "REFUND", paid, 0, before + paid, "STOCK_REFUND");
                }
                if (pending != 0) {
                    refund.setBytes(1, holder.player);
                    refund.setLong(2, id);
                    refund.setInt(3, pending);
                    refund.executeUpdate();
                }
                notice.setBytes(1, holder.player);
                notice.setLong(2, id);
                notice.setLong(3, hour / 24);
                notice.setString(
                        4,
                        "[股票] 项目股 #"
                                + id
                                + " 已到期，自动清算 "
                                + holder.shares
                                + " 股，成交额 "
                                + gross
                                + " 点，手续费 "
                                + fee
                                + " 点，到账 "
                                + paid
                                + " 点。"
                                + (pending == 0 ? "" : "余款 " + pending + " 点可用 /stock claim 领取。"));
                notice.executeUpdate();
                var mailOwner = cn.contribution.account.AccountService.bytesUuid(holder.player);
                cn.contribution.mail.PostOffice.send(
                        c,
                        mailOwner,
                        "stock:exit:" + id + ":" + mailOwner,
                        "stock",
                        "项目股 #" + id + " 已清算",
                        "自动清算 "
                                + holder.shares
                                + " 股，成交额 "
                                + gross
                                + " 点，手续费 "
                                + fee
                                + " 点，到账 "
                                + paid
                                + " 点。"
                                + (pending == 0 ? "" : "余款 " + pending + " 点可用 /stock claim 领取。"),
                        "stock record");
                if (Telemetry.enabled())
                    Telemetry.committed(
                            "project_redemption",
                            player,
                            "stock_id",
                            id,
                            "epoch_hour",
                            hour,
                            "fair",
                            fair,
                            "supply",
                            supply,
                            "quantity",
                            holder.shares,
                            "gross",
                            gross,
                            "fee",
                            fee,
                            "paid",
                            paid,
                            "pending",
                            pending,
                            "balance",
                            before + paid);
            }
        }
    }

    private static byte[] fingerprint(byte[] request) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(request);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
