package cn.contribution.reward;

import cn.contribution.account.AccountService;
import cn.contribution.api.AccountTarget;
import cn.contribution.api.BalanceChangeRequest;
import cn.contribution.api.BalanceChangeType;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;
import cn.contribution.industry.ActivityObservationChecks;
import cn.contribution.industry.DevelopmentRewardService;
import cn.contribution.items.FunItems;
import cn.contribution.shop.Cosmetic;
import cn.contribution.shop.ShopCatalog;
import cn.contribution.shop.ShopOffer;
import cn.contribution.shop.ShopService;
import cn.contribution.shop.Wardrobe;
import cn.contribution.telemetry.Telemetry;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.component.CustomData;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Embedded transactional checks for development, daily/event check-ins and shop orders. */
public final class RewardIntegrationChecks {
    public static void main(String[] args) throws Exception {
        checkClockAccounting();
        checkLegacyCalendar();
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
        DeliveryInventoryChecks.run(lookup);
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
            checkNewFamilies();
            checkFunPurchases(db, config);
            checkReviewAndDelivery(db, config);
            Telemetry.start(
                    Files.createTempDirectory(Path.of("build"), "reward-observations-"),
                    "test",
                    "26.3",
                    true);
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
            checkMailbox(db, player);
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
            check(
                    events.list().join().contains(event),
                    "event range round trips independent of JVM timezone");
            var open =
                    events.listFor(player).join().stream()
                            .filter(e -> e.event().equals(event))
                            .findFirst()
                            .orElseThrow();
            check(
                    open.unavailable(today.minusDays(1)).equals("未开始")
                            && open.unavailable(today).isEmpty()
                            && open.unavailable(today.plusDays(2)).isEmpty()
                            && open.unavailable(today.plusDays(3)).equals("已结束"),
                    "check-in action window");
            check(events.claim(player, "autumn").join().startsWith("活动签到成功"), "event claim");
            check(
                    events.listFor(player).join().stream()
                                    .anyMatch(
                                            e ->
                                                    e.event().equals(event)
                                                            && e.unavailable(today).equals("已领取"))
                            && events.listFor(UUID.randomUUID()).join().stream()
                                    .anyMatch(
                                            e ->
                                                    e.event().equals(event)
                                                            && e.unavailable(today).isEmpty()),
                    "claim button belongs to the viewing player");
            check(events.claim(player, "autumn").join().contains("已经签到"), "event duplicate");
            check(balance(accounts, player) == 215, "event credited once");

            CheckinService daily = new CheckinService(db, config);
            var rollback = new IllegalStateException("rollback check-in");
            try {
                db.transaction(
                                connection -> {
                                    daily.process(
                                            connection, new CheckinService.Key(player, today), 600);
                                    throw rollback;
                                })
                        .join();
                throw new AssertionError("forced rollback committed");
            } catch (java.util.concurrent.CompletionException expected) {
                Throwable cause = expected;
                while (cause.getCause() != null) cause = cause.getCause();
                check(cause == rollback, "rollback fixture");
            }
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
            checkObservations(player, today);
            checkCatalog(db, config, accounts);
            checkDelayedCheckins(db, config, accounts);
            var registering = UUID.randomUUID();
            check(
                    events.claim(registering, "autumn").join().contains("账户不存在"),
                    "missing account declines payment");
            accounts.registerPlayer(registering, "JoiningTester").join();
            check(
                    events.claim(registering, "autumn").join().startsWith("活动签到成功")
                            && balance(accounts, registering) == 15,
                    "rejected payment must release the event claim");
            check(
                    events.claim(registering, "autumn").join().contains("已经签到")
                            && balance(accounts, registering) == 15,
                    "successful event retry stays single-use");
            System.out.println("REWARDS_PASS: development, shop, event, daily, replay and income");
        } finally {
            Telemetry.stop();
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

    private static void checkObservations(UUID player, LocalDate today) throws java.io.IOException {
        var rows =
                ActivityObservationChecks.export(
                        player.toString(), "RewardTester", "autumn", "秋日活动");
        var online = rows.get("online_time");
        var daily = rows.get("daily_checkin");
        var events = rows.get("event_checkin");
        var payouts = rows.get("activity_payout");
        check(
                ActivityObservationChecks.sum(online, "seconds") == 660
                        && online.stream()
                                .anyMatch(row -> row.get("total_seconds").getAsInt() == 660)
                        && online.stream()
                                .allMatch(
                                        row ->
                                                row.get("calendar_day")
                                                        .getAsString()
                                                        .equals(today.toString())),
                "online increments survive claim, but not rollback");
        check(
                daily.size() == 1
                        && daily.getFirst().get("cycle_day").getAsInt() == 1
                        && daily.getFirst().get("amount").getAsInt() == 10,
                "one committed daily reward");
        check(
                events.size() == 1
                        && events.getFirst().get("queued_items").getAsInt() == 2
                        && events.getFirst().get("amount").getAsInt() == 15,
                "one event claim without event text");
        check(
                payouts.size() == 2 && ActivityObservationChecks.sum(payouts, "amount") == 120,
                "two development increments despite repeated scan");
        String alias = daily.getFirst().get("player").getAsString();
        check(
                events.getFirst().get("player").getAsString().equals(alias)
                        && payouts.getFirst().get("player").getAsString().equals(alias),
                "stable pseudonym");
    }

    private static java.time.ZoneId eventsZone(ServerConfig config) {
        return java.time.ZoneId.of(config.rewards.timeZone);
    }

    private static String retiredSpec(String type) {
        return "minecraft:firework_star[max_stack_size=1,item_model='contribution:weapon_skin/"
                + type
                + "',item_name='原初"
                + type
                + "']";
    }

    private static void checkWeaponSkinCatalog(DatabaseService db, ServerConfig config) {
        db.transaction(
                        connection -> {
                            var fresh = ShopCatalog.list(connection, true);
                            check(
                                    fresh.size() == 187
                                            && Cosmetic.catalog().size() == 175
                                            && FunItems.catalog().size() == 12
                                            && fresh.stream()
                                                            .filter(
                                                                    o ->
                                                                            o.cosmetic() != null
                                                                                    && o.cosmetic()
                                                                                            .skin())
                                                            .count()
                                                    == 161,
                                    "new worlds offer 161 skins, 14 display items and twelve"
                                            + " physical toys");
                            check(
                                    fresh.stream()
                                            .filter(o -> o.cosmeticKey() != null)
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
                            checkCatalogUpgrade(connection);
                            checkBuiltInCapacity(connection, fresh);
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
                                for (var type :
                                        List.of(
                                                "sword", "axe", "pickaxe", "hoe", "shovel",
                                                "spear")) {
                                    insert.setString(1, "weapon_skin_" + type);
                                    insert.setString(2, "原初" + type);
                                    insert.setString(3, "minecraft:firework_star");
                                    insert.setInt(4, 1);
                                    insert.setInt(5, type.equals("sword") ? 200 : 100);
                                    insert.setString(6, "主手右键选择一次外观；选后转换为对应木质武器或工具，不能重选。");
                                    insert.setString(7, retiredSpec(type));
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
                            for (var type :
                                    List.of("sword", "axe", "pickaxe", "hoe", "shovel", "spear")) {
                                var old =
                                        ShopCatalog.find(connection, "weapon_skin_" + type, false);
                                check(
                                        !old.listed() && old.itemSpec().equals(retiredSpec(type)),
                                        "old item preserved and unlisted");
                                check(
                                        !ShopCatalog.modify(
                                                        connection,
                                                        old.id(),
                                                        new ShopCatalog.Change(
                                                                null, null, null, null, null, true,
                                                                null),
                                                        old.revision())
                                                .success(),
                                        "a retired blank cannot be relisted");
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
                                800,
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
                balance(account, player) == 800 - offer.price()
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
                        && balance(account, player) == 800 - offer.price() - vanity.price(),
                "competing unlocks charge once");
        shop.equip(player, vanity.id(), true).join();
        check(
                shop.showcase(player).join().equals(java.util.List.of(vanity.cosmetic())),
                "vanity display");
        shop.equip(player, vanity.id(), false).join();
        check(shop.showcase(player).join().isEmpty(), "vanity hidden");
        var suit =
                listings.stream()
                        .filter(o -> "skin/armor/diver".equals(o.cosmeticKey()))
                        .findFirst()
                        .orElseThrow();
        String suitId = Long.toString(suit.id());
        UUID receipt = UUID.randomUUID();
        long initial = balance(account, player);
        check(shop.equip(player, suit.id(), true).join() == null, "no access before unlock");
        var purchase = shop.purchase(player, suitId, 1, receipt, suit.revision()).join();
        check(
                purchase.success() && !purchase.physical() && purchase.message().contains("整套"),
                "one entitlement for all armor slots");
        check(
                shop.purchase(player, suitId, 1, receipt, null).join().success()
                        && !shop.purchase(player, suitId, 1, UUID.randomUUID(), null)
                                .join()
                                .success(),
                "armor order replay and duplicate unlock");
        for (var part :
                List.of(
                        Items.DIAMOND_HELMET,
                        Items.IRON_CHESTPLATE,
                        Items.LEATHER_LEGGINGS,
                        Items.GOLDEN_BOOTS)) {
            var owned = shop.equip(player, suit.id(), true).join();
            check(
                    suit.cosmetic().equals(owned)
                            && !Wardrobe.apply(new ItemStack(part), owned).isEmpty(),
                    "one purchase covers " + part);
        }
        check(balance(account, player) == initial - suit.price(), "a suit is charged once");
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

    private static void checkNewFamilies() {
        var types =
                Map.of(
                        "bow",
                        Items.BOW,
                        "crossbow",
                        Items.CROSSBOW,
                        "fishing_rod",
                        Items.FISHING_ROD,
                        "mace",
                        Items.MACE);
        for (var type : types.entrySet()) {
            var skins =
                    Cosmetic.catalog().values().stream()
                            .filter(item -> item.family().equals(type.getKey()))
                            .toList();
            check(!skins.isEmpty(), "missing catalog family " + type.getKey());
            var original = new ItemStack(type.getValue());
            original.setDamageValue(5);
            original.set(DataComponents.CUSTOM_NAME, Component.literal("保留名称"));
            if (original.is(Items.CROSSBOW))
                original.set(
                        DataComponents.CHARGED_PROJECTILES,
                        ChargedProjectiles.ofNonEmpty(
                                List.of(new ItemStack(Items.FIREWORK_ROCKET))));
            for (var skin : skins) {
                var expected = original.copy();
                expected.set(
                        DataComponents.ITEM_MODEL,
                        Identifier.parse("contribution:wardrobe/" + skin.key()));
                var changed = Wardrobe.apply(original, skin);
                check(
                        ItemStack.matches(expected, changed)
                                && ItemStack.matches(original, Wardrobe.restore(changed)),
                        "one-component change including loaded crossbows");
                for (var wrong : types.values())
                    if (wrong != type.getValue())
                        check(
                                Wardrobe.apply(new ItemStack(wrong), skin).isEmpty(),
                                "wrong base item");
            }
            original.set(DataComponents.ITEM_MODEL, Identifier.parse("example:prior_model"));
            original.set(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
            check(
                    ItemStack.matches(
                            original,
                            Wardrobe.restore(
                                    Wardrobe.apply(
                                            Wardrobe.apply(original, skins.getFirst()),
                                            skins.getLast()))),
                    "changing skins preserves prior model and explicitly empty data");
            var tag = new net.minecraft.nbt.CompoundTag();
            tag.putString("example:marker", "keep");
            original.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
            original.remove(DataComponents.ITEM_MODEL);
            check(
                    ItemStack.matches(
                            original, Wardrobe.restore(Wardrobe.apply(original, skins.getFirst()))),
                    "restore removed model and foreign data");
        }
    }

    private static void checkCatalogUpgrade(Connection connection) throws SQLException {
        var point = connection.setSavepoint();
        try {
            try (var old =
                    connection.prepareStatement(
                            "UPDATE shop_offer SET item_id=?, item_spec=?, price=207, listed=FALSE,"
                                    + " revision=3, description='自定说明', sort_order=998 WHERE"
                                    + " legacy_id=?")) {
                for (var entry : FunItems.catalog()) {
                    old.setString(1, entry.previousItemId());
                    old.setString(
                            2,
                            entry.previousItemId()
                                    + entry.spec().substring(entry.itemId().length()));
                    old.setString(3, "fun:" + entry.key());
                    old.addBatch();
                }
                old.executeBatch();
            }
            var before = ShopCatalog.find(connection, "fun:sugar_die", false);
            var diver = Cosmetic.catalog().get("skin/armor/diver");
            try (var description =
                    connection.prepareStatement(
                            "UPDATE shop_offer SET description=? WHERE cosmetic_key=?")) {
                description.setString(
                        1, diver.description().replace("穿好盔甲，一次应用到兼容部位", "自备盔甲，逐件拿在主手应用"));
                description.setString(2, diver.key());
                description.executeUpdate();
                description.setString(1, "独立维护的盔甲说明");
                description.setString(2, "skin/armor/oni");
                description.executeUpdate();
            }
            ShopCatalog.seedWeaponSkins(connection);
            for (var entry : FunItems.catalog()) {
                var offer = ShopCatalog.find(connection, "fun:" + entry.key(), false);
                check(
                        offer.itemId().equals("minecraft:firework_star")
                                && offer.itemSpec().equals(entry.spec())
                                && offer.revision() == 4
                                && offer.price() == 207
                                && offer.sortOrder() == 998
                                && !offer.listed()
                                && offer.description().equals("自定说明"),
                        "upgrade old base only " + entry.key());
            }
            var current = ShopCatalog.list(connection, true);
            check(
                    ShopCatalog.find(connection, "fun:sugar_die", false).id() == before.id()
                            && current.stream()
                                    .anyMatch(
                                            row ->
                                                    diver.key().equals(row.cosmeticKey())
                                                            && row.description()
                                                                    .equals(diver.description()))
                            && current.stream()
                                    .anyMatch(
                                            row ->
                                                    "skin/armor/oni".equals(row.cosmeticKey())
                                                            && row.description()
                                                                    .equals("独立维护的盔甲说明")),
                    "stable IDs and selective refresh of obsolete bundled text");
            ShopCatalog.seedWeaponSkins(connection);
            check(
                    current.equals(ShopCatalog.list(connection, true)),
                    "no changes on second restart");
        } finally {
            connection.rollback(point);
        }
    }

    private static void checkBuiltInCapacity(Connection connection, List<ShopOffer> fresh)
            throws SQLException {
        int position = 2000;
        for (var item : FunItems.catalog()) {
            var offer = ShopCatalog.find(connection, "fun_" + item.key(), false);
            check(
                    offer != null
                            && offer.cosmeticKey() == null
                            && offer.listed()
                            && offer.itemCount() == 1
                            && offer.price() == item.price()
                            && offer.name().equals(item.name())
                            && offer.sortOrder() == position++
                            && offer.itemId().equals(item.itemId())
                            && offer.itemSpec().equals(item.spec())
                            && offer.description().equals(item.description()),
                    "physical default order, price and full components");
        }
        var point = connection.setSavepoint();
        try {
            // A legacy alias may already point at a completely unrelated product.
            try (var insert =
                    connection.prepareStatement(
                            "INSERT INTO"
                                + " shop_offer(legacy_id,name,item_id,item_count,price,updated_at)"
                                + " VALUES"
                                + " (?,'Legacy','minecraft:stick',1,20,CURRENT_TIMESTAMP(6))")) {
                for (int i = 0; i < 255; i++) {
                    insert.setString(1, i == 0 ? "fun_sugar_die" : null);
                    insert.addBatch();
                }
                insert.executeBatch();
            }
            ShopCatalog.seedWeaponSkins(connection);
            check(
                    ShopCatalog.find(connection, "fun_sugar_die", true)
                                    .itemId()
                                    .equals("minecraft:stick")
                            && ShopCatalog.find(connection, "fun:sugar_die", false)
                                    .itemId()
                                    .equals("minecraft:firework_star"),
                    "old alias keeps its product while built-in remains visible by number");
            var custom = new ShopCatalog.Change("末位", "minecraft:stone", 1, 20, "", true, 3000);
            check(
                    ShopCatalog.create(connection, custom).success()
                            && !ShopCatalog.create(connection, custom).success(),
                    "all 256 custom slots available, never 257");
            var full = ShopCatalog.list(connection, true);
            check(
                    full.size() == 443
                            && full.containsAll(fresh)
                            && full.getLast().name().equals("末位"),
                    "no built-in or custom product lost at full capacity");
        } finally {
            connection.rollback(point);
        }
    }

    private static void checkFunPurchases(DatabaseService db, ServerConfig config) {
        UUID player = UUID.randomUUID();
        var account = new AccountService(db, "toy-test");
        var shop = new ShopService(db, config);
        account.registerPlayer(player, "PhysicalTester").join();
        int startingBalance = 2 * FunItems.catalog().stream().mapToInt(FunItems.Entry::price).sum();
        account.changeBalance(
                        new BalanceChangeRequest(
                                UUID.randomUUID(),
                                AccountTarget.byUuid(player),
                                startingBalance,
                                BalanceChangeType.EXTERNAL,
                                Identifier.parse("contribution:test"),
                                "test",
                                ""))
                .join();
        int left = startingBalance;
        for (var item : FunItems.catalog()) {
            var order = UUID.randomUUID();
            String alias = "fun_" + item.key();
            var offer = db.transaction(c -> ShopCatalog.find(c, alias, false)).join();
            var purchase = shop.purchase(player, alias, 2, order, offer.revision()).join();
            check(purchase.success() && purchase.physical(), "toy purchases use normal delivery");
            left -= item.price() * 2;
            check(
                    shop.modify(
                                    offer.id(),
                                    new ShopCatalog.Change(
                                            null, null, null, 999, "保留编辑", false, -1),
                                    offer.revision())
                            .join()
                            .success(),
                    "administrator edits toy price, order and listing");
            db.transaction(
                            c -> {
                                ShopCatalog.seedWeaponSkins(c);
                                var saved = ShopCatalog.find(c, alias, false);
                                check(
                                        saved.id() == offer.id()
                                                && !saved.listed()
                                                && saved.price() == 999
                                                && saved.sortOrder() == -1
                                                && saved.revision() == offer.revision() + 1,
                                        "toy reseeding preserves administrator changes");
                                return null;
                            })
                    .join();
            var replay = shop.purchase(player, Long.toString(offer.id()), 2, order, null).join();
            check(
                    replay.success()
                            && replay.physical()
                            && !shop.purchase(player, alias, 1, order, null).join().success()
                            && !shop.purchase(player, alias, 2, UUID.randomUUID(), null)
                                    .join()
                                    .success()
                            && balance(account, player) == left,
                    "numeric replay after delisting is free, changed quantity conflicts");
            db.transaction(
                            c -> {
                                try (var statement =
                                        c.prepareStatement(
                                                "SELECT item_spec,item_count,status FROM"
                                                        + " reward_delivery WHERE player_uuid=? AND"
                                                        + " source=?")) {
                                    statement.setBytes(1, AccountService.uuidBytes(player));
                                    statement.setString(2, "shop:" + offer.id());
                                    try (var row = statement.executeQuery()) {
                                        check(
                                                row.next()
                                                        && item.spec().equals(row.getString(1))
                                                        && row.getInt(2) == 2
                                                        && "PENDING".equals(row.getString(3))
                                                        && !row.next(),
                                                "one delivery snapshot per original order");
                                    }
                                }
                                return null;
                            })
                    .join();
        }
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

    private static void checkLegacyCalendar() throws Exception {
        var config = new ServerConfig();
        config.database.mode = "embedded";
        var file =
                Files.createTempDirectory(Path.of("build"), "old-calendar-")
                        .resolve("db")
                        .toAbsolutePath();
        String url =
                "jdbc:h2:file:"
                        + file.toString().replace('\\', '/')
                        + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_ON_EXIT=FALSE";
        org.flywaydb.core.Flyway.configure()
                .dataSource(url, "sa", "")
                .locations("classpath:db/migration/h2")
                .target("29")
                .load()
                .migrate();
        var id = UUID.randomUUID();
        var day = LocalDate.now();
        try (var connection = java.sql.DriverManager.getConnection(url, "sa", "")) {
            connection.createStatement().execute("SET TIME ZONE 'UTC'");
            try (var insert =
                    connection.prepareStatement(
                            "INSERT INTO"
                                + " checkin_daily(player_uuid,calendar_day,online_seconds,claimed_at)"
                                + " VALUES(?,?,600,CURRENT_TIMESTAMP(6))")) {
                insert.setBytes(1, AccountService.uuidBytes(id));
                insert.setDate(2, java.sql.Date.valueOf(day));
                insert.executeUpdate();
            }
            try (var insert =
                    connection.prepareStatement(
                            "INSERT INTO"
                                + " checkin_event(event_id,title,starts_on,ends_on,contribution_amount,created_at)"
                                + " VALUES('oneday','test',?,?,1,CURRENT_TIMESTAMP(6))")) {
                insert.setDate(1, java.sql.Date.valueOf(day));
                insert.setDate(2, java.sql.Date.valueOf(day));
                insert.executeUpdate();
            }
        }
        for (int i = 0; i < 2; i++)
            try (var db = new DatabaseService(config, file)) {
                check(
                        db.start().join() == DatabaseState.AVAILABLE,
                        "V29 calendar upgrade and restart");
                var service = new CheckinService(db, config);
                db.transaction(
                                connection -> {
                                    check(
                                            !service.process(
                                                    connection,
                                                    new CheckinService.Key(id, day),
                                                    10),
                                            "prior claim");
                                    try (var query = connection.createStatement();
                                            var row =
                                                    query.executeQuery(
                                                            "SELECT calendar_day,online_seconds"
                                                                    + " FROM checkin_daily")) {
                                        check(
                                                row.next()
                                                        && db.rewardDates().read(row, 1).equals(day)
                                                        && row.getInt(2) >= 610
                                                        && !row.next(),
                                                "do not fork old daily keys");
                                    }
                                    try (var query = connection.createStatement();
                                            var row =
                                                    query.executeQuery(
                                                            "SELECT starts_on,ends_on FROM"
                                                                    + " checkin_event")) {
                                        check(
                                                row.next()
                                                        && db.rewardDates().read(row, 1).equals(day)
                                                        && db.rewardDates()
                                                                .read(row, 2)
                                                                .equals(day),
                                                "old event keeps its date");
                                    }
                                    return null;
                                })
                        .join();
            }
    }

    private static void checkReviewAndDelivery(DatabaseService db, ServerConfig config) {
        var account = new AccountService(db, "review-test");
        var player = UUID.randomUUID();
        account.registerPlayer(player, "ReviewTester").join();
        account.changeBalance(
                        new BalanceChangeRequest(
                                UUID.randomUUID(),
                                AccountTarget.byUuid(player),
                                1000,
                                BalanceChangeType.EXTERNAL,
                                Identifier.parse("contribution:test"),
                                "review",
                                ""))
                .join();
        var a = new ShopService(db, config);
        var b = new ShopService(db, config);
        var product = db.transaction(c -> ShopCatalog.find(c, "bread", false)).join();
        var id = Long.toString(product.id());
        var review = a.review(player, product.id(), 3, product.revision()).join();
        check(
                review.valid()
                        && review.total() == 60
                        && review.remaining() == 940
                        && balance(account, player) == 1000,
                "review alone never charges");
        var changed = a.review(player, product.id(), 3, product.revision() + 1).join();
        check(
                changed.changed() && !review.order().equals(changed.order()),
                "stale revision shown with a new confirmation");
        check(
                !b.confirm(UUID.randomUUID(), review.order()).join().success()
                        && !a.retry(player, review.order(), "torch", 3).join().success()
                        && !b.retry(player, review.order(), id, 2).join().success()
                        && !a.purchase(player, "torch", 3, review.order(), null).join().success()
                        && balance(account, player) == 1000,
                "caller cannot replace reviewed player, item or quantity");
        for (String mutation :
                List.of(
                        "revision=revision+1",
                        "unit_price=unit_price+1",
                        "expires_at=TIMESTAMPADD(MINUTE,-1,CURRENT_TIMESTAMP(6))")) {
            var stale = a.review(player, product.id(), 3, product.revision()).join();
            db.transaction(
                            c -> {
                                try (var update =
                                        c.prepareStatement(
                                                "UPDATE shop_review SET "
                                                        + mutation
                                                        + " WHERE order_id=?")) {
                                    update.setBytes(1, AccountService.uuidBytes(stale.order()));
                                    update.executeUpdate();
                                }
                                return null;
                            })
                    .join();
            check(
                    !b.confirm(player, stale.order()).join().success()
                            && balance(account, player) == 1000,
                    "review price, revision and expiry are authoritative");
        }
        var first = a.confirm(player, review.order());
        var second = b.confirm(player, review.order());
        check(
                first.join().success()
                        && second.join().success()
                        && b.retry(player, review.order(), id, 3).join().success()
                        && balance(account, player) == 940
                        && count(db, player, "SHOP_BUY") == 1,
                "concurrent confirmation and cross-server replay charge once");
        check(
                !b.retry(player, UUID.randomUUID(), id, 3).join().success()
                        && balance(account, player) == 940,
                "unknown order is never charged as a fresh purchase");
        check(
                !b.orderStatus(UUID.randomUUID(), review.order()).join().contains("已支付")
                        && b.orderStatus(player, review.order()).join().contains("已支付 60"),
                "owner-only order lookup");
        var inventory = new java.util.ArrayList<ItemStack>();
        for (int slot = 0; slot < 36; slot++) inventory.add(new ItemStack(Items.STONE, 64));
        var prototype = new ItemStack(Items.BREAD);
        var mailbox = new DeliveryService(db);
        var full = mailbox.reserve(player).join();
        check(
                full.count() == review.items()
                        && full.count() >= 3
                        && !DeliveryInventory.hasRoom(inventory, prototype)
                        && DeliveryInventory.insert(inventory, prototype, full.count()) == 0
                        && mailbox.complete(full, null, 0).join(),
                "full inventory preserves the entire delivery");
        inventory.set(0, new ItemStack(Items.BREAD, 63));
        var named = new ItemStack(Items.BREAD, 1);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("reserved"));
        inventory.set(1, named);
        var partial = mailbox.reserve(player).join();
        var token = UUID.randomUUID();
        check(
                mailbox.beginHandoff(partial, token).join()
                        && !mailbox.complete(partial, null, 0).join()
                        && !mailbox.complete(partial, UUID.randomUUID(), 1).join(),
                "handoff requires the exact generation");
        int inserted = DeliveryInventory.insert(inventory, prototype, partial.count());
        check(
                inserted == 1
                        && named.getCount() == 1
                        && mailbox.complete(partial, token, inserted).join(),
                "partial insertion preserves existing stack components");
        var restarted = new DeliveryService(db);
        var left = restarted.reserve(player).join();
        check(
                left.count() == full.count() - 1 && left.id().equals(full.id()),
                "new backend resumes only the undispatched remainder");
        var timeout = UUID.randomUUID();
        check(
                restarted.beginHandoff(left, timeout).join()
                        && !mailbox.resolve(timeout, 0).join().startsWith("已核对"),
                "live handoff cannot be manually released");
        db.transaction(
                        c -> {
                            try (var update =
                                    c.prepareStatement(
                                            "UPDATE reward_delivery SET"
                                                + " lease_until=TIMESTAMPADD(MINUTE,-1,CURRENT_TIMESTAMP(6))"
                                                + " WHERE delivery_id=?")) {
                                update.setBytes(1, AccountService.uuidBytes(left.id()));
                                update.executeUpdate();
                            }
                            return null;
                        })
                .join();
        check(
                mailbox.reserve(player).join() == null
                        && mailbox.pending(player).join().contains(timeout.toString())
                        && a.orderStatus(player, review.order())
                                .join()
                                .contains(timeout.toString()),
                "lost acknowledgement is visible and never auto-replayed");
        check(
                mailbox.review(1, null).join().contains(timeout.toString())
                        && !mailbox.resolve(timeout, full.count()).join().startsWith("已核对")
                        && mailbox.resolve(timeout, 1).join().startsWith("已核对")
                        && restarted.resolve(timeout, 0).join().startsWith("已处理")
                        && restarted.review(1, timeout).join().contains("本次 1")
                        && !mailbox.review(1, null).join().contains(timeout.toString()),
                "one bounded operator reconciliation");
        var last = restarted.reserve(player).join();
        inventory.set(2, ItemStack.EMPTY);
        var finalToken = UUID.randomUUID();
        check(
                last.count() == full.count() - 2
                        && restarted.beginHandoff(last, finalToken).join()
                        && DeliveryInventory.insert(inventory, prototype, last.count())
                                == last.count()
                        && restarted.complete(last, finalToken, last.count()).join()
                        && mailbox.reserve(player).join() == null
                        && a.orderStatus(player, review.order()).join().contains("全部领取"),
                "remainder completes exactly once");
    }

    private static void checkMailbox(DatabaseService db, UUID player) {
        var firstServer = new DeliveryService(db);
        var secondServer = new DeliveryService(db);
        var abandoned = firstServer.reserve(player).join();
        check(
                abandoned != null && secondServer.reserve(player).join() == null,
                "lease blocks concurrent delivery");
        check(
                abandoned.fresh(abandoned.started())
                        && !abandoned.fresh(abandoned.started() + 120_000_000_000L),
                "stalled delivery expires before inventory access");
        check(firstServer.complete(abandoned, null, 0).join(), "release offline claim");
        var live = secondServer.reserve(player).join();
        check(
                live != null && live.id().equals(abandoned.id()),
                "reconnect need not wait two minutes");
        var stale =
                new DeliveryService.Delivery(
                        live.id(),
                        live.itemId(),
                        live.count(),
                        live.lease().minusMinutes(3),
                        live.started());
        check(
                !firstServer.beginHandoff(stale, UUID.randomUUID()).join()
                        && !firstServer.complete(stale, null, 0).join(),
                "stale receipt cannot confirm or cancel the current delivery");
        UUID token = UUID.randomUUID();
        check(
                secondServer.beginHandoff(live, token).join()
                        && secondServer.complete(live, token, live.count()).join()
                        && !secondServer.complete(live, token, live.count()).join(),
                "receipt changes state once");
        check(
                firstServer.reserve(player).join() == null,
                "completed delivery removed from pending");
    }

    private static void checkDelayedCheckins(
            DatabaseService db, ServerConfig config, AccountService accounts) {
        var daily = new CheckinService(db, config);
        check(
                daily.sampleDue(0)
                        && !daily.sampleDue(59_999)
                        && daily.sampleDue(60_000)
                        && daily.sampleDue(120_000),
                "sample every minute independent of completion");
        check(
                daily.sampleDue(90_000) && !daily.sampleDue(149_999) && daily.sampleDue(150_000),
                "sampling follows clock rollback");
        UUID player = UUID.randomUUID();
        accounts.registerPlayer(player, "ClockTester").join();
        var first = LocalDate.of(2026, 7, 6);
        var reversed = new java.util.LinkedHashMap<CheckinService.Key, Integer>();
        int expected = 0;
        for (int i = 4; i >= 0; i--) {
            reversed.put(
                    new CheckinService.Key(player, first.plusDays(i)),
                    config.rewards.dailyRequiredSeconds);
            expected += config.rewards.dailyCycleRewards[i];
        }
        check(
                daily.persist(reversed).join().size() == 5,
                "reverse-ordered catch-up must not lose rewards");
        check(daily.persist(reversed).join().isEmpty(), "already paid calendar days");
        check(
                count(db, player, "CHECK_IN") == 5 && balance(accounts, player) == expected,
                "consecutive cycle during recovery");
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
        clock.joined(player, start);
        clock.left(player, start - 10_000);
        clock.joined(player, start + 20_000);
        check(
                clock.left(player, start + 21_000).values().stream()
                                .mapToInt(Integer::intValue)
                                .sum()
                        == 1,
                "clock rollback must not retain a disconnected player's cursor");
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
