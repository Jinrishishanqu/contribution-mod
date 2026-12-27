package cn.contribution.auction;

import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.account.AccountIdentityService;
import cn.contribution.account.AccountService;
import cn.contribution.account.EconomyLedger;
import cn.contribution.api.AccountTarget;
import cn.contribution.auction.AuctionService.Lot;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;
import cn.contribution.reward.RewardConfigGuard;
import cn.contribution.shop.ShopOffer;
import cn.contribution.shop.ShopService;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Isolated real migrations, two logical nodes, concurrent shop orders and a full database reopen.
 */
public final class AuctionChecks {
    private static final long PERIOD = 3L * 86_400;
    private final AtomicLong now = new AtomicLong(6802 * PERIOD + 17);
    private final ServerConfig config = new ServerConfig();
    private DatabaseService db;
    private AccountService accounts;
    private AuctionService main;
    private AuctionService other;
    private ShopService shop;
    private List<Lot> lots;
    private UUID winner, duplicate, migrated, winningToken;
    private long endsAt;

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        rotation();
        var checks = new AuctionChecks();
        checks.run(Files.createTempDirectory(Path.of("build"), "auction-").resolve("contribution"));
        System.out.println("AUCTION_PASS");
    }

    private static void rotation() {
        var catalog =
                cn.contribution.shop.Cosmetic.catalog().values().stream()
                        .map(p -> new AuctionCatalog.Product(p.key(), p.name(), p.price()))
                        .toList();
        var ring = AuctionCatalog.arrange(catalog);
        check(ring.equals(AuctionCatalog.arrange(catalog.reversed())), "database input order");
        check(new java.util.HashSet<>(ring).size() == catalog.size(), "one slot per item");
        check(ring.size() == 175, "catalog size");
        checkRotation(ring, 933, 2, 0, 0);
        var prior = catalog.stream().filter(p -> !p.key().startsWith("skin/elytra/")).toList();
        check(prior.size() == 165, "pre-wing rotation pool");
        checkRotation(AuctionCatalog.arrange(prior), 861, 2, 0, 0);
        // The pre-expansion pool is still reproducible when the additions are unlisted.
        var old =
                prior.stream()
                        .filter(
                                p ->
                                        !p.key().startsWith("skin/hat/")
                                                && !p.key().startsWith("skin/armor/crest_"))
                        .toList();
        check(old.size() == 149, "original rotation pool");
        checkRotation(AuctionCatalog.arrange(old), 749, 3, 0, 8);
        for (int n = 0; n <= 12; n++)
            check(AuctionCatalog.arrange(catalog.subList(0, n)).size() == n, "small pool");
    }

    private static void checkRotation(
            java.util.List<AuctionCatalog.Product> ring,
            int expectedCategories,
            int expectedMax,
            int expectedLow,
            int expectedHigh) {
        var seen = new java.util.HashMap<String, Integer>();
        int highGaps = 0, lowGaps = 0, categories = 0, max = 0;
        for (int period = 0; period < ring.size(); period++) {
            var counts = new java.util.HashMap<String, Integer>();
            boolean high = false, low = false;
            for (int slot = 0; slot < 6; slot++) {
                var item = ring.get((period * 6 + slot) % ring.size());
                seen.merge(item.key(), 1, Integer::sum);
                high |= item.start() >= 105;
                low |= item.start() <= 35;
                max = Math.max(max, counts.merge(item.category(), 1, Integer::sum));
            }
            categories += counts.size();
            if (!low) lowGaps++;
            if (!high) highGaps++;
        }
        check(seen.values().stream().allMatch(k -> k == 6), "equal exposure");
        check(
                categories == expectedCategories
                        && max == expectedMax
                        && lowGaps == expectedLow
                        && highGaps == expectedHigh,
                "fixed catalog rotation: "
                        + categories
                        + "/"
                        + max
                        + "/"
                        + lowGaps
                        + "/"
                        + highGaps);
    }

    private void run(Path file) {
        config.database.mode = "embedded";
        config.databaseThreads = 3;
        try (var database = new DatabaseService(config, file)) {
            start(database);
            opening();
            race();
            shopRace();
            overflow();
            rollover();
        }
        try (var database = new DatabaseService(config, file)) {
            start(database);
            restart();
        }
    }

    private void start(DatabaseService database) {
        db = database;
        check(db.start().join() == DatabaseState.AVAILABLE, "migrations");
        accounts = new AccountService(db, config.serverId);
        shop = new ShopService(db, config);
        main = new AuctionService(db, config, c -> now.get());
        var secondary = new ServerConfig();
        secondary.mainServer = false;
        secondary.serverId = "satellite";
        other = new AuctionService(db, secondary, c -> now.get());
    }

    private void opening() {
        UUID viewer = player("Viewer", 0);
        main.maintain().join();
        check(main.board(viewer).join().lots().isEmpty(), "no unseeded auction");
        RewardConfigGuard.initialize(db, config).join();
        other.maintain().join();
        check(other.board(viewer).join().lots().isEmpty(), "only main opens");
        CompletableFuture.allOf(main.maintain(), main.maintain()).join();
        var board = other.board(viewer).join();
        lots = board.lots();
        endsAt = board.endsAt();
        check(
                lots.size() == 6 && lots.stream().map(Lot::key).distinct().count() == 6,
                "six distinct public lots");
        check(endsAt == 6803 * PERIOD && board.now() == now.get(), "UTC third-day cutoff");
        for (var lot : lots) {
            var offer = offer(lot);
            check(
                    lot.start() == (offer.price() + 1) / 2
                            && lot.shopId() == offer.id()
                            && lot.shopPrice() == offer.price()
                            && lot.minimum() == lot.start()
                            && lot.price() == 0
                            && lot.leader().isEmpty()
                            && !lot.mine()
                            && !lot.owned(),
                    "initial snapshot");
        }
        check(new AuctionService(db, config).board(viewer).join().now() > 0, "database clock");
    }

    private void race() {
        Lot lot = lots.getFirst();
        UUID a = player("Alice", 1000), b = player("Bob", 3000), d = player("David", 3000);
        UUID first = UUID.randomUUID();
        main.bid(a, lot.id(), lot.start() - 1, UUID.randomUUID()).join();
        main.bid(a, lot.id(), 1001, UUID.randomUUID()).join();
        check(current(a, 0).price() == 0, "underbid and underfunded");
        CompletableFuture.allOf(
                        main.bid(a, lot.id(), lot.start(), first),
                        other.bid(a, lot.id(), lot.start(), first))
                .join();
        main.bid(a, lot.id(), 1000, first).join();
        other.bid(b, lot.id(), 1000, first).join();
        main.bid(a, lots.get(1).id(), 1000, first).join();
        wallet(a, 1000 - lot.start());
        check(
                current(a, 0).mine()
                        && current(a, 0).price() == lot.start()
                        && current(a, 1).price() == 0,
                "one receipt binds player, lot and amount");
        other.bid(a, lot.id(), 1000, UUID.randomUUID(), 1000 - lot.start()).join();
        wallet(a, 0);
        ledger(a, "AUCTION_BID", 2, -1000);
        check(current(a, 0).minimum() == 1010, "1% at an exact boundary");
        main.bid(b, lot.id(), 1009, UUID.randomUUID()).join();
        wallet(b, 3000);
        CompletableFuture.allOf(
                        main.bid(b, lot.id(), 1010, UUID.randomUUID()),
                        other.bid(d, lot.id(), 1010, UUID.randomUUID()))
                .join();
        winner = current(b, 0).mine() ? b : d;
        UUID loser = winner.equals(b) ? d : b;
        check(
                current(winner, 0).mine()
                        && !current(loser, 0).mine()
                        && current(winner, 0).minimum() == 1021,
                "one same-price winner and round up");
        main.bid(a, lot.id(), lot.start(), first).join();
        wallet(a, 1000);
        ledger(a, "AUCTION_REFUND", 1, 1000);
        wallet(winner, 1990);
        wallet(loser, 3000);
        // Alice confirmed a +200 raise from 1000, but would now have to pay the full 1200.
        adjust(a, 500);
        other.bid(a, lot.id(), 1200, UUID.randomUUID(), 200).join();
        wallet(a, 1500);
        check(current(winner, 0).mine(), "stale confirmation cannot silently increase debit");
        var product = offer(lot);
        check(!buy(winner, product).join().success(), "leader cannot buy");
        check(buy(a, product).join().success(), "previous bidder released");
        other.bid(a, lot.id(), 1021, UUID.randomUUID()).join();
        check(current(a, 0).owned() && current(winner, 0).mine(), "ownership remains exclusive");
        wallet(a, 1500 - product.price());
    }

    private void shopRace() {
        var lot = lots.get(1);
        UUID p = player("Carol", 3000);
        var offer = offer(lot);
        var bid = other.bid(p, lot.id(), lot.start(), UUID.randomUUID());
        var buy = buy(p, offer);
        CompletableFuture.allOf(bid, buy).join();
        var after = current(p, 1);
        check(
                after.mine() != after.owned() && after.owned() == buy.join().success(),
                "simultaneous shop and auction cannot both charge");
        wallet(p, 3000 - (after.owned() ? offer.price() : lot.start()));
        var owned = player("Owner", 3000);
        check(buy(owned, offer).join().success(), "ordinary purchase");
        main.bid(owned, lot.id(), 1100, UUID.randomUUID()).join();
        wallet(owned, 3000 - offer.price());
        check(!current(owned, 1).mine(), "owned item cannot be bid on");
    }

    private void overflow() {
        long id = lots.get(2).id();
        UUID p = player("AtCap", Integer.MAX_VALUE);
        main.bid(p, id, 1000, UUID.randomUUID()).join();
        adjust(p, 1000);
        other.bid(player("Over", 1100), id, 1010, UUID.randomUUID()).join();
        wallet(p, Integer.MAX_VALUE);
        check(main.board(p).join().pending() == 1000 && identity(p, true), "refund retained");
        main.collect(p).join();
        ledger(p, "AUCTION_REFUND", 0, 0);
        adjust(p, -40);
        CompletableFuture.allOf(main.collect(p), other.collect(p)).join();
        wallet(p, Integer.MAX_VALUE);
        check(main.board(p).join().pending() == 960, "partial refund replay");
        UUID target = player("Moved", 0);
        new AccountIdentityService(db).migrate(p, target).join();
        check(
                !identity(p, false)
                        && identity(target, true)
                        && main.board(target).join().pending() == 960,
                "pending refund follows UUID");
        adjust(target, -960);
        other.collect(target).join();
        main.collect(target).join();
        ledger(target, "AUCTION_REFUND", 2, 1000);
        wallet(target, Integer.MAX_VALUE);
        check(!identity(target, true) && identity(target, false), "preserve settled bid history");
    }

    private void rollover() {
        var lot = lots.get(3);
        duplicate = player("Duplicate", Integer.MAX_VALUE);
        main.bid(duplicate, lot.id(), Integer.MAX_VALUE, UUID.randomUUID()).join();
        check(current(duplicate, 3).minimum() > Integer.MAX_VALUE, "maximum bid cannot wrap");
        other.bid(winner, lot.id(), 1, UUID.randomUUID()).join();
        grant(duplicate, lot.key());
        wallet(duplicate, 0);
        UUID source = player("Source", 3000);
        migrated = player("Target", 0);
        winningToken = UUID.randomUUID();
        var fourth = lots.get(4);
        now.set(endsAt - 1);
        other.bid(source, fourth.id(), 1000, winningToken).join();
        new AccountIdentityService(db).migrate(source, migrated).join();
        check(
                current(migrated, 4).mine()
                        && current(migrated, 4).leader().equals("Target")
                        && !identity(source, false),
                "leader follows UUID migration");
        main.bid(migrated, fourth.id(), 1000, winningToken).join();
        wallet(migrated, 2000);
        db.transaction(
                        c -> {
                            try (var q =
                                    c.prepareStatement(
                                            "UPDATE shop_offer SET"
                                                    + " name='Edited',price=1,listed=FALSE WHERE"
                                                    + " cosmetic_key=?")) {
                                q.setString(1, fourth.key());
                                q.executeUpdate();
                            }
                            return null;
                        })
                .join();
        check(
                current(migrated, 4).name().equals(fourth.name())
                        && current(migrated, 4).start() == fourth.start(),
                "snapshot survives shop edits");
        now.set(endsAt);
        other.maintain().join();
        other.bid(winner, lots.getLast().id(), 1000, UUID.randomUUID()).join();
        wallet(winner, 1990);
        check(
                main.board(winner).join().lots().isEmpty() && identity(migrated, true),
                "cutoff rejects even if main offline");
        check(
                !buy(winner, offer(lots.getFirst())).join().success(),
                "reservation until settlement");
        db.transaction(
                        c -> {
                            AuctionService.lock(c);
                            var mark = c.setSavepoint();
                            for (var row : AuctionCatalog.current(c, 6802))
                                AuctionEscrow.close(
                                        c,
                                        row,
                                        config.serverId,
                                        new cn.contribution.shop.CosmeticGrants());
                            c.rollback(mark);
                            return null;
                        })
                .join();
        check(
                !owns(migrated, fourth.key()) && identity(migrated, true),
                "failed settlement rolls back");
        wallet(duplicate, 0);
    }

    private void restart() {
        now.addAndGet(2 * PERIOD + 20);
        CompletableFuture.allOf(main.maintain(), main.maintain()).join();
        main.maintain().join();
        var next = other.board(winner).join();
        check(
                next.lots().size() == 6
                        && next.endsAt() == 6806 * PERIOD
                        && next.lots().stream().noneMatch(l -> l.key().equals(lots.get(4).key())),
                "restart skips downtime and delisted items");
        check(
                owns(winner, lots.getFirst().key())
                        && owns(migrated, lots.get(4).key())
                        && !identity(migrated, true),
                "permanent offline unlock");
        check(!next.history().isEmpty(), "settled bid history");
        main.bid(migrated, lots.get(4).id(), 1000, winningToken).join();
        other.bid(winner, lots.getLast().id(), 1500, UUID.randomUUID()).join();
        wallet(winner, 1990);
        wallet(migrated, 2000);
        wallet(duplicate, Integer.MAX_VALUE);
        ledger(duplicate, "AUCTION_REFUND", 1, Integer.MAX_VALUE);
        ledger(winner, "AUCTION_BID", 1, -1010);
        UUID shared = player("SharedCash", 1000);
        CompletableFuture.allOf(
                        main.bid(shared, next.lots().get(0).id(), 900, UUID.randomUUID(), 900),
                        other.bid(shared, next.lots().get(1).id(), 900, UUID.randomUUID(), 900))
                .join();
        wallet(shared, 100);
        check(
                other.board(shared).join().lots().stream().filter(Lot::mine).count() == 1,
                "one wallet cannot escrow the same balance on two nodes");
        db.transaction(
                        c -> {
                            try (var q =
                                            c.prepareStatement(
                                                    "SELECT COUNT(*),COUNT(DISTINCT"
                                                        + " period_no),SUM(CASE WHEN phase='UNSOLD'"
                                                        + " THEN 1 ELSE 0 END) FROM auction_lot");
                                    var r = q.executeQuery()) {
                                check(
                                        r.next()
                                                && r.getInt(1) == 12
                                                && r.getInt(2) == 2
                                                && r.getInt(3) >= 1,
                                        "only two real periods and no stale bids");
                            }
                            try (var q =
                                    c.prepareStatement(
                                            "UPDATE shop_offer SET listed=FALSE WHERE cosmetic_key"
                                                    + " IS NOT NULL AND cosmetic_key<>? AND"
                                                    + " cosmetic_key<>?")) {
                                q.setString(1, lots.getFirst().key());
                                q.setString(2, lots.get(1).key());
                                q.executeUpdate();
                            }
                            return null;
                        })
                .join();
        now.set(next.endsAt());
        main.maintain().join();
        check(main.board(winner).join().lots().size() == 2, "no replacement of unlisted entries");
    }

    private ShopOffer offer(Lot lot) {
        return shop.offers(true).join().stream()
                .filter(o -> lot.key().equals(o.cosmeticKey()))
                .findFirst()
                .orElseThrow();
    }

    private CompletableFuture<ShopService.Purchase> buy(UUID player, ShopOffer offer) {
        return shop.purchase(
                player, Long.toString(offer.id()), 1, UUID.randomUUID(), offer.revision());
    }

    private Lot current(UUID player, int index) {
        return main.board(player).join().lots().get(index);
    }

    private UUID player(String name, int balance) {
        UUID id = UUID.randomUUID();
        accounts.registerPlayer(id, name).join();
        if (balance > 0) adjust(id, balance);
        return id;
    }

    private void adjust(UUID player, int delta) {
        check(
                db.transaction(
                                c ->
                                        EconomyLedger.change(
                                                c,
                                                player,
                                                delta,
                                                false,
                                                "EXTERNAL",
                                                "contribution:test",
                                                "auction fixture",
                                                "tests",
                                                UUID.randomUUID()))
                        .join()
                        .success(),
                "setup balance");
    }

    private void grant(UUID player, String key) {
        db.transaction(
                        c -> {
                            try (var q =
                                    c.prepareStatement(
                                            "INSERT INTO"
                                                + " player_cosmetic(player_uuid,cosmetic_key,receipt_id,unlocked_at)"
                                                + " VALUES(?,?,?,CURRENT_TIMESTAMP(6))")) {
                                q.setBytes(1, uuidBytes(player));
                                q.setString(2, key);
                                q.setBytes(3, uuidBytes(UUID.randomUUID()));
                                q.executeUpdate();
                            }
                            return null;
                        })
                .join();
    }

    private boolean identity(UUID player, boolean pending) {
        return db.transaction(c -> AuctionService.hasIdentity(c, player, pending)).join();
    }

    private boolean owns(UUID player, String key) {
        return db.transaction(c -> AuctionCatalog.owned(c, player, key)).join();
    }

    private void wallet(UUID player, int expected) {
        var account = accounts.account(AccountTarget.byUuid(player)).join().orElseThrow();
        check(
                account.balance() == expected && account.totalIncome() == 0,
                "expected balance " + expected + " and zero income, saw " + account);
    }

    private void ledger(UUID player, String type, int count, int amount) {
        db.transaction(
                        c -> {
                            try (var q =
                                    c.prepareStatement(
                                            "SELECT COUNT(*),COALESCE(SUM(amount),0) FROM"
                                                + " contribution_transaction WHERE player_uuid=?"
                                                + " AND type=? AND"
                                                + " source='contribution:auction'")) {
                                q.setBytes(1, uuidBytes(player));
                                q.setString(2, type);
                                try (var r = q.executeQuery()) {
                                    check(
                                            r.next()
                                                    && r.getInt(1) == count
                                                    && r.getLong(2) == amount,
                                            "expected "
                                                    + count
                                                    + " "
                                                    + type
                                                    + " totaling "
                                                    + amount);
                                }
                            }
                            return null;
                        })
                .join();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
