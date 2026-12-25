package cn.contribution.auction;

import static cn.contribution.account.AccountService.bytesUuid;
import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.shop.Cosmetic;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

/** Stable per-period lot snapshots. Shop edits affect future auctions only. */
final class AuctionCatalog {
    static final int SLOTS = 6;
    static final long PERIOD = 3L * 86_400;

    private AuctionCatalog() {}

    record Entry(
            long id,
            String key,
            String name,
            int start,
            int price,
            UUID leader,
            String leaderName,
            UUID request) {
        long minimum() {
            return price == 0 ? start : (price * 101L + 99) / 100;
        }

        boolean mine(UUID player) {
            return player.equals(leader);
        }
    }

    record Product(String key, String name, int price) {
        String category() {
            return Cosmetic.catalog().get(key).category();
        }

        int start() {
            return (int) ((price + 1L) / 2);
        }
    }

    private static final class Bucket {
        final List<Product> items = new ArrayList<>();
        int weight, used;
    }

    // Only run when opening a new period. One circle entry per product keeps long-run exposure
    // equal.
    static List<Product> arrange(List<Product> input) {
        var ordered = new ArrayList<>(input);
        ordered.sort(
                Comparator.comparingInt((Product p) -> p.key().hashCode())
                        .thenComparing(Product::key));
        var buckets = new LinkedHashMap<String, Bucket>();
        for (var product : ordered)
            buckets.computeIfAbsent(product.category(), k -> new Bucket()).items.add(product);
        int n = ordered.size();
        var ring = new ArrayList<Product>(n);
        for (int i = 0; i < n; i++) {
            Bucket best = null;
            for (var bucket : buckets.values()) {
                bucket.weight += bucket.items.size();
                if (best == null || bucket.weight > best.weight) best = bucket;
            }
            best.weight -= n;
            ring.add(best.items.get(best.used++));
        }
        // Only same-category swaps. Windows containing both ends cannot change their price mix.
        if (n > SLOTS)
            for (int i = 0; i < n; i++)
                for (int j = i + 1; j < n; j++) {
                    Product a = ring.get(i), b = ring.get(j);
                    if (!a.category().equals(b.category()) || tier(a) == tier(b)) continue;
                    int cost = missingAround(ring, i) + missingAround(ring, j);
                    java.util.Collections.swap(ring, i, j);
                    if (missingAround(ring, i) + missingAround(ring, j) >= cost)
                        java.util.Collections.swap(ring, i, j);
                }
        return ring;
    }

    private static int tier(Product p) {
        return p.start() <= 35 ? 1 : p.start() >= 105 ? 2 : 0;
    }

    private static int missingAround(List<Product> ring, int index) {
        int missing = 0;
        for (int start = index - SLOTS + 1; start <= index; start++) {
            int mask = 0;
            for (int pos = start; pos < start + SLOTS; pos++)
                mask |= tier(ring.get(Math.floorMod(pos, ring.size())));
            missing += 2 - Integer.bitCount(mask);
        }
        return missing;
    }

    static void open(Connection c, long period) throws SQLException {
        var pool = new ArrayList<Product>();
        try (var q =
                        c.prepareStatement(
                                "SELECT cosmetic_key,name,price FROM shop_offer WHERE listed=TRUE"
                                        + " AND cosmetic_key IS NOT NULL");
                var r = q.executeQuery()) {
            while (r.next()) {
                String key = r.getString(1);
                if (Cosmetic.catalog().containsKey(key))
                    pool.add(new Product(key, r.getString(2), r.getInt(3)));
            }
        }
        pool = new ArrayList<>(arrange(pool));
        try (var q =
                c.prepareStatement(
                        "INSERT INTO"
                            + " auction_lot(lot_id,period_no,cosmetic_key,item_name,start_price)"
                            + " VALUES(?,?,?,?,?)")) {
            for (int i = 0; i < Math.min(pool.size(), SLOTS); i++) {
                long index = period * SLOTS + i;
                Product p = pool.get(Math.floorMod(index, pool.size()));
                q.setLong(1, index + 1);
                q.setLong(2, period);
                q.setString(3, p.key());
                q.setString(4, p.name());
                q.setInt(5, p.start());
                q.addBatch();
            }
            if (!pool.isEmpty()) q.executeBatch();
        }
        try (var q =
                c.prepareStatement("UPDATE auction_state SET period_no=? WHERE singleton_id=1")) {
            q.setLong(1, period);
            q.executeUpdate();
        }
    }

    static List<Entry> current(Connection c, long period) throws SQLException {
        var entries = new ArrayList<Entry>();
        try (var q =
                c.prepareStatement(
                        "SELECT * FROM auction_lot WHERE period_no=? AND phase='OPEN' ORDER BY"
                                + " lot_id")) {
            q.setLong(1, period);
            try (var r = q.executeQuery()) {
                while (r.next()) entries.add(entry(r));
            }
        }
        return entries;
    }

    static Entry find(Connection c, long id) throws SQLException {
        try (var q =
                c.prepareStatement("SELECT * FROM auction_lot WHERE lot_id=? AND phase='OPEN'")) {
            q.setLong(1, id);
            try (var r = q.executeQuery()) {
                return r.next() ? entry(r) : null;
            }
        }
    }

    private static Entry entry(ResultSet r) throws SQLException {
        boolean empty = r.getInt("price") == 0;
        return new Entry(
                r.getLong("lot_id"),
                r.getString("cosmetic_key"),
                r.getString("item_name"),
                r.getInt("start_price"),
                r.getInt("price"),
                empty ? null : bytesUuid(r.getBytes("leader_uuid")),
                empty ? "" : r.getString("leader_name"),
                empty ? null : bytesUuid(r.getBytes("leader_request")));
    }

    static boolean owned(Connection c, UUID player, String key) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT 1 FROM player_cosmetic WHERE player_uuid=? AND cosmetic_key=?")) {
            q.setBytes(1, uuidBytes(player));
            q.setString(2, key);
            try (var r = q.executeQuery()) {
                return r.next();
            }
        }
    }

    static List<AuctionService.Lot> lots(Connection c, UUID player, long period)
            throws SQLException {
        var lots = new ArrayList<AuctionService.Lot>();
        try (var q =
                c.prepareStatement(
                        "SELECT a.*,p.receipt_id,s.offer_id AS shop_id,s.price AS shop_price FROM"
                            + " auction_lot a LEFT JOIN player_cosmetic p ON p.player_uuid=? AND"
                            + " p.cosmetic_key=a.cosmetic_key LEFT JOIN shop_offer s ON"
                            + " s.cosmetic_key=a.cosmetic_key AND s.listed=TRUE WHERE a.period_no=?"
                            + " AND a.phase='OPEN' ORDER BY a.lot_id")) {
            q.setBytes(1, uuidBytes(player));
            q.setLong(2, period);
            try (var r = q.executeQuery()) {
                while (r.next()) {
                    Entry e = entry(r);
                    lots.add(
                            new AuctionService.Lot(
                                    e.id(),
                                    e.key(),
                                    e.name(),
                                    e.start(),
                                    e.price(),
                                    e.minimum(),
                                    e.leaderName(),
                                    e.mine(player),
                                    r.getBytes("receipt_id") != null,
                                    r.getLong("shop_id"),
                                    r.getInt("shop_price")));
                }
            }
        }
        return List.copyOf(lots);
    }

    static List<String> history(Connection c, UUID player) throws SQLException {
        var rows = new ArrayList<String>();
        try (var q =
                c.prepareStatement(
                        "SELECT"
                            + " a.item_name,b.amount,b.refund_due,a.phase,b.request_id=a.leader_request"
                            + " FROM auction_bid b JOIN auction_lot a ON a.lot_id=b.lot_id WHERE"
                            + " b.player_uuid=? ORDER BY b.bid_no DESC LIMIT 6")) {
            q.setBytes(1, uuidBytes(player));
            try (var r = q.executeQuery()) {
                while (r.next()) {
                    String status;
                    if (r.getInt(3) > 0) status = "待退 " + r.getInt(3) + " 点";
                    else if (!r.getBoolean(5)) status = "已有更高出价";
                    else
                        status =
                                switch (r.getString(4)) {
                                    case "WON" -> "已中标解锁";
                                    case "REFUNDED" -> "未发放，已退款";
                                    default -> "领先，已托管";
                                };
                    rows.add(r.getString(1) + " · " + r.getInt(2) + " 点 · " + status);
                }
            }
        }
        return List.copyOf(rows);
    }
}
