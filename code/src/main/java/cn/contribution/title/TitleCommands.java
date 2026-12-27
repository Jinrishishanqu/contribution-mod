package cn.contribution.title;

import cn.contribution.command.RequestLimiter;
import cn.contribution.runtime.ContributionRuntime;
import cn.contribution.title.TitleCatalog.Kind;
import cn.contribution.ui.DialogStyle;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.level.ServerPlayer;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** Distinct from vanilla /title. Cards are opt-in, read-only and visible to the requester only. */
public final class TitleCommands {
    private static final Set<ServerPlayer> PENDING = Collections.newSetFromMap(new WeakHashMap<>());

    private TitleCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(command());
    }

    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("honor")
                .executes(ctx -> open(ctx.getSource()))
                .then(Commands.literal("help").executes(ctx -> help(ctx.getSource(), false)))
                .then(pages("list", false))
                .then(pages("owned", true))
                .then(
                        Commands.literal("detail")
                                .then(
                                        key(false)
                                                .executes(
                                                        ctx ->
                                                                detail(
                                                                        ctx.getSource(),
                                                                        StringArgumentType
                                                                                .getString(
                                                                                        ctx,
                                                                                        "key")))))
                .then(
                        Commands.literal("equip")
                                .then(
                                        key(false)
                                                .executes(
                                                        ctx ->
                                                                change(
                                                                        ctx.getSource(),
                                                                        StringArgumentType
                                                                                .getString(
                                                                                        ctx,
                                                                                        "key")))))
                .then(Commands.literal("clear").executes(ctx -> change(ctx.getSource(), null)))
                .then(
                        Commands.literal("card")
                                .executes(
                                        ctx ->
                                                card(
                                                        ctx.getSource(),
                                                        ctx.getSource().getPlayerOrException()))
                                .then(
                                        Commands.argument("player", EntityArgument.player())
                                                .suggests(
                                                        (ctx, builder) ->
                                                                SharedSuggestionProvider.suggest(
                                                                        ctx.getSource()
                                                                                .getOnlinePlayerNames(),
                                                                        builder))
                                                .executes(
                                                        ctx ->
                                                                card(
                                                                        ctx.getSource(),
                                                                        EntityArgument.getPlayer(
                                                                                ctx, "player")))))
                .then(
                        Commands.literal("admin")
                                .requires(Commands.hasPermission(Commands.LEVEL_ADMINS))
                                .executes(ctx -> help(ctx.getSource(), true))
                                .then(administration("grant", true))
                                .then(administration("revoke", false)));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> pages(String branch, boolean owned) {
        return Commands.literal(branch)
                .executes(ctx -> page(ctx.getSource(), owned, 1))
                .then(
                        Commands.argument("page", IntegerArgumentType.integer(1))
                                .executes(
                                        ctx ->
                                                page(
                                                        ctx.getSource(),
                                                        owned,
                                                        IntegerArgumentType.getInteger(
                                                                ctx, "page"))));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> key(boolean manual) {
        var keys =
                TitleCatalog.entries().values().stream()
                        .filter(e -> !manual || e.kind() == Kind.MANUAL)
                        .map(TitleCatalog.Entry::key)
                        .toList();
        return Commands.argument("key", StringArgumentType.word())
                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(keys, builder));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> administration(
            String action, boolean grant) {
        return Commands.literal(action)
                .then(
                        Commands.argument("name", StringArgumentType.word())
                                .suggests(
                                        (ctx, builder) ->
                                                SharedSuggestionProvider.suggest(
                                                        ctx.getSource().getOnlinePlayerNames(),
                                                        builder))
                                .then(
                                        key(true)
                                                .executes(
                                                        ctx -> {
                                                            var source = ctx.getSource();
                                                            String name =
                                                                    StringArgumentType.getString(
                                                                            ctx, "name");
                                                            String key =
                                                                    StringArgumentType.getString(
                                                                            ctx, "key");
                                                            return request(
                                                                    source,
                                                                    () ->
                                                                            ContributionRuntime
                                                                                    .titles()
                                                                                    .administer(
                                                                                            name,
                                                                                            key,
                                                                                            grant),
                                                                    result -> {
                                                                        if (result.success()) {
                                                                            if (!grant)
                                                                                ContributionRuntime
                                                                                        .refreshTitle(
                                                                                                source.getServer()
                                                                                                        .getPlayerList()
                                                                                                        .getPlayerByName(
                                                                                                                name));
                                                                            source.sendSuccess(
                                                                                    () ->
                                                                                            Component
                                                                                                    .literal(
                                                                                                            result
                                                                                                                    .message()),
                                                                                    true);
                                                                        } else
                                                                            fail(
                                                                                    source,
                                                                                    result
                                                                                            .message());
                                                                    });
                                                        })));
    }

    public static int open(CommandSourceStack source) {
        return page(source, true, 1);
    }

    private static int page(CommandSourceStack source, boolean owned, int page) {
        return dialog(
                source,
                p ->
                        ContributionRuntime.titles()
                                .board(p.getUUID())
                                .thenApply(board -> () -> TitleDialogs.list(board, owned, page)));
    }

    private static int detail(CommandSourceStack source, String key) {
        if (!TitleCatalog.entries().containsKey(key))
            return fail(source, "没有这个称号，请用 /honor list 查看图鉴。");
        return dialog(
                source,
                p ->
                        ContributionRuntime.titles()
                                .board(p.getUUID())
                                .thenApply(board -> () -> TitleDialogs.detail(board, key)));
    }

    private static int change(CommandSourceStack source, String key) {
        return dialog(
                source,
                p ->
                        (key == null
                                        ? ContributionRuntime.titles().clear(p.getUUID())
                                        : ContributionRuntime.titles().equip(p.getUUID(), key))
                                .thenApply(
                                        result ->
                                                () -> {
                                                    if (result.success())
                                                        ContributionRuntime.refreshTitle(p);
                                                    return TitleDialogs.receipt(result);
                                                }));
    }

    private static int dialog(
            CommandSourceStack source,
            Function<ServerPlayer, CompletableFuture<Supplier<Dialog>>> operation) {
        var player = source.getPlayer();
        if (player == null) return help(source, false);
        return request(
                source,
                () -> operation.apply(player),
                result ->
                        player.openDialog(
                                Holder.direct(
                                        cn.contribution.ui.DialogLinks.prepare(
                                                player, result.get()))));
    }

    private static int card(CommandSourceStack source, ServerPlayer target) {
        String name = target.getGameProfile().name();
        return request(
                source,
                () -> ContributionRuntime.titles().card(target.getUUID()),
                item ->
                        source.sendSuccess(
                                () ->
                                        Component.literal("名片  ·  ")
                                                .withColor(DialogStyle.MUTED)
                                                .append(
                                                        Component.literal(name)
                                                                .withColor(DialogStyle.TEXT))
                                                .append(
                                                        Component.literal(
                                                                        item == null
                                                                                ? "  未佩戴称号"
                                                                                : "  「"
                                                                                        + item
                                                                                                .name()
                                                                                        + "」")
                                                                .withColor(
                                                                        item == null
                                                                                ? DialogStyle.MUTED
                                                                                : DialogStyle
                                                                                        .GOLD)),
                                false));
    }

    private static <T> int request(
            CommandSourceStack source, Supplier<CompletableFuture<T>> start, Consumer<T> render) {
        if (!RequestLimiter.allow(source)) return fail(source, "操作过快，请稍后再试。");
        if (ContributionRuntime.titles() == null) return fail(source, "称号服务尚未就绪。");
        var player = source.getPlayer();
        var server = source.getServer();
        if (player != null && !PENDING.add(player)) return fail(source, "正在处理上一次称号操作。");
        try {
            start.get()
                    .whenComplete(
                            (value, error) ->
                                    server.execute(
                                            () -> {
                                                if (player != null) {
                                                    PENDING.remove(player);
                                                    if (player.hasDisconnected()
                                                            || server.getPlayerList()
                                                                            .getPlayer(
                                                                                    player
                                                                                            .getUUID())
                                                                    != player) return;
                                                }
                                                if (error != null)
                                                    fail(source, "称号数据暂时不可用，请稍后用 /honor 核对。");
                                                else render.accept(value);
                                            }));
        } catch (RuntimeException unavailable) {
            if (player != null) PENDING.remove(player);
            return fail(source, "称号服务暂时不可用，请稍后再试。");
        }
        return 1;
    }

    private static int help(CommandSourceStack source, boolean admin) {
        String text =
                admin
                        ? "特别授予  ·  /honor admin grant|revoke <玩家名> <编号>\n"
                                + TitleCatalog.entries().values().stream()
                                        .filter(e -> e.kind() == Kind.MANUAL)
                                        .map(e -> e.key() + "  " + e.name())
                                        .collect(Collectors.joining("\n"))
                        : "我的称号  /honor 或 /honor owned [页]\n"
                                + "全部图鉴  /honor list [页]\n"
                                + "查看条件  /honor detail <编号>\n"
                                + "佩戴  /honor equip <编号>   摘下  /honor clear\n"
                                + "查看名片  /honor card [在线玩家]  ·  仅自己可见";
        if (!admin && Commands.hasPermission(Commands.LEVEL_ADMINS).test(source))
            text += "\n特别授予  /honor admin";
        var message = Component.literal(text);
        source.sendSuccess(() -> message, false);
        return 1;
    }

    private static int fail(CommandSourceStack source, String message) {
        source.sendFailure(Component.literal(message));
        return 0;
    }
}
