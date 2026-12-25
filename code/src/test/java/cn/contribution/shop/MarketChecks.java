package cn.contribution.shop;

import cn.contribution.account.AccountService;
import cn.contribution.account.EconomyLedger;
import cn.contribution.api.AccountTarget;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;
import cn.contribution.reward.RewardConfigGuard;
import cn.contribution.ui.MarketDialogChecks;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class MarketChecks {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var lookup =
                net.minecraft.data.registries.VanillaRegistries.createReloadableLookup(
                        net.minecraft.data.registries.VanillaRegistries.createWorldLookup());
        net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_INITIALIZERS
                .build(lookup)
                .forEach(
                        net.minecraft.core.component.DataComponentInitializers.PendingComponents
                                ::apply);
        MarketDialogChecks.run();
        var cfg = new ServerConfig();
        cfg.database.mode = "embedded";
        cfg.databaseThreads = 3;
        UUID who = UUID.randomUUID(), token = UUID.randomUUID(), other = UUID.randomUUID();
        var file = Files.createTempDirectory(Path.of("build"), "lottery-").resolve("contribution");
        var gift = new LotteryService.Pool(7, Map.of("fun:fold_rule", 5));
        var offer =
                new LotteryService.Offer(
                        7,
                        List.of(
                                new LotteryService.Prize("one", "A", 2),
                                new LotteryService.Prize("two", "B", 3)));
        for (int i = 0; i < 5; i++)
            check(offer.select(i).key().equals(i < 2 ? "one" : "two"), "weight boundaries");
        check(
                !LotteryService.valid(new LotteryService.Pool(7, Map.of("fun:fold_rule", 0)))
                        && !LotteryService.valid(
                                new LotteryService.Pool(3, Map.of("fun:missing", 1))),
                "invalid prize");
        try (var db = new DatabaseService(cfg, file)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "migrations");
            RewardConfigGuard.initialize(db, cfg).join();
            var accounts = new AccountService(db, cfg.serverId);
            accounts.registerPlayer(who, "Lucky").join();
            accounts.registerPlayer(other, "Other").join();
            check(
                    db.transaction(
                                    c ->
                                            EconomyLedger.change(
                                                    c,
                                                    who,
                                                    100,
                                                    false,
                                                    "EXTERNAL",
                                                    "contribution:test",
                                                    "seed",
                                                    "server",
                                                    UUID.randomUUID()))
                            .join()
                            .success(),
                    "seed");
            var a = new LotteryService(db, "main");
            var b = new LotteryService(db, "satellite");
            check(
                    a.board(who).join().offer().price() == 0
                            && a.draw(who, offer, token).join().contains("未扣款"),
                    "default closed");
            cfg.lottery = gift;
            RewardConfigGuard.initialize(db, cfg).join();
            var ready = b.board(who).join().offer();
            check(ready.total() == 5 && ready.price() == 7, "shared pool");
            check(a.draw(other, ready, UUID.randomUUID()).join().contains("余额不足"), "poor account");
            check(a.draw(who, offer, UUID.randomUUID()).join().contains("未扣款"), "expired quote");
            CompletableFuture.allOf(a.draw(who, ready, token), b.draw(who, ready, token)).join();
            check(
                    b.board(who).join().balance() == 93 && a.board(who).join().recent().size() == 1,
                    "no replay billing");
            check(a.draw(other, ready, token).join().contains("无效"), "owner");
            check(
                    db.transaction(
                                    c -> {
                                        try (var s =
                                                c.prepareStatement(
                                                        "SELECT item_spec,status FROM"
                                                                + " reward_delivery WHERE"
                                                                + " delivery_id=?")) {
                                            s.setBytes(1, AccountService.uuidBytes(token));
                                            try (var r = s.executeQuery()) {
                                                return r.next()
                                                        && r.getString(1).contains("fold_rule")
                                                        && r.getString(2).equals("PENDING")
                                                        && !r.next();
                                            }
                                        }
                                    })
                            .join(),
                    "outbox");
            String key = Cosmetic.catalog().keySet().iterator().next();
            cfg.lottery = new LotteryService.Pool(8, Map.of(key, 1));
            RewardConfigGuard.initialize(db, cfg).join();
            check(
                    a.draw(who, ready, UUID.randomUUID()).join().contains("未扣款"),
                    "changed price and pool");
            var skin = a.board(who).join().offer();
            CompletableFuture.allOf(
                            a.draw(who, skin, UUID.randomUUID()),
                            b.draw(who, skin, UUID.randomUUID()))
                    .join();
            check(
                    b.board(who).join().offer().prizes().isEmpty()
                            && a.board(who).join().recent().size() == 2,
                    "no duplicate cosmetics");
            var acc = accounts.account(AccountTarget.byUuid(who)).join().orElseThrow();
            check(acc.balance() == 85 && acc.totalIncome() == 0, "spending and income");
        }
        try (var db = new DatabaseService(cfg, file)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "reopen");
            var a = new LotteryService(db, "other");
            check(
                    a.draw(who, offer, token).join().contains("没有重复")
                            && a.board(who).join().balance() == 85,
                    "persisted idempotency");
        }
        System.out.println("MARKET_PASS");
    }

    private static void check(boolean yes, String msg) {
        if (!yes) throw new AssertionError(msg);
    }
}
