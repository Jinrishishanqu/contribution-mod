package cn.contribution.shop;

import cn.contribution.account.AccountService;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;

/** Both clients confirm a short-lived, server-issued quote using only its order ID. */
public record ShopReview(
        UUID order, ShopOffer offer, int quantity, int balance, boolean changed, String error) {
    public long total() {
        return (long) quantity * offer.price();
    }

    public long items() {
        return (long) quantity * offer.itemCount();
    }

    public long remaining() {
        return balance - total();
    }

    public boolean valid() {
        return order != null && error.isEmpty();
    }

    static ShopReview prepare(Connection db, UUID player, long offerId, int quantity, Long revision)
            throws SQLException {
        if (quantity < 1 || quantity > 64) return null;
        ShopOffer offer = ShopCatalog.find(db, Long.toString(offerId), false);
        if (offer == null || !offer.listed()) return null;
        int balance;
        try (var stmt =
                db.prepareStatement(
                        "SELECT balance FROM contribution_account WHERE player_uuid=?")) {
            stmt.setBytes(1, AccountService.uuidBytes(player));
            try (var row = stmt.executeQuery()) {
                if (!row.next()) return null;
                balance = row.getInt(1);
            }
        }
        long cost = (long) offer.price() * quantity;
        String error = "";
        if (offer.cosmeticKey() != null && quantity != 1) error = "永久外观只能购买一份";
        else if (offer.cosmeticKey() != null && offer.cosmetic() == null) error = "当前版本不支持该外观";
        else if (offer.cosmeticKey() != null
                && ShopService.owned(db, player, offer.cosmeticKey()) != null)
            error = "已拥有该外观，无需重复购买";
        else if ((long) offer.itemCount() * quantity > 2304 || cost > Integer.MAX_VALUE)
            error = "超出单笔上限，请减少份数";
        else if (cost > balance) error = "还差 " + (cost - balance) + " 点";
        boolean changed = revision != null && revision != offer.revision();
        if (!error.isEmpty()) return new ShopReview(null, offer, quantity, balance, changed, error);
        UUID order = UUID.randomUUID();
        // No periodic server task or per-tick polling. Only a bounded expiry batch per new review.
        try (var stale =
                        db.prepareStatement(
                                "SELECT order_id FROM shop_review WHERE"
                                    + " expires_at<CURRENT_TIMESTAMP(6) ORDER BY expires_at LIMIT"
                                    + " 32");
                var rows = stale.executeQuery();
                var clean = db.prepareStatement("DELETE FROM shop_review WHERE order_id=?")) {
            boolean any = false;
            while (rows.next()) {
                any = true;
                clean.setBytes(1, rows.getBytes(1));
                clean.addBatch();
            }
            if (any) clean.executeBatch();
        }
        try (var insert =
                db.prepareStatement(
                        """
                        INSERT INTO shop_review(order_id,player_uuid,offer_id,quantity,unit_price,revision,expires_at)
                        VALUES(?,?,?,?,?,?,TIMESTAMPADD(MINUTE,15,CURRENT_TIMESTAMP(6)))
                        """)) {
            insert.setBytes(1, AccountService.uuidBytes(order));
            insert.setBytes(2, AccountService.uuidBytes(player));
            insert.setLong(3, offer.id());
            insert.setInt(4, quantity);
            insert.setInt(5, offer.price());
            insert.setLong(6, offer.revision());
            insert.executeUpdate();
        }
        return new ShopReview(order, offer, quantity, balance, changed, "");
    }

    record Terms(
            UUID player, long offer, int quantity, int price, long revision, boolean expired) {}

    static Terms lock(Connection db, UUID order) throws SQLException {
        try (var stmt =
                db.prepareStatement(
                        """
                        SELECT player_uuid,offer_id,quantity,unit_price,revision,expires_at<=CURRENT_TIMESTAMP(6)
                        FROM shop_review WHERE order_id=? FOR UPDATE
                        """)) {
            stmt.setBytes(1, AccountService.uuidBytes(order));
            try (var row = stmt.executeQuery()) {
                return row.next()
                        ? new Terms(
                                AccountService.bytesUuid(row.getBytes(1)),
                                row.getLong(2),
                                row.getInt(3),
                                row.getInt(4),
                                row.getLong(5),
                                row.getBoolean(6))
                        : null;
            }
        }
    }

    static String status(Connection db, UUID player, UUID order) throws SQLException {
        try (var stmt =
                db.prepareStatement(
                        """
                        SELECT o.offer_id,o.quantity,o.total_price,d.item_count,d.delivered_count,
                               d.status,d.handoff_token,d.lease_until<CURRENT_TIMESTAMP(6)
                        FROM shop_order o LEFT JOIN reward_delivery d ON d.delivery_id=o.delivery_id
                        WHERE o.order_id=? AND o.player_uuid=?
                        """)) {
            stmt.setBytes(1, AccountService.uuidBytes(order));
            stmt.setBytes(2, AccountService.uuidBytes(player));
            try (var row = stmt.executeQuery()) {
                if (!row.next()) return "尚未查到已成交订单，请稍后再查。结果未明时请勿另下新单。";
                String detail =
                        "商品 #"
                                + row.getString(1)
                                + " × "
                                + row.getInt(2)
                                + "，已支付 "
                                + row.getInt(3)
                                + " 点。";
                if (row.getString(6) == null) return detail + "无实物待领，请在商店查看已解锁外观。";
                int remaining = row.getInt(4) - row.getInt(5);
                if (remaining == 0) return detail + "实物已全部领取。";
                if (row.getBytes(7) != null && row.getBoolean(8))
                    return detail
                            + "交付结果待核实，请联系管理员核查交接号 "
                            + AccountService.bytesUuid(row.getBytes(7));
                return detail
                        + "本笔已领取 "
                        + row.getInt(5)
                        + " 件，剩余 "
                        + remaining
                        + " 件（含发放中）。使用 /shop claim 领取。";
            }
        }
    }
}
