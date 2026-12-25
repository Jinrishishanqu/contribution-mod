package cn.contribution.profile;

import cn.contribution.command.RequestLimiter;
import cn.contribution.runtime.ContributionRuntime;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;
import java.util.function.Function;

public final class ProfileCommands {
    private static final Set<ServerPlayer> IN_FLIGHT =
            Collections.newSetFromMap(new WeakHashMap<>());
    private static final List<String> SECTIONS = sections();

    private ProfileCommands() {}

    private static List<String> sections() {
        var keys = new ArrayList<>(ProfileAlbum.SECTIONS.keySet());
        keys.addAll(List.of("all", "owned", "missing", "medals"));
        return List.copyOf(keys);
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = Commands.literal("profile").executes(ctx -> open(ctx.getSource()));
        root.then(name().executes(ProfileCommands::view));
        root.then(Commands.literal("view").then(name().executes(ProfileCommands::view)));
        root.then(Commands.literal("help").executes(ctx -> help(ctx.getSource())));
        root.then(
                Commands.literal("find")
                        .executes(ctx -> local(ctx.getSource(), ProfileDialogs.find())));
        root.then(album());
        root.then(
                Commands.literal("settings")
                        .executes(ctx -> own(ctx.getSource(), ProfileDialogs::settings))
                        .then(switches("album"))
                        .then(switches("comments")));
        root.then(
                Commands.literal("edit")
                        .executes(ctx -> own(ctx.getSource(), ProfileDialogs::sign)));
        root.then(
                Commands.literal("sign")
                        .then(
                                text().executes(
                                                ctx ->
                                                        signature(
                                                                ctx.getSource(),
                                                                string(ctx, "text")))));
        root.then(Commands.literal("clear").executes(ctx -> signature(ctx.getSource(), "")));
        root.then(
                Commands.literal("posts")
                        .then(
                                name().executes(ctx -> posts(ctx, 1))
                                        .then(
                                                Commands.argument(
                                                                "page",
                                                                IntegerArgumentType.integer(
                                                                        1, ProfileService.MAX_PAGE))
                                                        .executes(
                                                                ctx ->
                                                                        posts(
                                                                                ctx,
                                                                                IntegerArgumentType
                                                                                        .getInteger(
                                                                                                ctx,
                                                                                                "page"))))));
        root.then(
                Commands.literal("write")
                        .then(
                                name().executes(
                                                ctx ->
                                                        request(
                                                                ctx.getSource(),
                                                                (svc, id) ->
                                                                        svc.page(
                                                                                id,
                                                                                string(ctx, "name"),
                                                                                1),
                                                                ProfileDialogs::write))));
        root.then(
                Commands.literal("post")
                        .then(
                                name().then(
                                                text().executes(
                                                                ctx ->
                                                                        change(
                                                                                ctx.getSource(),
                                                                                (svc, id) ->
                                                                                        svc.post(
                                                                                                id,
                                                                                                string(
                                                                                                        ctx,
                                                                                                        "name"),
                                                                                                string(
                                                                                                        ctx,
                                                                                                        "text")))))));
        root.then(
                Commands.literal("react")
                        .then(
                                name().then(
                                                Commands.argument("kind", StringArgumentType.word())
                                                        .suggests(
                                                                (ctx, b) ->
                                                                        SharedSuggestionProvider
                                                                                .suggest(
                                                                                        List.of(
                                                                                                "like",
                                                                                                "dislike",
                                                                                                "question",
                                                                                                "off"),
                                                                                        b))
                                                        .executes(ProfileCommands::react))));
        root.then(
                Commands.literal("remove")
                        .then(
                                Commands.argument("id", LongArgumentType.longArg(1))
                                        .executes(
                                                ctx ->
                                                        local(
                                                                ctx.getSource(),
                                                                ProfileDialogs.remove(
                                                                        LongArgumentType.getLong(
                                                                                ctx, "id"))))));
        root.then(
                Commands.literal("erase")
                        .then(
                                Commands.argument("id", LongArgumentType.longArg(1))
                                        .executes(ProfileCommands::erase)));
        root.then(
                Commands.literal("admin")
                        .requires(Commands.hasPermission(Commands.LEVEL_ADMINS))
                        .then(moderate("mute", true))
                        .then(moderate("unmute", false)));
        dispatcher.register(root);
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> name() {
        return Commands.argument("name", StringArgumentType.word())
                .suggests(
                        (ctx, b) ->
                                SharedSuggestionProvider.suggest(
                                        ctx.getSource().getOnlinePlayerNames(), b));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> text() {
        return Commands.argument("text", StringArgumentType.greedyString());
    }

    private static String string(CommandContext<CommandSourceStack> ctx, String key) {
        return StringArgumentType.getString(ctx, key);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> album() {
        var section =
                Commands.argument("section", StringArgumentType.word())
                        .suggests((ctx, b) -> SharedSuggestionProvider.suggest(SECTIONS, b))
                        .executes(
                                ctx ->
                                        album(
                                                ctx.getSource(),
                                                string(ctx, "name"),
                                                string(ctx, "section"),
                                                1))
                        .then(
                                Commands.argument("page", IntegerArgumentType.integer(1))
                                        .executes(
                                                ctx ->
                                                        album(
                                                                ctx.getSource(),
                                                                string(ctx, "name"),
                                                                string(ctx, "section"),
                                                                IntegerArgumentType.getInteger(
                                                                        ctx, "page"))));
        return Commands.literal("album")
                .executes(ctx -> album(ctx.getSource(), null, "all", 1))
                .then(
                        name().executes(
                                        ctx ->
                                                album(
                                                        ctx.getSource(),
                                                        string(ctx, "name"),
                                                        "all",
                                                        1))
                                .then(section));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> switches(String key) {
        return Commands.literal(key)
                .then(
                        Commands.literal("on")
                                .executes(
                                        ctx ->
                                                change(
                                                        ctx.getSource(),
                                                        (s, id) -> s.setting(id, key, true))))
                .then(
                        Commands.literal("off")
                                .executes(
                                        ctx ->
                                                change(
                                                        ctx.getSource(),
                                                        (s, id) -> s.setting(id, key, false))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> moderate(
            String action, boolean muted) {
        return Commands.literal(action)
                .then(
                        name().executes(
                                        ctx -> {
                                            var src = ctx.getSource();
                                            String name = string(ctx, "name");
                                            if (src.getPlayer() != null)
                                                return change(src, (s, id) -> s.mute(name, muted));
                                            if (!RequestLimiter.allow(src))
                                                return fail(src, "操作过快，请稍候。");
                                            var service = ContributionRuntime.profiles();
                                            if (service == null) return fail(src, "主页服务尚未就绪。");
                                            var server = src.getServer();
                                            service.mute(name, muted)
                                                    .whenComplete(
                                                            (result, error) ->
                                                                    server.execute(
                                                                            () -> {
                                                                                if (error != null)
                                                                                    fail(
                                                                                            src,
                                                                                            "操作结果未确认，请稍后核对。");
                                                                                else if (!result
                                                                                        .ok())
                                                                                    fail(
                                                                                            src,
                                                                                            result
                                                                                                    .message());
                                                                                else
                                                                                    src.sendSuccess(
                                                                                            () ->
                                                                                                    Component
                                                                                                            .literal(
                                                                                                                    result
                                                                                                                            .message()),
                                                                                            false);
                                                                            }));
                                            return 1;
                                        }));
    }

    private static int help(CommandSourceStack source) {
        source.sendSuccess(
                () ->
                        Component.literal(
                                "/profile [玩家名]  查看个人主页，可访问离线玩家\n"
                                        + "/profile find  查找玩家   /profile settings  设置签名和公开范围\n"
                                        + "/profile album  收藏图鉴   /profile posts <玩家名>  留言板\n"
                                        + "/profile write <玩家名>  写公开留言   /profile react <玩家名>"
                                        + " like|dislike|question|off  表态"),
                false);
        return 1;
    }

    public static int open(CommandSourceStack src) {
        return own(src, ProfileDialogs::home);
    }

    private static int own(CommandSourceStack src, Function<ProfileService.Page, Dialog> render) {
        return request(src, (s, id) -> s.page(id, null, 1), render);
    }

    private static int view(CommandContext<CommandSourceStack> ctx) {
        return request(
                ctx.getSource(),
                (s, id) -> s.page(id, string(ctx, "name"), 1),
                ProfileDialogs::home);
    }

    private static int album(CommandSourceStack src, String name, String section, int page) {
        if (!SECTIONS.contains(section)) return fail(src, "未知图鉴分类，请用 Tab 选择。");
        return request(
                src, (s, id) -> s.album(id, name, section), a -> ProfileDialogs.album(a, page));
    }

    private static int signature(CommandSourceStack src, String text) {
        return change(src, (s, id) -> s.signature(id, text));
    }

    private static int posts(CommandContext<CommandSourceStack> ctx, int page) {
        var src = ctx.getSource();
        if (src.getPlayer() == null) return help(src);
        var viewer = src.getPlayer().getUUID();
        boolean admin = Commands.hasPermission(Commands.LEVEL_ADMINS).test(src);
        return request(
                src,
                (s, id) -> s.page(id, string(ctx, "name"), page),
                p -> ProfileDialogs.posts(p, viewer, admin));
    }

    private static int react(CommandContext<CommandSourceStack> ctx) {
        String name = string(ctx, "name"), kind = string(ctx, "kind");
        return request(
                ctx.getSource(),
                (s, id) ->
                        s.react(id, name, kind)
                                .thenCompose(
                                        r -> {
                                            if (!r.ok())
                                                return CompletableFuture.completedFuture(
                                                        new Response(r, null));
                                            return s.page(id, name, 1)
                                                    .thenApply(p -> new Response(r, p));
                                        }),
                v ->
                        v.page() == null
                                ? ProfileDialogs.result(v.receipt())
                                : ProfileDialogs.home(v.page()));
    }

    private record Response(ProfileService.Result receipt, ProfileService.Page page) {}

    private static int erase(CommandContext<CommandSourceStack> ctx) {
        boolean admin = Commands.hasPermission(Commands.LEVEL_ADMINS).test(ctx.getSource());
        long post = LongArgumentType.getLong(ctx, "id");
        return change(ctx.getSource(), (s, id) -> s.remove(id, post, admin));
    }

    private static int change(
            CommandSourceStack src,
            BiFunction<ProfileService, UUID, CompletableFuture<ProfileService.Result>> action) {
        return request(src, action, ProfileDialogs::result);
    }

    private static int local(CommandSourceStack src, Dialog dialog) {
        if (src.getPlayer() == null) return help(src);
        if (!RequestLimiter.allow(src)) return fail(src, "操作过快，请稍候。");
        src.getPlayer()
                .openDialog(
                        Holder.direct(
                                cn.contribution.ui.DialogLinks.prepare(src.getPlayer(), dialog)));
        return 1;
    }

    private static int fail(CommandSourceStack src, String reason) {
        src.sendFailure(Component.literal(reason));
        return 0;
    }

    private static <T> int request(
            CommandSourceStack src,
            BiFunction<ProfileService, UUID, CompletableFuture<T>> action,
            Function<T, Dialog> render) {
        var player = src.getPlayer();
        if (player == null) return help(src);
        if (!RequestLimiter.allow(src)) return fail(src, "操作过快，请稍候。");
        var service = ContributionRuntime.profiles();
        if (service == null) return fail(src, "主页服务尚未就绪。");
        if (!IN_FLIGHT.add(player)) return fail(src, "上一次主页操作仍在处理。");
        var server = src.getServer();
        try {
            action.apply(service, player.getUUID())
                    .whenComplete(
                            (result, error) ->
                                    server.execute(
                                            () -> {
                                                IN_FLIGHT.remove(player);
                                                if (player.hasDisconnected()
                                                        || server.getPlayerList()
                                                                        .getPlayer(player.getUUID())
                                                                != player) return;
                                                if (error != null) fail(src, "操作结果未确认，请刷新主页后核对。");
                                                else
                                                    player.openDialog(
                                                            Holder.direct(
                                                                    cn.contribution.ui.DialogLinks
                                                                            .prepare(
                                                                                    player,
                                                                                    render.apply(
                                                                                            result))));
                                            }));
        } catch (RuntimeException e) {
            IN_FLIGHT.remove(player);
            return fail(src, "主页暂不可用，请稍候。");
        }
        return 1;
    }
}
