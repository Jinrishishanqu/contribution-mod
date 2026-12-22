package cn.contribution.reward;

import cn.contribution.account.AccountService;
import cn.contribution.api.AccountTarget;
import cn.contribution.api.BalanceChangeRequest;
import cn.contribution.api.BalanceChangeType;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;
import cn.contribution.industry.DevelopmentRewardService;
import cn.contribution.shop.Cosmetic;
import cn.contribution.shop.ShopCatalog;
import cn.contribution.shop.ShopService;
import cn.contribution.shop.Wardrobe;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.UUID;

/** Embedded transactional checks for development, daily/event check-ins and shop orders. */
public final class RewardIntegrationChecks {
    public static void main(String[] args) throws Exception {
        checkClockAccounting();
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        var lookup =
                net.minecraft.data.registries.VanillaRegistries.createReloadableLookup(
                        net.minecraft.data.registries.VanillaRegistries.createWorldLookup());
        net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_INITIALIZERS
                .build(lookup)
                .forEach(
                        net.minecraft.core.component.DataComponentInitializers.PendingComponents
                                ::apply);
        boolean mysql = args.length > 0 && args[0].equals("mysql");
        String schema =
                "contribution_reward_test_"
                        + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        ServerConfig config = new ServerConfig();
        config.database.mode = mysql ? "mysql" : "embedded";
        config.database.jdbcUrl = "jdbc:mysql://127.0.0.1:23306/" + schema + "?serverTimezone=UTC";
        config.database.username = "root";
        Path path =
                mysql
                        ? Path.of("unused-reward-mysql")
                        : Files.createTempDirectory(Path.of("build"), "reward-")
                                .resolve("contribution");
        try (DatabaseService db = new DatabaseService(config, path)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "migration");
            RewardConfigGuard.initialize(db, config).join();
            checkWeaponSkinCatalog(db, config);
            AccountService accounts = new AccountService(db, "reward-test");
            UUID player = UUID.randomUUID();
            accounts.registerPlayer(player, "RewardTester").join();
            accounts.changeBalance(
                            new BalanceChangeRequest(
                                    UUID.randomUUID(),
                                    AccountTarget.byUuid(player),
                                    100,
                                    BalanceChangeType.EXTERNAL,
                                    Identifier.parse("contribution:test"),
                                    "initial",
                                    ""))
                    .join();
            db.transaction(
                            connection -> {
                                try (var insert =
                                        connection.prepareStatement(
                                                "INSERT INTO player_industry_stats (player_uuid,"
                                                    + " industry_id, development, updated_at)"
                                                    + " VALUES (?,"
                                                    + " 'contribution:construction_landscaping',"
                                                    + " 10000, CURRENT_TIMESTAMP(6))")) {
                                    insert.setBytes(1, AccountService.uuidBytes(player));
                                    insert.executeUpdate();
                                }
                                return null;
                            })
                    .join();
            DevelopmentRewardService development = new DevelopmentRewardService(db, config);
            development.settlePlayer(player).join();
            development.settlePlayer(player).join();
            check(balance(accounts, player) == 140, "development credited once at 1/250");
            check(count(db, player, "DEVELOP") == 1, "development ledger");
            db.transaction(
                            connection -> {
                                try (var update =
                                        connection.prepareStatement(
                                                "UPDATE player_industry_stats SET development ="
                                                        + " 30000 WHERE player_uuid = ?")) {
                                    update.setBytes(1, AccountService.uuidBytes(player));
                                    update.executeUpdate();
                                }
                                return null;
                            })
                    .join();
            development.settlePlayer(player).join();
            check(balance(accounts, player) == 220, "incremental development delta at 1/250");

            ShopService shop = new ShopService(db, config);
            UUID order = UUID.randomUUID();
            check(shop.buy(player, "bread", 1, order).join().startsWith("购买成功"), "shop purchase");
            check(shop.buy(player, "bread", 1, order).join().contains("已提交"), "shop retry");
            check(
                    shop.buy(player, "torch", 1, order).join().contains("已用于其他请求"),
                    "changed retry rejected");
            check(balance(accounts, player) == 200, "shop charged once");
            check(count(db, player, "SHOP_BUY") == 1, "shop ledger");
            db.transaction(
                            connection -> {
                                try (var lease =
                                        connection.prepareStatement(
                                                "UPDATE reward_delivery SET status = 'CLAIMING',"
                                                        + " lease_until = TIMESTAMPADD(MINUTE, 2,"
                                                        + " CURRENT_TIMESTAMP(6)) WHERE player_uuid"
                                                        + " = ?")) {
                                    lease.setBytes(1, AccountService.uuidBytes(player));
                                    check(lease.executeUpdate() == 1, "delivery lease syntax");
                                }
                                try (var reset =
                                        connection.prepareStatement(
                                                "UPDATE reward_delivery SET status = 'PENDING',"
                                                        + " lease_until = NULL WHERE player_uuid ="
                                                        + " ?")) {
                                    reset.setBytes(1, AccountService.uuidBytes(player));
                                    reset.executeUpdate();
                                }
                                return null;
                            })
                    .join();
            ServerConfig divergent = new ServerConfig();
            divergent.rewards.dailyCycleRewards[0]++;
            try {
                new ShopService(db, divergent).buy(player, "bread", 1, UUID.randomUUID()).join();
                throw new AssertionError("divergent shop config accepted");
            } catch (java.util.concurrent.CompletionException expected) {
                check(balance(accounts, player) == 200, "config mismatch changed no balance");
            }

            EventCheckinService events = new EventCheckinService(db, config);
            LocalDate today = LocalDate.now(eventsZone(config));
            var event =
                    new EventCheckinService.Event(
                            "autumn",
                            "秋日活动",
                            today,
                            today.plusDays(2),
                            15,
                            "minecraft:torch",
                            2,
                            null,
                            null);
            check(events.create(event).join().startsWith("已创建"), "event creation");
            check(events.claim(player, "autumn").join().startsWith("活动签到成功"), "event claim");
            check(events.claim(player, "autumn").join().contains("已经签到"), "event duplicate");
            check(balance(accounts, player) == 215, "event credited once");

            CheckinService daily = new CheckinService(db, config);
            db.transaction(
                            connection -> {
                                daily.process(
                                        connection, new CheckinService.Key(player, today), 600);
                                return null;
                            })
                    .join();
            db.transaction(
                            connection -> {
                                daily.process(
                                        connection, new CheckinService.Key(player, today), 60);
                                return null;
                            })
                    .join();
            check(balance(accounts, player) == 225, "daily credited once");
            check(count(db, player, "CHECK_IN") == 1, "daily ledger");
            check(
                    accounts.account(AccountTarget.byUuid(player))
                                    .join()
                                    .orElseThrow()
                                    .totalIncome()
                            == 245,
                    "shop debit excludes income, all grants included");
            checkCatalog(db, config, accounts);
            System.out.println("REWARDS_PASS: development, shop, event, daily, replay and income");
        } finally {
            if (mysql)
                try (var admin =
                                java.sql.DriverManager.getConnection(
                                        "jdbc:mysql://127.0.0.1:23306/mysql?serverTimezone=UTC",
                                        "root",
                                        "");
                        var remove = admin.createStatement()) {
                    remove.execute("DROP DATABASE IF EXISTS `" + schema + "`");
                }
        }
    }

    private static java.time.ZoneId eventsZone(ServerConfig config) {
        return java.time.ZoneId.of(config.rewards.timeZone);
    }

    private static void checkWeaponSkinCatalog(DatabaseService db, ServerConfig config) {
        db.transaction(
                        connection -> {
                            var fresh = ShopCatalog.list(connection, true);
                            check(
                                    fresh.size() == 105
                                            && fresh.stream()
                                                            .filter(o -> o.cosmetic().skin())
                                                            .count()
                                                    == 91,
                                    "new worlds sell only cosmetics");
                            check(
                                    fresh.stream()
                                            .allMatch(
                                                    o ->
                                                            o.listed()
                                                                    && o.itemCount() == 1
                                                                    && o.price()
                                                                            == o.cosmetic().price()
                                                                    && o.itemSpec()
                                                                            .equals(
                                                                                    o.cosmetic()
                                                                                            .previewSpec())),
                                    "correct preview and price");
                            ShopCatalog.seedWeaponSkins(connection);
                            check(
                                    fresh.equals(ShopCatalog.list(connection, true)),
                                    "cosmetic seeding idempotent");
                            // Simulate a pre-V24 installation, including an administrator-edited
                            // price.
                            try (var insert =
                                    connection.prepareStatement(
                                            "INSERT INTO shop_offer"
                                                + " (legacy_id,name,item_id,item_count,price,description,item_spec,updated_at)"
                                                + " VALUES (?,?,?,?,?,?,?,CURRENT_TIMESTAMP(6))")) {
                                for (var starter : cn.contribution.items.WeaponSkins.starters()) {
                                    insert.setString(1, "weapon_skin_" + starter.type());
                                    insert.setString(2, starter.name());
                                    insert.setString(3, "minecraft:firework_star");
                                    insert.setInt(4, 1);
                                    insert.setInt(5, 100);
                                    insert.setString(6, "主手右键选择一次外观；选后转换为对应木质武器或工具，不能重选。");
                                    insert.setString(7, starter.itemSpec());
                                    insert.executeUpdate();
                                }
                                for (String id : java.util.List.of("bread", "torch")) {
                                    insert.setString(1, id);
                                    insert.setString(2, id.equals("bread") ? "面包" : "火把");
                                    insert.setString(3, "minecraft:" + id);
                                    insert.setInt(4, id.equals("bread") ? 4 : 16);
                                    insert.setInt(5, id.equals("bread") ? 20 : 27);
                                    insert.setString(6, "");
                                    insert.setString(7, null);
                                    insert.executeUpdate();
                                }
                            }
                            ShopCatalog.seedWeaponSkins(connection);
                            var bread = ShopCatalog.find(connection, "bread", false);
                            check(
                                    !bread.listed()
                                            && ShopCatalog.find(connection, "torch", false)
                                                    .listed(),
                                    "retire defaults only");
                            for (var starter : cn.contribution.items.WeaponSkins.starters()) {
                                var old =
                                        ShopCatalog.find(
                                                connection, "weapon_skin_" + starter.type(), false);
                                check(
                                        !old.listed() && old.itemSpec().equals(starter.itemSpec()),
                                        "old item preserved and unlisted");
                            }
                            ShopCatalog.modify(
                                    connection,
                                    bread.id(),
                                    new ShopCatalog.Change(
                                            null, null, null, null, null, true, null),
                                    null);
                            var test = fresh.getFirst();
                            ShopCatalog.modify(
                                    connection,
                                    test.id(),
                                    new ShopCatalog.Change(
                                            null, null, null, 123, "管理员描述", false, null),
                                    null);
                            var edited = ShopCatalog.list(connection, true);
                            ShopCatalog.seedWeaponSkins(connection);
                            check(
                                    edited.equals(ShopCatalog.list(connection, true)),
                                    "restart preserves edits and delisting");
                            return null;
                        })
                .join();
        var account = new AccountService(db, "cosmetic-test");
        var shop = new ShopService(db, config);
        UUID player = UUID.randomUUID();
        account.registerPlayer(player, "WardrobeTester").join();
        account.changeBalance(
                        new BalanceChangeRequest(
                                UUID.randomUUID(),
                                AccountTarget.byUuid(player),
                                500,
                                BalanceChangeType.EXTERNAL,
                                Identifier.parse("contribution:test"),
                                "cosmetic-test",
                                ""))
                .join();
        var listings = shop.offers(player).join();
        var offer =
                listings.stream()
                        .filter(
                                o ->
                                        o.cosmeticKey() != null
                                                && o.cosmetic().skin()
                                                && o.cosmetic().family().equals("sword"))
                        .findFirst()
                        .orElseThrow();
        var id = Long.toString(offer.id());
        check(
                !shop.buy(player, id, 2, UUID.randomUUID()).join().startsWith("购买成功"),
                "one permanent purchase");
        check(
                !shop.modify(
                                offer.id(),
                                new ShopCatalog.Change(
                                        null, "minecraft:diamond", null, null, null, null, null),
                                null)
                        .join()
                        .success(),
                "no cosmetic item substitution");
        var order = UUID.randomUUID();
        check(
                shop.buy(player, id, 1, order, offer.revision()).join().startsWith("购买成功"),
                "skin unlocked");
        check(shop.buy(player, id, 1, order).join().contains("已提交"), "order replay");
        check(
                shop.buy(player, id, 1, UUID.randomUUID()).join().contains("已拥有"),
                "second order no charge");
        check(
                balance(account, player) == 500 - offer.price()
                        && count(db, player, "SHOP_BUY") == 1,
                "one debit");
        check(shop.equip(UUID.randomUUID(), offer.id(), true).join() == null, "no unowned skin");
        check(
                shop.modify(
                                offer.id(),
                                new ShopCatalog.Change(null, null, null, null, null, false, null),
                                null)
                        .join()
                        .success(),
                "delist");
        check(
                shop.offers(player).join().stream()
                        .anyMatch(o -> o.id() == offer.id() && !o.listed() && o.owned()),
                "retained wardrobe");
        Cosmetic skin = shop.equip(player, offer.id(), true).join();
        ItemStack original = new ItemStack(Items.DIAMOND_SWORD);
        original.setDamageValue(32);
        original.set(DataComponents.CUSTOM_NAME, Component.literal("不被覆盖"));
        check(
                Wardrobe.apply(new ItemStack(Items.DIAMOND_AXE), skin).isEmpty(),
                "require matching family");
        var applied = Wardrobe.apply(original, skin);
        check(
                applied.is(Items.DIAMOND_SWORD)
                        && applied.getDamageValue() == 32
                        && applied.get(DataComponents.CUSTOM_NAME)
                                .equals(original.get(DataComponents.CUSTOM_NAME))
                        && ItemStack.matches(original, Wardrobe.restore(applied)),
                "round trip without ability changes");
        original.set(DataComponents.ITEM_MODEL, Identifier.parse("contribution:weapon_skin/sword"));
        check(
                ItemStack.matches(
                        original,
                        Wardrobe.restore(Wardrobe.apply(Wardrobe.apply(original, skin), skin))),
                "old model restored");
        var vanity =
                listings.stream()
                        .filter(o -> o.cosmeticKey() != null && !o.cosmetic().skin())
                        .findFirst()
                        .orElseThrow();
        var vanityId = Long.toString(vanity.id());
        var a = shop.buy(player, vanityId, 1, UUID.randomUUID());
        var b = shop.buy(player, vanityId, 1, UUID.randomUUID());
        check(
                a.join().startsWith("购买成功") != b.join().startsWith("购买成功")
                        && balance(account, player) == 500 - offer.price() - vanity.price(),
                "competing unlocks charge once");
        shop.equip(player, vanity.id(), true).join();
        check(
                shop.showcase(player).join().equals(java.util.List.of(vanity.cosmetic())),
                "vanity display");
        shop.equip(player, vanity.id(), false).join();
        check(shop.showcase(player).join().isEmpty(), "vanity hidden");
        db.transaction(
                        connection -> {
                            try (var query =
                                    connection.prepareStatement(
                                            "SELECT COUNT(*) FROM reward_delivery WHERE"
                                                    + " player_uuid=?")) {
                                query.setBytes(1, AccountService.uuidBytes(player));
                                try (var rows = query.executeQuery()) {
                                    check(
                                            rows.next() && rows.getInt(1) == 0,
                                            "no physical item rewards");
                                }
                            }
                            return null;
                        })
                .join();
    }

    private static void checkCatalog(
            DatabaseService db, ServerConfig config, AccountService accounts) {
        var shop = new ShopService(db, config);
        UUID player = UUID.randomUUID();
        accounts.registerPlayer(player, "CatalogTester").join();
        accounts.changeBalance(
                        new BalanceChangeRequest(
                                UUID.randomUUID(),
                                AccountTarget.byUuid(player),
                                1000,
                                BalanceChangeType.EXTERNAL,
                                Identifier.parse("contribution:test"),
                                "catalog-test",
                                ""))
                .join();
        var created =
                shop.create(
                                new cn.contribution.shop.ShopCatalog.Change(
                                        "测试商品", "minecraft:diamond", 2, 30, "双列目录描述", true, -7))
                        .join();
        check(created.success() && created.id() > 3, "automatic stable numeric product ID");
        var first = shop.offer(created.id()).join();
        check(
                first.description().equals("双列目录描述") && first.sortOrder() == -7,
                "metadata persisted");
        check(
                shop.offers(false).join().getFirst().id() == created.id(),
                "configured product order");
        ServerConfig other = new ServerConfig();
        other.rewards.shopOffers =
                new cn.contribution.config.RewardConfig.ShopOffer[] {
                    new cn.contribution.config.RewardConfig.ShopOffer(
                            "bread", "面包", "minecraft:bread", 4, 999)
                };
        RewardConfigGuard.initialize(db, other).join();
        check(
                new ShopService(db, other).offer(first.id()).join().equals(first),
                "restart never overwrites catalog");
        var patch =
                new cn.contribution.shop.ShopCatalog.Change(
                        "新名称", "minecraft:apple", 3, 40, "新描述", true, 2);
        check(
                shop.modify(first.id(), patch, first.revision()).join().success(),
                "edit all product fields");
        check(
                !shop.modify(first.id(), patch, first.revision()).join().success(),
                "stale editor rejected");
        check(
                shop.buy(player, "" + first.id(), 1, UUID.randomUUID(), first.revision())
                        .join()
                        .contains("信息已更新"),
                "stale GUI price rejected");
        check(balance(accounts, player) == 1000, "stale price does not debit account");
        var current = shop.offer(first.id()).join();
        UUID order = UUID.randomUUID();
        check(
                shop.buy(player, "" + first.id(), 2, order, current.revision())
                        .join()
                        .startsWith("购买成功"),
                "numeric ID buy");
        check(balance(accounts, player) == 920, "updated authoritative price");
        check(
                shop.modify(
                                first.id(),
                                new cn.contribution.shop.ShopCatalog.Change(
                                        null, null, null, null, null, false, null),
                                null)
                        .join()
                        .success(),
                "take off preserves product");
        check(
                shop.buy(player, "" + first.id(), 2, order).join().contains("已提交"),
                "retry after delisting remains idempotent");
        check(
                shop.buy(player, "" + first.id(), 1, UUID.randomUUID()).join().contains("已经下架"),
                "delisted buy rejected");
        check(
                shop.offers(false).join().stream().noneMatch(value -> value.id() == first.id()),
                "public catalog hides delisted item");
        check(
                shop.offers(true).join().stream().anyMatch(value -> value.id() == first.id()),
                "admin catalog retains delisted item");
        check(
                !shop.create(
                                new cn.contribution.shop.ShopCatalog.Change(
                                        "坏物品", "minecraft:not_an_item", 1, 1, "", true, 0))
                        .join()
                        .success(),
                "unknown registry item rejected");
        check(
                !shop.modify(
                                first.id(),
                                new cn.contribution.shop.ShopCatalog.Change(
                                        null, null, 65, null, null, null, null),
                                null)
                        .join()
                        .success(),
                "quantity bounds enforced");
        check(
                count(db, player, "SHOP_BUY") == 1,
                "replay and invalid orders create no extra ledger");
        check(
                accounts.account(AccountTarget.byUuid(player)).join().orElseThrow().totalIncome()
                        == 1000,
                "shop debit never reduces historical income");
        System.out.println(
                "CATALOG_PASS: seeding, IDs, metadata, revision conflicts, shared pricing,"
                        + " delisting and replay");
    }

    private static void checkClockAccounting() {
        var zone = java.time.ZoneId.of("Asia/Shanghai");
        var clock = new OnlineTimeAccumulator(zone);
        UUID player = UUID.randomUUID();
        long start =
                LocalDate.of(2026, 10, 1)
                        .atTime(23, 59, 58, 500_000_000)
                        .atZone(zone)
                        .toInstant()
                        .toEpochMilli();
        clock.joined(player, start);
        check(
                clock.sample(java.util.List.of(player), start + 950).isEmpty(),
                "fractional second retained");
        var first = clock.sample(java.util.List.of(player), start + 3100);
        check(
                first.get(new OnlineTimeAccumulator.Key(player, LocalDate.of(2026, 10, 1))) == 1,
                "before-midnight seconds");
        check(
                first.get(new OnlineTimeAccumulator.Key(player, LocalDate.of(2026, 10, 2))) == 2,
                "after-midnight seconds");
        check(
                clock.sample(java.util.List.of(player), start + 3999).isEmpty(),
                "later fractional second retained");
        var second = clock.left(player, start + 4100);
        check(
                second.get(new OnlineTimeAccumulator.Key(player, LocalDate.of(2026, 10, 2))) == 1,
                "departure accounts final whole second");
        var frequent = new OnlineTimeAccumulator(zone);
        var batched = new OnlineTimeAccumulator(zone);
        frequent.joined(player, start);
        batched.joined(player, start);
        var expected = new java.util.HashMap<OnlineTimeAccumulator.Key, Integer>();
        for (int i = 1; i <= 120; i++)
            frequent.sample(java.util.List.of(player), start + i * 1000L)
                    .forEach((key, seconds) -> expected.merge(key, seconds, Integer::sum));
        check(
                batched.sample(java.util.List.of(player), start + 120_000).equals(expected),
                "minute sampling preserves cross-midnight accounting");
        batched.sample(java.util.List.of(player), start + 119_000);
        check(
                batched.sample(java.util.List.of(player), start + 120_000).values().stream()
                                .mapToInt(Integer::intValue)
                                .sum()
                        == 1,
                "clock rollback resets cursor safely");
    }

    private static int balance(AccountService accounts, UUID player) {
        return accounts.account(AccountTarget.byUuid(player)).join().orElseThrow().balance();
    }

    private static int count(DatabaseService db, UUID player, String type) {
        return db.transaction(
                        connection -> {
                            try (var query =
                                    connection.prepareStatement(
                                            "SELECT COUNT(*) FROM contribution_transaction WHERE"
                                                    + " player_uuid = ? AND type = ?")) {
                                query.setBytes(1, AccountService.uuidBytes(player));
                                query.setString(2, type);
                                try (var row = query.executeQuery()) {
                                    row.next();
                                    return row.getInt(1);
                                }
                            }
                        })
                .join();
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
