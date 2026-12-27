package cn.contribution.profile;

import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.account.AccountService;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;
import cn.contribution.shop.Cosmetic;
import cn.contribution.title.TitleService;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.serialization.JsonOps;

import io.netty.buffer.Unpooled;

import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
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

public final class ProfileChecks {
    private final UUID host = UUID.randomUUID();
    private final UUID visitor = UUID.randomUUID();
    private final UUID third = UUID.randomUUID();
    private final DatabaseService db;
    private final ProfileService first, second;
    private final AccountService accounts;

    private ProfileChecks(DatabaseService db, ServerConfig config) {
        this.db = db;
        first = new ProfileService(db, config);
        var secondary = new ServerConfig();
        secondary.mainServer = false;
        secondary.serverId = "satellite";
        second = new ProfileService(db, secondary);
        accounts = new AccountService(db, config.serverId);
        accounts.registerPlayer(host, "Builder").join();
        accounts.registerPlayer(visitor, "Visitor").join();
        accounts.registerPlayer(third, "Third").join();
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
        var cfg = new ServerConfig();
        cfg.database.mode = "embedded";
        cfg.databaseThreads = 3;
        var path = Files.createTempDirectory(Path.of("build"), "profiles-").resolve("contribution");
        try (var db = new DatabaseService(cfg, path)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "migrations");
            var tests = new ProfileChecks(db, cfg);
            tests.privacy();
            tests.votes();
            tests.messages();
            tests.migration();
        }
        System.out.println("PROFILES_PASS");
    }

    private static void commands() {
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        ProfileCommands.register(dispatcher);
        for (var p : List.of(PermissionSet.NO_PERMISSIONS, PermissionSet.ALL_PERMISSIONS)) {
            var source =
                    new CommandSourceStack(
                            CommandSource.NULL,
                            Vec3.ZERO,
                            Vec2.ZERO,
                            null,
                            p,
                            Component.literal("test"),
                            null);
            for (String cmd :
                    List.of(
                            "profile",
                            "profile Visitor",
                            "profile view help",
                            "profile album Builder missing 2",
                            "profile settings album on",
                            "profile post Builder 你好，欢迎来参观新建的工厂！",
                            "profile react Builder question",
                            "profile remove 42",
                            "profile erase 42",
                            "profile admin mute Visitor")) {
                var parsed = dispatcher.parse(cmd, source);
                boolean allowed =
                        !cmd.startsWith("profile admin") || p == PermissionSet.ALL_PERMISSIONS;
                check(
                        (!parsed.getReader().canRead() && parsed.getContext().getCommand() != null)
                                == allowed,
                        "permissions " + cmd);
            }
        }
    }

    private void privacy() {
        check(first.page(host, "Missing", 1).join() == null, "unknown");
        check(first.page(host, "@a", 1).join() == null, "selectors rejected");
        var me = first.page(host, null, 1).join();
        var guest = second.page(visitor, "buiLder", 1).join();
        check(
                me.self() && me.stats() != null && !me.shared() && guest.stats() == null,
                "owner-only totals");
        check(second.album(visitor, "Builder", "all").join() == null, "private collection");
        check(
                !wire(ProfileDialogs.home(guest)).contains("profile album Builder"),
                "private command hidden");
        check(wire(ProfileDialogs.home(me)).contains("profile album Builder"), "owner albums");
        check(
                me.posts().isEmpty()
                        && wire(ProfileDialogs.posts(me, host, false)).contains("profile settings"),
                "empty owner message board has an action");
        wire(ProfileDialogs.settings(me));
        wire(ProfileDialogs.sign(me));
        wire(ProfileDialogs.write(guest));
        wire(ProfileDialogs.find());
        check(!first.signature(host, "x\n/pardon someone").join().ok(), "control character");
        check(!first.signature(host, "x".repeat(65)).join().ok(), "signature limit");
        check(first.signature(host, "工厂转速正常").join().ok(), "set tagline");
        check(
                second.page(visitor, "Builder", 1).join().tagline().equals("工厂转速正常"),
                "shared tagline");
        var titles = new TitleService(db);
        check(
                titles.administer("Builder", "mentor", true).join().success()
                        && titles.equip(host, "mentor").join().success(),
                "worn title");
        check(
                second.page(visitor, "Builder", 1).join().title().equals("萌新引路人"),
                "voluntary display");
        db.transaction(
                        c -> {
                            var item =
                                    Cosmetic.catalog().values().stream()
                                            .filter(Cosmetic::skin)
                                            .findFirst()
                                            .orElseThrow();
                            try (var q =
                                    c.prepareStatement(
                                            "INSERT INTO"
                                                + " player_cosmetic(player_uuid,cosmetic_key,receipt_id,unlocked_at)"
                                                + " VALUES(?,?,?,CURRENT_TIMESTAMP(6))")) {
                                q.setBytes(1, uuidBytes(host));
                                q.setString(2, item.key());
                                q.setBytes(3, uuidBytes(UUID.randomUUID()));
                                q.executeUpdate();
                            }
                            return null;
                        })
                .join();
        var album = first.album(host, null, "all").join();
        check(
                album.visible().size() == 202
                        && album.visible().stream().filter(ProfileAlbum.Item::available).count()
                                == 2,
                "deduplicated titles and cosmetics");
        String index = wire(ProfileDialogs.album(album, 1));
        check(
                index.contains("stock album Builder")
                        && index.contains("chronicle tickets Builder")
                        && index.contains("profile album Builder medals"),
                "memorabilia");
        check(first.setting(host, "album", true).join().ok(), "publish collection");
        for (var category : ProfileAlbum.SECTIONS.keySet()) {
            var section = second.album(visitor, "Builder", category).join();
            check(section != null && !section.visible().isEmpty(), "visible section " + category);
            if ("elytra".equals(category))
                check(section.visible().size() == 10, "ten flight skins in the album");
            wire(ProfileDialogs.album(section, Integer.MAX_VALUE));
        }
        wire(ProfileDialogs.album(second.album(visitor, "Builder", "medals").join(), 1));
        check(
                second.album(visitor, "Builder", "missing").join().visible().size() == 200,
                "missing filter");
        check(
                second.album(visitor, "Builder", "owned").join().visible().size() == 2,
                "owned filter");
        check(
                first.setting(host, "album", false).join().ok()
                        && second.album(visitor, "Builder", "medals").join() == null,
                "old route checked");
        check(titles.administer("Builder", "mentor", false).join().success(), "revoke");
        check(second.page(visitor, "Builder", 1).join().title().isBlank(), "stale title hidden");
    }

    private void votes() {
        check(!first.react(host, "Builder", "like").join().ok(), "self voting");
        check(!first.react(visitor, "Builder", "invalid").join().ok(), "unknown vote");
        CompletableFuture.allOf(
                        first.react(visitor, "Builder", "like"),
                        second.react(visitor, "Builder", "dislike"))
                .join();
        var counts = first.page(visitor, "Builder", 1).join().ratings();
        check(counts.likes() + counts.dislikes() == 1, "single reaction by player across nodes");
        first.react(visitor, "Builder", "question").join();
        second.react(visitor, "Builder", "question").join();
        first.react(third, "Builder", "like").join();
        var current = second.page(visitor, "Builder", 1).join();
        check(
                current.ratings().equals(new ProfileService.Ratings(1, 0, 1, "question")),
                "replace and retry");
        check(
                wire(ProfileDialogs.home(current)).contains("/profile react Builder off"),
                "cancel by selected button");
        check(first.react(visitor, "Builder", "off").join().ok(), "cancel");
        check(
                second.page(visitor, "Builder", 1).join().ratings().questions() == 0,
                "question removed");
    }

    private void messages() {
        for (String text :
                List.of(" ", "§c文字", "x".repeat(121), "a\r\n/stop", "a\u202eb", "a\u0000b")) {
            check(!first.post(visitor, "Builder", text).join().ok(), "invalid text");
        }
        check(!first.post(host, "Builder", "hi").join().ok(), "self post");
        check(first.setting(host, "comments", false).join().ok(), "close wall");
        check(!second.post(visitor, "Builder", "hi").join().ok(), "write to closed wall");
        first.setting(host, "comments", true).join();
        var a = first.post(visitor, "Builder", "钻石厂 /stop $(text)");
        var b = second.post(visitor, "Builder", "钻石厂 /stop $(text)");
        CompletableFuture.allOf(a, b).join();
        check(a.join().ok() != b.join().ok(), "one post in cooldown");
        var guest = second.page(visitor, "Builder", 1).join();
        check(guest.posts().size() == 1, "one post");
        long number = guest.posts().getFirst().number();
        String wire = wire(ProfileDialogs.posts(guest, visitor, false));
        check(
                wire.contains("钻石厂 /stop $(text)") && wire.contains("profile remove " + number),
                "literal user text");
        check(
                !wire(ProfileDialogs.posts(guest, third, false)).contains("profile remove"),
                "unrelated user");
        check(!second.remove(third, number, false).join().ok(), "delete denied");
        check(second.remove(visitor, number, false).join().ok(), "author delete");
        check(
                !first.post(visitor, "Third", "again").join().ok(),
                "cooldown survives deletion and server change");
        first.signature(third, "test").join();
        check(second.mute("Third", true).join().ok(), "admin mute");
        check(
                !first.post(third, "Builder", "test").join().ok()
                        && !second.react(third, "Builder", "like").join().ok(),
                "moderated");
        check(first.page(visitor, "Third", 1).join().tagline().isBlank(), "signature cleared");
        check(
                first.mute("Third", false).join().ok()
                        && second.post(third, "Builder", "hello").join().ok(),
                "admin unmute");
        check(
                first.remove(
                                host,
                                second.page(host, null, 1).join().posts().getFirst().number(),
                                false)
                        .join()
                        .ok(),
                "host delete");
        for (int i = 0; i < 6; i++) {
            var id = UUID.randomUUID();
            accounts.registerPlayer(id, "Guest" + i).join();
            check(first.post(id, "Builder", "留念 " + i).join().ok(), "pagination fixture");
        }
        var one = first.page(host, null, 1).join();
        var two = first.page(host, null, 2).join();
        check(
                one.more() && one.posts().size() == 5 && !two.more() && two.posts().size() == 1,
                "page boundaries");
        check(
                second.remove(third, two.posts().getFirst().number(), true).join().ok(),
                "moderator delete");
        wire(ProfileDialogs.remove(123));
    }

    private void migration() {
        UUID next = UUID.randomUUID();
        accounts.registerPlayer(next, "NewBuilder").join();
        check(first.post(host, "Visitor", "竣工").join().ok(), "host as author");
        check(first.react(host, "Visitor", "dislike").join().ok(), "host as voter");
        db.transaction(
                        c -> {
                            check(
                                    ProfileService.hasIdentity(c, host)
                                            && !ProfileService.hasIdentity(c, next),
                                    "destination status");
                            ProfileService.moveIdentity(c, host, next);
                            check(
                                    !ProfileService.hasIdentity(c, host)
                                            && ProfileService.hasIdentity(c, next),
                                    "ownership moved");
                            return null;
                        })
                .join();
        var me = second.page(next, null, 1).join();
        check(
                me.tagline().equals("工厂转速正常")
                        && me.posts().size() == 5
                        && me.ratings().likes() == 1,
                "wall migration");
        var other = first.page(next, "Visitor", 1).join();
        check(
                other.ratings().mine().equals("dislike")
                        && other.posts().getFirst().author().id().equals(next),
                "author migration");
    }

    private static String wire(Dialog dialog) {
        var data = Dialog.DIRECT_CODEC.encodeStart(JsonOps.INSTANCE, dialog).getOrThrow();
        Dialog.DIRECT_CODEC.parse(JsonOps.INSTANCE, data).getOrThrow();
        var buffer = Unpooled.buffer();
        try {
            Dialog.CONTEXT_FREE_STREAM_CODEC.encode(buffer, dialog);
            Dialog.CONTEXT_FREE_STREAM_CODEC.decode(buffer);
        } finally {
            buffer.release();
        }
        return data.toString();
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
}
