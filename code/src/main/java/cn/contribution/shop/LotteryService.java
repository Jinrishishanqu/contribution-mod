package cn.contribution.shop;

import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.account.EconomyLedger;
import cn.contribution.auction.AuctionService;
import cn.contribution.database.DatabaseService;
import cn.contribution.items.FunItems;

import com.google.gson.Gson;

import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** A disabled-by-default pool. Never accept prices, prize keys or probabilities from a client. */
public final class LotteryService {
    public record Pool(int price, Map<String, Integer> weights) {}

    public record Prize(String key, String name, int weight) {}

    public record Offer(int price, List<Prize> prizes) {
        public int total() {
            return prizes.stream().mapToInt(Prize::weight).sum();
        }

        Prize select(int ticket) {
            if (ticket < 0) throw new IllegalArgumentException("negative ticket");
            for (var prize : prizes) {
                if (ticket < prize.weight()) return prize;
                ticket -= prize.weight();
            }
            throw new IllegalArgumentException("ticket beyond pool");
        }
    }

    public record Board(int balance, Offer offer, List<String> recent) {}

    private static final Gson GSON = new Gson();
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Pool CLOSED = new Pool(0, Map.of());
    private final DatabaseService database;
    private final String serverId;

    public LotteryService(DatabaseService database, String serverId) {
        this.database = database;
        this.serverId = serverId;
    }

    private static FunItems.Entry item(String key) {
        for (var v : FunItems.catalog()) if (("fun:" + v.key()).equals(key)) return v;
        return null;
    }

    static boolean valid(Pool p) {
        if (p == null
                || p.weights() == null
                || p.price() < 1
                || p.weights().isEmpty()
                || p.weights().size() > 12) return false;
        for (var e : p.weights().entrySet()) {
            String k = e.getKey();
            if (k == null
                    || !Cosmetic.catalog().containsKey(k) && item(k) == null
                    || e.getValue() == null
                    || e.getValue() < 1
                    || e.getValue() > 1_000_000) return false;
        }
        return true;
    }

    public static void publish(Connection c, Pool pool) throws SQLException {
        boolean enabled = valid(pool);
        if (!enabled && !CLOSED.equals(pool))
            org.slf4j.LoggerFactory.getLogger(LotteryService.class)
                    .warn("Invalid lottery configuration. Draws disabled.");
        try (var q =
                c.prepareStatement(
                        "UPDATE lottery_settings SET pool_json=? WHERE singleton_id=1")) {
            q.setString(1, GSON.toJson(enabled ? pool : CLOSED));
            q.executeUpdate();
        }
    }

    private static Offer offer(Connection c, UUID player, boolean lock) throws SQLException {
        Pool pool;
        try (var q =
                        c.prepareStatement(
                                "SELECT pool_json FROM lottery_settings WHERE singleton_id=1"
                                        + (lock ? " FOR UPDATE" : ""));
                var r = q.executeQuery()) {
            if (!r.next()) throw new SQLException("Missing pool");
            pool = GSON.fromJson(r.getString(1), Pool.class);
        }
        if (!valid(pool)) return new Offer(0, List.of());
        var prizes = new ArrayList<Prize>();
        for (var e : new TreeMap<>(pool.weights()).entrySet()) {
            String key = e.getKey();
            var cosmetic = Cosmetic.catalog().get(key);
            if (cosmetic != null
                    && (ShopService.owned(c, player, key) != null
                            || AuctionService.leading(c, player, key))) continue;
            prizes.add(
                    new Prize(
                            key,
                            cosmetic != null ? cosmetic.name() : item(key).name(),
                            e.getValue()));
        }
        return new Offer(pool.price(), List.copyOf(prizes));
    }

    private static int balance(Connection c, UUID player, boolean lock) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT balance FROM contribution_account WHERE player_uuid=?"
                                + (lock ? " FOR UPDATE" : ""))) {
            q.setBytes(1, uuidBytes(player));
            try (var r = q.executeQuery()) {
                if (!r.next()) throw new SQLException("Missing account");
                return r.getInt(1);
            }
        }
    }

    public CompletableFuture<Board> board(UUID player) {
        return database.transaction(
                c -> {
                    var recent = new ArrayList<String>();
                    try (var q =
                            c.prepareStatement(
                                    "SELECT prize_name,price FROM lottery_receipt WHERE"
                                            + " player_uuid=? ORDER BY issued_at DESC LIMIT 5")) {
                        q.setBytes(1, uuidBytes(player));
                        try (var r = q.executeQuery()) {
                            while (r.next())
                                recent.add(r.getString(1) + " · " + r.getInt(2) + " 点");
                        }
                    }
                    return new Board(
                            balance(c, player, false),
                            offer(c, player, false),
                            List.copyOf(recent));
                });
    }

    public CompletableFuture<String> draw(UUID player, Offer expected, UUID request) {
        Objects.requireNonNull(request);
        return database.transaction(
                c -> {
                    AuctionService.lock(c);
                    int cash = balance(c, player, true);
                    try (var q =
                            c.prepareStatement(
                                    "SELECT player_uuid,prize_name FROM lottery_receipt WHERE"
                                            + " request_id=?")) {
                        q.setBytes(1, uuidBytes(request));
                        try (var r = q.executeQuery()) {
                            if (r.next())
                                return Arrays.equals(r.getBytes(1), uuidBytes(player))
                                        ? "已获得 " + r.getString(2) + "，没有重复扣款"
                                        : "抽奖凭据无效";
                        }
                    }
                    Offer current = offer(c, player, true);
                    if (current.prizes().isEmpty()) return "当前没有可抽奖励，未扣款";
                    if (!current.equals(expected)) return "奖池、概率或价格已变动，请重新核对。未扣款";
                    if (cash < current.price()) return "余额不足，未扣款";
                    var prize = current.select(RANDOM.nextInt(current.total()));
                    var paid =
                            EconomyLedger.change(
                                    c,
                                    player,
                                    -current.price(),
                                    false,
                                    "LOTTERY_DRAW",
                                    "contribution:lottery",
                                    "商店抽奖",
                                    serverId,
                                    request);
                    if (!paid.success()) return paid.message();
                    if (paid.message().contains("重复")) return "请求已使用，请核对流水";
                    var physical = item(prize.key());
                    if (physical == null) {
                        try (var q =
                                c.prepareStatement(
                                        "INSERT INTO"
                                            + " player_cosmetic(player_uuid,cosmetic_key,receipt_id,unlocked_at)"
                                            + " VALUES(?,?,?,CURRENT_TIMESTAMP(6))")) {
                            q.setBytes(1, uuidBytes(player));
                            q.setString(2, prize.key());
                            q.setBytes(3, uuidBytes(request));
                            q.executeUpdate();
                        }
                    } else {
                        try (var q =
                                c.prepareStatement(
                                        "INSERT INTO"
                                            + " reward_delivery(delivery_id,player_uuid,item_id,item_count,source,item_spec,status,created_at)"
                                            + " VALUES(?,?,?,1,'contribution:lottery',?,'PENDING',CURRENT_TIMESTAMP(6))")) {
                            q.setBytes(1, uuidBytes(request));
                            q.setBytes(2, uuidBytes(player));
                            q.setString(3, physical.itemId());
                            q.setString(4, physical.spec());
                            q.executeUpdate();
                        }
                    }
                    try (var q =
                            c.prepareStatement(
                                    "INSERT INTO"
                                        + " lottery_receipt(request_id,player_uuid,prize_key,prize_name,price,weight,total_weight,issued_at)"
                                        + " VALUES(?,?,?,?,?,?,?,CURRENT_TIMESTAMP(6))")) {
                        q.setBytes(1, uuidBytes(request));
                        q.setBytes(2, uuidBytes(player));
                        q.setString(3, prize.key());
                        q.setString(4, prize.name());
                        q.setInt(5, current.price());
                        q.setInt(6, prize.weight());
                        q.setInt(7, current.total());
                        q.executeUpdate();
                    }
                    return "获得 "
                            + prize.name()
                            + " · 花费 "
                            + current.price()
                            + " 点"
                            + (physical == null ? "，外观已解锁" : "，已进入待发队列，请用 /shop claim 领取");
                });
    }
}
