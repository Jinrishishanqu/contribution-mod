package cn.contribution.title;

import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.account.AccountIdentityService;
import cn.contribution.account.AccountService;
import cn.contribution.config.RewardConfig;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;
import cn.contribution.reward.DeliveryService;
import cn.contribution.shop.Cosmetic;
import cn.contribution.shop.ShopCatalog;
import cn.contribution.shop.ShopService;
import cn.contribution.ui.ShopDialogs;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.serialization.JsonOps;

import io.netty.buffer.Unpooled;

import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Vanilla wire format, command permissions, legacy shop ownership and cross-session eligibility.
 */
public final class TitleChecks {
    private final UUID player = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private final DatabaseService db;
    private final AccountService accounts;
    private final TitleService first;
    private final TitleService second;
    private final ShopService shop;

    private TitleChecks(DatabaseService db, ServerConfig config) {
        this.db = db;
        accounts = new AccountService(db, config.serverId);
        first = new TitleService(db);
        second = new TitleService(db);
        shop = new ShopService(db, config);
    }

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
        commands();
        labels();
        ServerConfig config = new ServerConfig();
        config.database.mode = "embedded";
        config.databaseThreads = 2;
        Path path = Files.createTempDirectory(Path.of("build"), "titles-").resolve("contribution");
        try (var db = new DatabaseService(config, path)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "title migrations");
            var tests = new TitleChecks(db, config);
            tests.eligibility();
            tests.ranking();
            tests.shop();
            tests.admin();
        }
        System.out.println("TITLES_PASS");
    }

    private static void labels() {
        cn.contribution.client.ClientTitleLabelChecks.run();
        var who = UUID.randomUUID();
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            for (var name : List.of("", "开荒先遣队", "萌新引路人")) {
                var payload = new TitleLabelPayload(who, name);
                TitleLabelPayload.CODEC.encode(buffer, payload);
                check(
                        TitleLabelPayload.CODEC.decode(buffer).equals(payload)
                                && !buffer.isReadable(),
                        "bounded name tag update");
            }
            var team = TitleNameplates.temporaryTeam(who, "Alice", "萌新引路人");
            var packet = ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team, true);
            check(
                    packet.getPlayers().size() == 1
                            && packet.getPlayers().contains("Alice")
                            && team.getPlayerPrefix().getString().equals("「萌新引路人」 ")
                            && !team.canSeeFriendlyInvisibles()
                            && team.getScoreboard().getPlayerTeam("Alice") == null,
                    "vanilla prefix uses detached metadata only");
        } finally {
            buffer.release();
        }
    }

    private static void commands() {
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        TitleCommands.register(dispatcher);
        for (var permission :
                List.of(PermissionSet.NO_PERMISSIONS, PermissionSet.ALL_PERMISSIONS)) {
            var source =
                    new CommandSourceStack(
                            CommandSource.NULL,
                            Vec3.ZERO,
                            Vec2.ZERO,
                            null,
                            permission,
                            Component.literal("test"),
                            null);
            for (String cmd :
                    List.of(
                            "honor",
                            "honor help",
                            "honor list 2",
                            "honor owned",
                            "honor detail mentor",
                            "honor equip inventor",
                            "honor clear",
                            "honor card",
                            "honor card Brewer",
                            "honor admin",
                            "honor admin grant Brewer mentor",
                            "honor admin revoke Brewer mentor",
                            "honor list 0")) {
                var parsed = dispatcher.parse(cmd, source);
                boolean valid =
                        !parsed.getReader().canRead() && parsed.getContext().getCommand() != null;
                boolean allowed =
                        !cmd.endsWith(" 0")
                                && (!cmd.contains("admin")
                                        || permission == PermissionSet.ALL_PERMISSIONS);
                check(valid == allowed, "permissions and syntax " + cmd);
            }
        }
        check(dispatcher.getRoot().getChild("title") == null, "vanilla title command untouched");
    }

    private void eligibility() {
        accounts.registerPlayer(player, "Brewer").join();
        var fresh = first.board(player).join();
        check(
                fresh.current() == null
                        && fresh.entries().stream().noneMatch(TitleService.Status::available),
                "no free rank for zero income");
        check(json(TitleDialogs.list(fresh, true, 1)).contains("/honor list"), "empty collection");
        check(json(TitleDialogs.list(fresh, false, 1)).contains("/honor list 2"), "pagination");
        check(
                !json(TitleDialogs.list(fresh, false, Integer.MAX_VALUE)).contains("下一页"),
                "clamped page");
        for (var status : fresh.entries()) {
            var entry = status.title();
            check(
                    DeliveryService.findItem(entry.display().icon()) != null,
                    "registered icon " + entry.key());
            check(
                    !json(TitleDialogs.detail(fresh, entry.key())).contains("/honor equip "),
                    "locked " + entry.key());
        }
        check(
                !first.equip(player, "spark").join().success()
                        && !first.equip(player, "shop_sleep").join().success()
                        && !first.equip(player, "invented").join().success(),
                "forged selections rejected");
        income(player, 50);
        sql(
                "INSERT INTO player_activity_stats"
                    + " (player_uuid,player_name,player_name_normalized,total_placed,total_mined,updated_at)"
                    + " VALUES (?,'Brewer','brewer',4096,16383,CURRENT_TIMESTAMP(6))",
                player);
        sql(
                "INSERT INTO player_activity_credit (player_uuid,earned_units) VALUES (?,199999)",
                player);
        sql(
                "INSERT INTO player_industry_stats (player_uuid,industry_id,development,updated_at)"
                        + " VALUES (?,'contribution:technology_magic',1024,CURRENT_TIMESTAMP(6))",
                player);
        var board = first.board(player).join();
        check(
                board.find("spark").available() && !board.find("shulker").available(),
                "absolute income threshold at zero balance");
        check(
                board.find("scaffold").available() && !board.find("shaft").available(),
                "individual block totals");
        check(
                board.find("pulse_master").available() && !board.find("factory").available(),
                "industry identity");
        check(!board.find("pulse").available(), "fraction not rounded up");
        sql("UPDATE player_activity_credit SET earned_units=200000 WHERE player_uuid=?", player);
        check(first.board(player).join().find("pulse").available(), "whole credits");
        check(
                json(TitleDialogs.detail(board, "spark")).contains("/honor equip spark"),
                "eligible action");
        check(first.equip(player, "spark").join().success(), "absolute equip");
        check(second.card(player).join().name().equals("第一粒红石"), "shared card");
        check(
                shop.showcase(player).join().equals(List.of(second.card(player).join())),
                "shared exhibit");
        check(
                !second.equip(player, "mentor").join().success()
                        && first.board(player).join().current().active(),
                "failed equip preserves old title");
        var exhibit = json(ShopDialogs.showcaseDialog("Brewer", shop.showcase(player).join()));
        check(
                exhibit.contains("第一粒红石") && !exhibit.contains("历史总收入"),
                "public presentation hides progress");
    }

    private void ranking() {
        check(first.equip(player, "summit").join().success(), "positive leader");
        var other = UUID.fromString("00000000-0000-0000-0000-000000000001");
        accounts.registerPlayer(other, "Builder").join();
        income(other, 50);
        var selected = second.board(player).join().current();
        check(!selected.active() && selected.progress() == 2, "UUID tie break");
        check(
                second.card(player).join() == null && shop.showcase(player).join().isEmpty(),
                "lost rank concealed on both surfaces");
        income(player, 51);
        check(second.card(player).join() != null, "rank restored");
        income(other, 52);
        check(second.clear(player).join().success(), "clear suspended choice");
        income(player, 53);
        check(second.card(player).join() == null, "cleared rank remains private");
    }

    private void shop() {
        db.transaction(
                        c -> {
                            ShopCatalog.seed(c, new RewardConfig.ShopOffer[0]);
                            ShopCatalog.seedWeaponSkins(c);
                            try (var q =
                                    c.prepareStatement(
                                            "INSERT INTO player_cosmetic"
                                                + " (player_uuid,cosmetic_key,receipt_id,unlocked_at,equipped)"
                                                + " VALUES (?,?,?,CURRENT_TIMESTAMP(6),TRUE)")) {
                                for (String key : List.of("vanity/sleep", "vanity/blast")) {
                                    q.setBytes(1, uuidBytes(player));
                                    q.setString(2, key);
                                    q.setBytes(3, uuidBytes(UUID.randomUUID()));
                                    q.executeUpdate();
                                }
                            }
                            return null;
                        })
                .join();
        var old = Cosmetic.catalog().get("vanity/sleep");
        check(
                second.card(player).join().equals(old)
                        && first.board(player).join().find("shop_sleep").active(),
                "old purchase already worn");
        long id =
                shop.offers(player).join().stream()
                        .filter(o -> old.equals(o.cosmetic()))
                        .findFirst()
                        .orElseThrow()
                        .id();
        first.equip(player, "spark").join();
        check(
                !shop.preview(player, id).join().equipped()
                        && shop.preview(player, id).join().owned(),
                "purchase retained");
        shop.equip(player, id, true).join();
        check(
                second.card(player).join().equals(old) && shop.showcase(player).join().size() == 2,
                "shop replaces title without hiding frame");
        CompletableFuture.allOf(first.equip(player, "spark"), shop.equip(player, id, true)).join();
        check(
                shop.showcase(player).join().stream().filter(i -> i.category().equals("称号")).count()
                        == 1,
                "one display after concurrent updates");
        check(
                db.transaction(
                                c -> {
                                    try (var q =
                                            c.prepareStatement(
                                                    "SELECT (SELECT COUNT(*) FROM"
                                                        + " player_title_equipment WHERE"
                                                        + " player_uuid=?) + (SELECT COUNT(*) FROM"
                                                        + " player_cosmetic WHERE player_uuid=? AND"
                                                        + " cosmetic_key='vanity/sleep' AND"
                                                        + " equipped=TRUE)")) {
                                        q.setBytes(1, uuidBytes(player));
                                        q.setBytes(2, uuidBytes(player));
                                        try (var r = q.executeQuery()) {
                                            return r.next() && r.getInt(1) == 1;
                                        }
                                    }
                                })
                        .join(),
                "one persisted selection");
        first.clear(player).join();
        check(
                shop.showcase(player)
                        .join()
                        .equals(List.of(Cosmetic.catalog().get("vanity/blast"))),
                "other categories remain");
        check(
                first.equip(player, "shop_sleep").join().success()
                        && shop.preview(player, id).join().equipped(),
                "reverse shop sync");
    }

    private void admin() {
        check(
                !first.administer("Brewer", "summit", true).join().success()
                        && !first.administer("Brewer", "shop_sleep", false).join().success()
                        && !first.administer("Nobody", "mentor", true).join().success(),
                "manual only, no missing account");
        check(
                first.administer("BREWER", "mentor", true).join().success(),
                "grant offline by normalized name");
        second.administer("Brewer", "mentor", true).join();
        check(
                second.board(player).join().find("mentor").available()
                        && first.card(player).join().key().equals("vanity/sleep"),
                "duplicate grant does not auto equip");
        check(first.equip(player, "mentor").join().success(), "manual equip");
        var replacement = UUID.randomUUID();
        new AccountIdentityService(db).migrate(player, replacement).join();
        check(
                first.card(player).join() == null
                        && second.board(replacement).join().find("mentor").active(),
                "UUID migration");
        check(
                second.administer("Brewer", "mentor", false).join().success()
                        && first.card(replacement).join() == null,
                "revoke removes worn title");
        second.administer("Brewer", "mentor", true).join();
        check(
                first.card(replacement).join() == null,
                "regrant never restores a revoked preference");
    }

    private void income(UUID id, int total) {
        sql("UPDATE contribution_account SET total_income=" + total + " WHERE player_uuid=?", id);
    }

    private void sql(String sql, UUID id) {
        db.transaction(
                        c -> {
                            try (var q = c.prepareStatement(sql)) {
                                q.setBytes(1, uuidBytes(id));
                                check(q.executeUpdate() == 1, "fixture row");
                            }
                            return null;
                        })
                .join();
    }

    private static String json(Dialog dialog) {
        var encoded = Dialog.DIRECT_CODEC.encodeStart(JsonOps.INSTANCE, dialog).getOrThrow();
        Dialog.DIRECT_CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        var buffer = Unpooled.buffer();
        try {
            Dialog.CONTEXT_FREE_STREAM_CODEC.encode(buffer, dialog);
            var decoded = Dialog.CONTEXT_FREE_STREAM_CODEC.decode(buffer);
            check(
                    decoded.common()
                            .title()
                            .getString()
                            .equals(dialog.common().title().getString()),
                    "vanilla dialog wire");
        } finally {
            buffer.release();
        }
        return encoded.toString();
    }

    private static void check(boolean result, String name) {
        if (!result) throw new AssertionError(name);
    }
}
