package cn.contribution.stock;

import cn.contribution.account.AccountService;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;
import cn.contribution.reward.RewardConfigGuard;
import cn.contribution.shop.ShopCatalog;
import cn.contribution.shop.ShopService;
import cn.contribution.telemetry.Telemetry;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.zip.ZipFile;

/** Exercise actual service commits and the exported schema in an isolated embedded database. */
public final class MarketObservationChecks {
    private MarketObservationChecks() {}

    public static void run() throws Exception {
        check(!Telemetry.enabled(), "expected an isolated observation session");
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        Path root = Files.createTempDirectory(Path.of("build"), "market-observation-");
        ServerConfig config = new ServerConfig();
        config.database.mode = "embedded";
        UUID player = UUID.randomUUID(), request = UUID.randomUUID();
        try (DatabaseService db = new DatabaseService(config, root.resolve("db"))) {
            check(db.start().join() == DatabaseState.AVAILABLE, "embedded market");
            RewardConfigGuard.initialize(db, config).join();
            new AccountService(db, "market-test").registerPlayer(player, "PrivateTrader").join();
            long hour =
                    db.transaction(
                                    c -> {
                                        try (var q = c.createStatement()) {
                                            q.executeUpdate(
                                                    "UPDATE contribution_account SET"
                                                            + " balance=10000");
                                            q.executeUpdate(
                                                    "UPDATE stock_market_state SET"
                                                        + " game_day=80,observed_day=80,"
                                                        + "observed_time=3000,observed_at=CURRENT_TIMESTAMP(6)");
                                        }
                                        long current = CompanyMarket.now(c);
                                        CompanyLedger.refresh(c, current);
                                        return current;
                                    })
                            .join();
            Telemetry.start(root.resolve("observations"), "test", "test", true);
            try {
                trade(db, new StockService(db, config), player, request);
                shop(new ShopService(db, config), player);
                long monday = hour + 2 + Math.floorMod(96 - (hour + 2), 168);
                settle(db, player, monday);
                var rows = read(Telemetry.export().join(), player, request);
                verify(rows, monday, hour);
            } finally {
                Telemetry.stop();
            }
        }
    }

    private static void trade(DatabaseService db, StockService stocks, UUID player, UUID request) {
        var buy = stocks.trade(player, "brick", 5, true, request).join();
        check(buy.success() && buy.gross() == 161, "stepped trade");
        check(stocks.trade(player, "brick", 5, true, request).join().replay(), "replayed purchase");
        check(
                !stocks.trade(player, "brick", 1, false, UUID.randomUUID()).join().success(),
                "locked");
        check(
                !stocks.trade(player, "HiddenSymbol", 1, true, UUID.randomUUID()).join().success(),
                "unknown");
        db.transaction(
                        c -> {
                            try (var q = c.createStatement()) {
                                q.executeUpdate(
                                        "UPDATE stock_position SET"
                                                + " bought_day=bought_day-1,eligible=quantity");
                            }
                            return null;
                        })
                .join();
        var sale = stocks.trade(player, "brick", 3, false, UUID.randomUUID()).join();
        check(sale.success() && sale.gross() == 97 && sale.fee() == 2, "stepped sale");
    }

    private static void shop(ShopService shop, UUID player) {
        var created =
                shop.create(
                                new ShopCatalog.Change(
                                        "PrivateProduct",
                                        "minecraft:bread",
                                        2,
                                        5,
                                        "PrivateDescription",
                                        true,
                                        0))
                        .join();
        check(created.success(), "test product");
        String id = Long.toString(created.id());
        UUID order = UUID.randomUUID();
        check(shop.purchase(player, id, 2, order, null).join().success(), "physical purchase");
        check(shop.purchase(player, id, 2, order, null).join().success(), "physical replay");
        check(
                !shop.purchase(player, id, 1, UUID.randomUUID(), -1L).join().success(),
                "stale revision");
        check(
                !shop.purchase(player, "HiddenOffer", 1, UUID.randomUUID(), null).join().success(),
                "unknown offer");
        var offers = shop.offers(player).join();
        for (boolean skin : List.of(true, false)) {
            var item =
                    offers.stream()
                            .filter(o -> o.cosmetic() != null && o.cosmetic().skin() == skin)
                            .findFirst()
                            .orElseThrow();
            String key = Long.toString(item.id());
            UUID receipt = UUID.randomUUID();
            check(shop.purchase(player, key, 1, receipt, null).join().success(), "cosmetic");
            check(shop.purchase(player, key, 1, receipt, null).join().success(), "cosmetic replay");
            check(
                    !shop.purchase(player, key, 1, UUID.randomUUID(), null).join().success(),
                    "already owned");
        }
    }

    private static void settle(DatabaseService db, UUID player, long monday) {
        db.transaction(
                        c -> {
                            try (var q = c.createStatement()) {
                                q.executeUpdate(
                                        "UPDATE contribution_account SET balance=2147483646");
                            }
                            try (var q =
                                    c.prepareStatement(
                                            "INSERT INTO company_work"
                                                    + " (epoch_hour,company_key,player_uuid,units)"
                                                    + " VALUES (?,'sky',?,20000)")) {
                                for (long hour = monday - 2; hour < monday; hour++) {
                                    for (UUID owner : List.of(player, UUID.randomUUID())) {
                                        q.setLong(1, hour);
                                        q.setBytes(2, AccountService.uuidBytes(owner));
                                        q.executeUpdate();
                                    }
                                }
                            }
                            return null;
                        })
                .join();
        var forced = new IllegalStateException("intentional rollback");
        try {
            db.transaction(
                            c -> {
                                CompanyLedger.refresh(c, monday);
                                throw forced;
                            })
                    .join();
            throw new AssertionError("rollback not triggered");
        } catch (CompletionException expected) {
            Throwable cause = expected;
            while (cause.getCause() != null) cause = cause.getCause();
            check(cause == forced, "unexpected settlement error");
        }
        db.transaction(
                        c -> {
                            CompanyLedger.refresh(c, monday);
                            CompanyLedger.refresh(c, monday);
                            return null;
                        })
                .join();
    }

    private static List<JsonObject> read(Path path, UUID player, UUID request) throws Exception {
        List<JsonObject> rows = new ArrayList<>();
        try (ZipFile zip = new ZipFile(path.toFile())) {
            for (var file :
                    zip.stream()
                            .filter(
                                    entry ->
                                            entry.getName().startsWith("events/")
                                                    && entry.getName().endsWith(".jsonl"))
                            .toList()) {
                try (var reader =
                        new BufferedReader(
                                new InputStreamReader(
                                        zip.getInputStream(file), StandardCharsets.UTF_8))) {
                    for (String line; (line = reader.readLine()) != null; ) {
                        for (var hidden :
                                List.of(
                                        player.toString(),
                                        request.toString(),
                                        "PrivateTrader",
                                        "HiddenSymbol",
                                        "HiddenOffer",
                                        "PrivateProduct",
                                        "PrivateDescription"))
                            check(!line.contains(hidden), "private input leaked");
                        rows.add(JsonParser.parseString(line).getAsJsonObject());
                    }
                }
            }
        }
        return rows;
    }

    private static void verify(List<JsonObject> rows, long monday, long hour) {
        var trades = events(rows, "stock_trade");
        check(trades.size() == 2, "trade replay emitted another event");
        var buy = trades.getFirst();
        check(
                buy.get("buy").getAsBoolean()
                        && buy.get("gross").getAsInt() == 161
                        && buy.get("balance").getAsInt() == 9839
                        && buy.get("held").getAsInt() == 5
                        && buy.get("locked").getAsInt() == 5
                        && buy.get("eligible").getAsInt() == 0,
                "trade fields");
        var sale = trades.getLast();
        check(
                !sale.get("buy").getAsBoolean()
                        && sale.get("fee").getAsInt() == 2
                        && sale.get("balance").getAsInt() == 9934
                        && sale.get("held").getAsInt() == 2
                        && sale.get("locked").getAsInt() == 0
                        && sale.get("eligible").getAsInt() == 2,
                "sale fields");
        check(codes(rows, "stock_reject").equals(List.of("locked", "listing")), "trade rejection");
        var purchases = events(rows, "shop_purchase");
        check(purchases.size() == 3, "shop replay");
        check(purchases.getFirst().get("paid").getAsInt() == 10, "physical price");
        check(
                purchases.stream()
                        .map(e -> e.get("product").getAsString())
                        .toList()
                        .equals(List.of("physical", "skin", "vanity")),
                "product categories");
        for (var event : purchases) {
            check(
                    event.get("offer_id").getAsLong() > 0
                            && event.get("player").equals(buy.get("player")),
                    "verified offer and pseudonym");
            check(
                    event.get("unit_price").getAsInt() * event.get("quantity").getAsInt()
                            == event.get("paid").getAsInt(),
                    "paid amount");
        }
        check(
                codes(rows, "shop_reject")
                        .equals(List.of("revision", "unlisted", "owned", "owned")),
                "shop rejection");
        var firms = events(rows, "company_hour");
        check(firms.size() == 10, "company rollback or replay");
        var sky =
                firms.stream()
                        .filter(e -> e.get("company").getAsString().equals("sky"))
                        .findFirst()
                        .orElseThrow();
        check(
                sky.get("epoch_hour").getAsLong() == monday
                        && sky.get("elapsed_hours").getAsLong() == monday - hour
                        && sky.get("work_units").getAsInt() == 80_000
                        && sky.get("points_24h").getAsInt() == 4000
                        && sky.get("budget").getAsInt() == 0
                        && sky.get("price").getAsInt() == 35
                        && sky.get("stock_id").equals(buy.get("stock_id")),
                "closed interval");
        var dividends = events(rows, "company_dividend");
        check(dividends.size() == 1, "dividend rollback or replay");
        var d = dividends.getFirst();
        check(
                d.get("eligible_shares").getAsInt() == 2
                        && d.get("budget").getAsInt() == 2
                        && d.get("distributed").getAsInt() == 2
                        && d.get("paid").getAsInt() == 1
                        && d.get("pending").getAsInt() == 1,
                "dividend payment and overflow");
        var allocations = events(rows, "stock_dividend");
        check(allocations.size() == 1, "holder record must follow commit exactly once");
        var allocation = allocations.getFirst();
        check(
                allocation.get("player").equals(buy.get("player"))
                        && allocation.get("epoch_hour").getAsLong() == monday
                        && allocation.get("stock_id").equals(sky.get("stock_id"))
                        && allocation.get("award").equals(d.get("distributed"))
                        && allocation.get("paid").equals(d.get("paid"))
                        && allocation.get("pending").equals(d.get("pending")),
                "holder distribution matches company total");
        var wallet = events(rows, "wallet");
        check(
                wallet.stream()
                        .map(row -> row.get("flow").getAsString())
                        .toList()
                        .equals(
                                List.of(
                                        "STOCK_BUY",
                                        "STOCK_SELL",
                                        "SHOP_BUY",
                                        "SHOP_BUY",
                                        "SHOP_BUY",
                                        "STOCK_DIVIDEND")),
                "wallet separates trading from dividends");
        check(
                wallet.size() == 6
                        && wallet.getFirst().get("delta").getAsInt() == -161
                        && wallet.getLast().get("delta").getAsInt() == 1,
                "wallet exactly once");
    }

    private static List<JsonObject> events(List<JsonObject> rows, String kind) {
        return rows.stream().filter(row -> row.get("kind").getAsString().equals(kind)).toList();
    }

    private static List<String> codes(List<JsonObject> rows, String kind) {
        return events(rows, kind).stream().map(row -> row.get("code").getAsString()).toList();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
