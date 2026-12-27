package cn.contribution.auction;

import static cn.contribution.account.AccountService.uuidBytes;
import static cn.contribution.auction.AuctionCatalog.PERIOD;
import static cn.contribution.auction.AuctionCatalog.SLOTS;

import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;
import cn.contribution.shop.CosmeticGrants;

import net.minecraft.server.MinecraftServer;

import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/** Shared UTC auctions. Only the main server advances the period. Every node may accept bids. */
public final class AuctionService {
    public record Board(
            int balance,
            long now,
            long endsAt,
            long pending,
            List<Lot> lots,
            List<String> history) {}

    public record Lot(
            long id,
            String key,
            String name,
            int start,
            int price,
            long minimum,
            String leader,
            boolean mine,
            boolean owned,
            long shopId,
            int shopPrice) {}

    @FunctionalInterface
    interface TimeSource {
        long now(Connection c) throws SQLException;
    }

    private final DatabaseService db;
    private final ServerConfig config;
    private final TimeSource clock;
    private final AtomicBoolean working = new AtomicBoolean();

    public AuctionService(DatabaseService db, ServerConfig config) {
        this(db, config, AuctionService::databaseTime);
    }

    AuctionService(DatabaseService db, ServerConfig config, TimeSource clock) {
        this.db = db;
        this.config = config;
        this.clock = clock;
    }

    private static long databaseTime(Connection c) throws SQLException {
        try (var q = c.prepareStatement("SELECT CURRENT_TIMESTAMP(6)");
                var r = q.executeQuery()) {
            r.next();
            return r.getTimestamp(1, Calendar.getInstance(TimeZone.getTimeZone("UTC")))
                    .toInstant()
                    .getEpochSecond();
        }
    }

    public CompletableFuture<Board> board(UUID player) {
        return db.transaction(
                c -> {
                    long now = clock.now(c);
                    long period = Math.floorDiv(now, PERIOD);
                    var account = AuctionEscrow.account(c, player, false);
                    return new Board(
                            account == null ? 0 : account.balance(),
                            now,
                            (period + 1) * PERIOD,
                            AuctionEscrow.pending(c, player),
                            AuctionCatalog.lots(c, player, period),
                            AuctionCatalog.history(c, player));
                });
    }

    public CompletableFuture<String> bid(UUID player, long lotId, int amount, UUID token) {
        return submitBid(player, lotId, amount, token, null);
    }

    /**
     * Confirmation screens bind both the total bid and the incremental debit seen by the player.
     */
    public CompletableFuture<String> bid(
            UUID player, long lotId, int amount, UUID token, int expectedDebit) {
        return submitBid(player, lotId, amount, token, expectedDebit);
    }

    private CompletableFuture<String> submitBid(
            UUID player, long lotId, int amount, UUID token, Integer expectedDebit) {
        if (lotId <= 0 || amount <= 0 || token == null)
            return CompletableFuture.completedFuture("出价或凭据无效");
        return db.transaction(
                c -> {
                    long period = lockPeriod(c);
                    String replay = AuctionEscrow.replay(c, player, lotId, amount, token);
                    if (replay != null) return replay;
                    if ((lotId - 1) / SLOTS != period) return "本期拍卖已结束，请刷新";
                    var lot = AuctionCatalog.find(c, lotId);
                    if (lot == null) return "拍品不存在或已结束";
                    if (lot.minimum() > Integer.MAX_VALUE) return "报价已达上限";
                    if (amount < lot.minimum()) return "报价已变化，最低需要 " + lot.minimum() + " 点";
                    if (expectedDebit != null
                            && expectedDebit != amount - (lot.mine(player) ? lot.price() : 0))
                        return "领先状态已变化，本次未扣款，请重新核对托管金额";
                    if (!cn.contribution.shop.Cosmetic.catalog().containsKey(lot.key()))
                        return "当前版本不支持该外观";
                    if (AuctionCatalog.owned(c, player, lot.key())) return "已拥有该外观，无需竞拍";
                    // Wait for both wallets before reading the cutoff, in the same order as UUID
                    // migration.
                    UUID previous = lot.leader();
                    if (previous != null && previous.compareTo(player) < 0)
                        AuctionEscrow.account(c, previous, true);
                    var bidder = AuctionEscrow.account(c, player, true);
                    if (bidder == null) return "账户不存在";
                    if (previous != null && previous.compareTo(player) > 0)
                        AuctionEscrow.account(c, previous, true);
                    long now = clock.now(c);
                    if (Math.floorDiv(now, PERIOD) != period) return "拍卖已截止，请等待主服结算";
                    return AuctionEscrow.place(
                            c, lot, player, bidder, amount, token, now, config.serverId);
                });
    }

    public CompletableFuture<String> collect(UUID player) {
        return db.transaction(
                c -> {
                    lock(c);
                    return AuctionEscrow.collect(c, player, config.serverId);
                });
    }

    /**
     * Acquire before any non-locking read or account lock in a purchase or identity transaction.
     */
    public static void lock(Connection c) throws SQLException {
        lockPeriod(c);
    }

    private static long lockPeriod(Connection c) throws SQLException {
        try (var q =
                        c.prepareStatement(
                                "SELECT period_no FROM auction_state WHERE singleton_id=1 FOR"
                                        + " UPDATE");
                var r = q.executeQuery()) {
            if (!r.next()) throw new SQLException("Missing auction state");
            return r.getLong(1);
        }
    }

    /** An expired lot remains reserved until its award or refund has committed. */
    public static boolean leading(Connection c, UUID player, String key) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT 1 FROM auction_lot WHERE leader_uuid=? AND phase='OPEN' AND"
                                + " cosmetic_key=?")) {
            q.setBytes(1, uuidBytes(player));
            q.setString(2, key);
            try (var r = q.executeQuery()) {
                return r.next();
            }
        }
    }

    public static boolean hasIdentity(Connection c, UUID player, boolean pendingOnly)
            throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT 1 FROM auction_bid WHERE player_uuid=?"
                                + (pendingOnly ? " AND refund_due>0" : "")
                                + " LIMIT 1")) {
            q.setBytes(1, uuidBytes(player));
            try (var r = q.executeQuery()) {
                if (r.next()) return true;
            }
        }
        try (var q =
                c.prepareStatement(
                        "SELECT 1 FROM auction_lot WHERE leader_uuid=?"
                                + (pendingOnly ? " AND phase='OPEN'" : "")
                                + " LIMIT 1")) {
            q.setBytes(1, uuidBytes(player));
            try (var r = q.executeQuery()) {
                return r.next();
            }
        }
    }

    /** Caller has locked the auction and both accounts and verified the destination is empty. */
    public static void moveIdentity(Connection c, UUID from, UUID to, String name)
            throws SQLException {
        try (var q =
                c.prepareStatement("UPDATE auction_bid SET player_uuid=? WHERE player_uuid=?")) {
            q.setBytes(1, uuidBytes(to));
            q.setBytes(2, uuidBytes(from));
            q.executeUpdate();
        }
        try (var q =
                c.prepareStatement(
                        "UPDATE auction_lot SET leader_uuid=?,leader_name=? WHERE leader_uuid=?")) {
            q.setBytes(1, uuidBytes(to));
            q.setString(2, name);
            q.setBytes(3, uuidBytes(from));
            q.executeUpdate();
        }
    }

    CompletableFuture<Void> maintain() {
        if (!config.mainServer) return CompletableFuture.completedFuture(null);
        return CosmeticGrants.transaction(
                db,
                (c, grants) -> {
                    long previous = lockPeriod(c);
                    long current = Math.floorDiv(clock.now(c), PERIOD);
                    if (current <= previous) return null;
                    if (previous < 0) {
                        // Startup can race the main server's initial catalog transaction.
                        try (var q =
                                        c.prepareStatement(
                                                "SELECT seeded FROM shop_catalog_state WHERE"
                                                        + " singleton_id=1");
                                var r = q.executeQuery()) {
                            if (!r.next() || !r.getBoolean(1)) return null;
                        }
                    } else {
                        for (var lot : AuctionCatalog.current(c, previous))
                            AuctionEscrow.close(c, lot, config.serverId, grants);
                    }
                    // No backdated lots for periods spent offline.
                    AuctionCatalog.open(c, current);
                    return null;
                });
    }

    public void tick(MinecraftServer server) {
        if (!config.mainServer
                || db.state() != DatabaseState.AVAILABLE
                || !working.compareAndSet(false, true)) return;
        maintain()
                .whenComplete(
                        (ignored, failure) -> {
                            working.set(false);
                            if (failure != null)
                                LoggerFactory.getLogger(AuctionService.class)
                                        .warn("Auction rollover deferred", failure);
                        });
    }
}
