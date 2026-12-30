package cn.contribution.command;

import cn.contribution.account.AccountIdentityService;
import cn.contribution.account.AccountRecord;
import cn.contribution.account.AccountService;
import cn.contribution.account.HistoryFilter;
import cn.contribution.account.HistoryPage;
import cn.contribution.account.TransactionRecord;
import cn.contribution.api.AccountTarget;
import cn.contribution.api.BalanceChangeRequest;
import cn.contribution.api.BalanceChangeType;
import cn.contribution.command.CommandGuide.Page;
import cn.contribution.runtime.ContributionRuntime;
import cn.contribution.telemetry.Telemetry;
import cn.contribution.ui.ContributionDialogs;
import cn.contribution.ui.LedgerDisplay;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.selector.EntitySelectorParser;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

public final class ContributionCommands {
    private ContributionCommands() {}

    public static void register(
            CommandDispatcher<CommandSourceStack> dispatcher,
            net.minecraft.commands.CommandBuildContext registry) {
        var checkin = RewardCommands.checkinCommand().build();
        var account = accountBranch();
        var balance =
                adminPage("balance", Page.BALANCE)
                        .then(balanceCommand("add", true))
                        .then(balanceCommand("remove", false))
                        .then(retryCommand())
                        .build();
        var server =
                adminPage("server", Page.SERVER)
                        .then(
                                Commands.literal("diagnose")
                                        .requires(ContributionCommands::admin)
                                        .executes(
                                                ctx ->
                                                        ContributionRuntime.diagnose(
                                                                ctx.getSource())))
                        .then(
                                Commands.literal("telemetry")
                                        .requires(ContributionCommands::admin)
                                        .executes(
                                                ctx -> {
                                                    success(ctx.getSource(), Telemetry.status());
                                                    return 1;
                                                })
                                        .then(
                                                Commands.literal("export")
                                                        .executes(
                                                                ctx ->
                                                                        exportObservations(
                                                                                ctx.getSource()))))
                        .build();
        var events = adminPage("event", Page.EVENT);
        checkin.getChild("event").getChildren().forEach(events::then);
        var administration =
                adminPage("admin", Page.ADMIN)
                        .then(cn.contribution.hub.HubCommands.economy())
                        .then(account)
                        .then(balance)
                        .then(server)
                        .then(events);

        var main =
                Commands.literal("contribution")
                        .executes(
                                ctx ->
                                        ctx.getSource().getPlayer() == null
                                                ? CommandGuide.show(
                                                        ctx.getSource(),
                                                        admin(ctx.getSource())
                                                                ? Page.ADMIN
                                                                : Page.HOME)
                                                : ContributionDialogs.openDefault(ctx.getSource()))
                        .then(CommandGuide.help(Page.HOME))
                        .then(Commands.literal("activity").executes(ContributionCommands::activity))
                        .then(
                                Commands.literal("leaderboard")
                                        .executes(
                                                ctx ->
                                                        ContributionDialogs.open(
                                                                ctx.getSource(), "leaderboards")))
                        .then(
                                Commands.literal("query")
                                        .executes(ctx -> query(ctx, self(ctx)))
                                        .then(
                                                playerTarget()
                                                        .executes(
                                                                ctx ->
                                                                        queryTarget(
                                                                                ctx,
                                                                                StringArgumentType
                                                                                        .getString(
                                                                                                ctx,
                                                                                                "target")))))
                        .then(
                                Commands.literal("stats")
                                        .executes(ctx -> stats(ctx, self(ctx)))
                                        .then(
                                                playerTarget()
                                                        .executes(
                                                                ctx ->
                                                                        statsTarget(
                                                                                ctx,
                                                                                StringArgumentType
                                                                                        .getString(
                                                                                                ctx,
                                                                                                "target")))))
                        .then(
                                Commands.literal("history")
                                        .executes(ctx -> history(ctx, self(ctx), null, null))
                                        .then(
                                                Commands.argument(
                                                                "request",
                                                                StringArgumentType.greedyString())
                                                        .suggests(CommandHints.history(false))
                                                        .executes(
                                                                ContributionCommands
                                                                        ::historyRequest)))
                        .then(cn.contribution.hub.HubCommands.hub())
                        .then(checkin)
                        .then(administration)
                        .then(
                                Commands.literal("ui_vanilla")
                                        .executes(
                                                ctx ->
                                                        ContributionDialogs.openVanilla(
                                                                ctx.getSource())))
                        .then(
                                Commands.literal("ui")
                                        .executes(
                                                ctx ->
                                                        ContributionDialogs.openDefault(
                                                                ctx.getSource()))
                                        .then(
                                                Commands.argument(
                                                                "page",
                                                                StringArgumentType.greedyString())
                                                        .executes(
                                                                ctx ->
                                                                        ContributionDialogs.open(
                                                                                ctx.getSource(),
                                                                                StringArgumentType
                                                                                        .getString(
                                                                                                ctx,
                                                                                                "page")))));
        historyLinks(main);
        // Reuse the same authorized handlers. Old scripts and previously generated buttons still
        // resolve.
        balance.getChildren().forEach(main::then);
        server.getChildren().forEach(main::then);
        main.then(
                Commands.literal("account")
                        .requires(ContributionCommands::admin)
                        .then(account.getChild("create"))
                        .then(account.getChild("migrate")));
        main.then(
                Commands.literal("accounts")
                        .requires(ContributionCommands::admin)
                        .executes(ctx -> accounts(ctx.getSource(), null)));
        main.then(
                Commands.literal("accounts-next")
                        .requires(ContributionCommands::admin)
                        .then(
                                Commands.argument("cursor", StringArgumentType.word())
                                        .executes(ContributionCommands::accountsNext)));
        main.then(
                Commands.literal("bot_check")
                        .requires(ContributionCommands::admin)
                        .executes(ctx -> bots(ctx.getSource(), false)));
        // Collect our own modules first. Never put unrelated commands from a shared
        // dispatcher under /contribution, even when another mod uses a similar root.
        var modules = new CommandDispatcher<CommandSourceStack>();
        registerModules(modules, registry);
        for (var module : modules.getRoot().getChildren()) {
            String name = module.getName();
            boolean shared = dispatcher.getRoot().getChild(name) != null;
            dispatcher.getRoot().addChild(module);
            // A merged root is not the same node and can include another mod's children.
            if (shared) main.then(module);
            else main.then(alias(name, module));
        }
        var root = dispatcher.register(main);
        if (dispatcher.getRoot().getChild("ct") == null) dispatcher.register(alias("ct", root));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> alias(
            String name, CommandNode<CommandSourceStack> target) {
        // Brigadier follows a redirect only if input remains. Copy both the access
        // predicate and the no-argument action so /ct stock works just like /stock.
        return Commands.literal(name)
                .requires(target.getRequirement())
                .executes(target.getCommand())
                .redirect(target);
    }

    private static void registerModules(
            CommandDispatcher<CommandSourceStack> dispatcher,
            net.minecraft.commands.CommandBuildContext registry) {
        cn.contribution.raid.RaidCommands.register(dispatcher);
        TaskCommands.register(dispatcher);
        cn.contribution.profile.ProfileCommands.register(dispatcher);
        cn.contribution.landmark.LandmarkCommands.register(dispatcher);
        cn.contribution.mail.MailCommands.register(dispatcher);
        cn.contribution.event.EventCommands.register(dispatcher);
        cn.contribution.weekly.WeeklyCommands.register(dispatcher);
        cn.contribution.monthly.MonthlyCommands.register(dispatcher);
        dispatcher.register(cn.contribution.ui.ChronicleDialogs.command());
        cn.contribution.title.TitleCommands.register(dispatcher);
        dispatcher.register(StockCommands.command().then(CommandGuide.help(Page.STOCK)));
        var shop =
                dispatcher.register(ShopCommands.root(registry).then(CommandGuide.help(Page.SHOP)));
        var manager = shop.getChild("admin");
        var put = shop.getChild("put_on");
        manager.addChild(
                Commands.literal("put")
                        .requires(ContributionCommands::admin)
                        .then(put.getChild("item"))
                        .then(put.getChild("hand_item"))
                        .build());
        manager.addChild(
                Commands.literal("unlist")
                        .requires(ContributionCommands::admin)
                        .then(shop.getChild("take_off").getChild("id"))
                        .build());
        manager.addChild(shop.getChild("modify"));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> adminPage(String name, Page page) {
        return Commands.literal(name)
                .requires(ContributionCommands::admin)
                .executes(ctx -> CommandGuide.show(ctx.getSource(), page));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> playerTarget() {
        return Commands.argument("target", StringArgumentType.greedyString())
                .requires(ContributionCommands::admin)
                .suggests(CommandHints.players());
    }

    private static LiteralCommandNode<CommandSourceStack> accountBranch() {
        var migrate =
                Commands.literal("migrate")
                        .then(
                                Commands.argument("sourceUuid", StringArgumentType.word())
                                        .then(
                                                Commands.argument(
                                                                "targetUuid",
                                                                StringArgumentType.word())
                                                        .then(
                                                                Commands.literal("confirm")
                                                                        .executes(
                                                                                ContributionCommands
                                                                                        ::migrateAccount))));
        return adminPage("account", Page.ACCOUNT)
                .then(
                        Commands.literal("list")
                                .executes(ctx -> accounts(ctx.getSource(), null))
                                .then(
                                        Commands.argument("cursor", StringArgumentType.word())
                                                .executes(ContributionCommands::accountsNext)))
                .then(
                        Commands.literal("create")
                                .then(
                                        Commands.argument("uuid", StringArgumentType.word())
                                                .then(
                                                        Commands.argument(
                                                                        "name",
                                                                        StringArgumentType.word())
                                                                .suggests(CommandHints.players())
                                                                .executes(
                                                                        ContributionCommands
                                                                                ::createAccount))))
                .then(migrate)
                .then(
                        Commands.literal("bots")
                                .executes(ctx -> bots(ctx.getSource(), false))
                                .then(
                                        Commands.literal("clean")
                                                .then(
                                                        Commands.literal("confirm")
                                                                .executes(
                                                                        ctx ->
                                                                                bots(
                                                                                        ctx
                                                                                                .getSource(),
                                                                                        true)))))
                .build();
    }

    private static void historyLinks(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(
                Commands.literal("history-next")
                        .then(
                                Commands.argument("cursor", StringArgumentType.word())
                                        .executes(ctx -> historyNext(ctx, null))
                                        .then(
                                                playerTarget()
                                                        .executes(
                                                                ctx ->
                                                                        historyNext(
                                                                                ctx,
                                                                                StringArgumentType
                                                                                        .getString(
                                                                                                ctx,
                                                                                                "target"))))));
        root.then(
                Commands.literal("history-search")
                        .then(
                                Commands.argument("request", StringArgumentType.greedyString())
                                        .suggests(CommandHints.history(true))
                                        .executes(ctx -> historySearch(ctx, null))));
        root.then(
                Commands.literal("history-search-next")
                        .then(
                                Commands.argument("cursor", StringArgumentType.word())
                                        .then(
                                                Commands.argument(
                                                                "request",
                                                                StringArgumentType.greedyString())
                                                        .executes(
                                                                ContributionCommands
                                                                        ::historySearchNext))));
    }

    private static int activity(CommandContext<CommandSourceStack> context)
            throws CommandSyntaxException {
        var source = context.getSource();
        if (!permit(source)) return 0;
        source.getPlayerOrException();
        return ContributionDialogs.open(source, "activity");
    }

    private static int bots(CommandSourceStack source, boolean clean) {
        if (!permit(source)) return 0;
        var db = ContributionRuntime.database();
        if (db == null) {
            failure(source, "数据服务尚未启动");
            return 0;
        }
        var identities = new AccountIdentityService(db);
        if (clean) {
            dispatch(
                    source,
                    identities.removeBotAccounts(),
                    count -> success(source, "已清理 " + count + " 个 bot_ 假人账户及其玩家关联记录"));
        } else {
            dispatch(
                    source,
                    identities.countBotAccounts(),
                    count -> {
                        success(source, "找到 " + count + " 个 bot_ 前缀的假人账户，本次检查未删除数据。");
                        if (count > 0) {
                            String command = "/contribution admin account bots clean confirm";
                            source.sendSuccess(
                                    () ->
                                            Component.literal(
                                                            "[贡献值] 清理将删除执行时匹配的账户和关联记录。确认后使用 "
                                                                    + command)
                                                    .withStyle(
                                                            style ->
                                                                    style.withColor(0xFFD080)
                                                                            .withClickEvent(
                                                                                    new ClickEvent
                                                                                            .SuggestCommand(
                                                                                            command))),
                                    false);
                        }
                    });
        }
        return 1;
    }

    private static int createAccount(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!permit(source)) return 0;
        try {
            if (ContributionRuntime.database() == null) {
                failure(source, "数据服务尚未启动");
                return 0;
            }
            var identities = new AccountIdentityService(ContributionRuntime.database());
            UUID id = uuid(StringArgumentType.getString(context, "uuid"));
            String name = StringArgumentType.getString(context, "name");
            dispatch(
                    source,
                    identities.create(id, name),
                    result -> {
                        if (result.startsWith("已创建")) success(source, result);
                        else failure(source, result);
                    });
            return 1;
        } catch (IllegalArgumentException | IllegalStateException error) {
            failure(source, "请检查完整 UUID 和数据服务状态");
            return 0;
        }
    }

    private static int migrateAccount(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!permit(source)) return 0;
        if (!ContributionRuntime.isMainServer()) {
            failure(source, "请在主服务器控制台执行账户迁移");
            return 0;
        }
        if (source.getEntity() != null
                || !"Server".equals(source.getTextName())
                || !source.getServer().getPlayerList().getPlayers().isEmpty()) {
            failure(source, "迁移只能在主服务器控制台、所有玩家离线时执行；群组服请先停止其他子服");
            return 0;
        }
        try {
            UUID from = uuid(StringArgumentType.getString(context, "sourceUuid"));
            UUID to = uuid(StringArgumentType.getString(context, "targetUuid"));
            if (ContributionRuntime.database() == null) {
                failure(source, "数据服务尚未启动");
                return 0;
            }
            var identities = new AccountIdentityService(ContributionRuntime.database());
            dispatch(
                    source,
                    identities.migrate(from, to),
                    result -> {
                        if (result.startsWith("已迁移")) success(source, result);
                        else failure(source, result);
                    });
            return 1;
        } catch (IllegalArgumentException | IllegalStateException error) {
            failure(source, "UUID 无效或数据服务未就绪");
            return 0;
        }
    }

    private static LiteralArgumentBuilder<CommandSourceStack> balanceCommand(
            String name, boolean add) {
        return Commands.literal(name)
                .requires(ContributionCommands::admin)
                .then(
                        Commands.argument("target", StringArgumentType.word())
                                .suggests(CommandHints.players())
                                .then(amount(add, false, false)))
                .then(
                        Commands.argument("selected", EntityArgument.player())
                                .then(amount(add, true, false)));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> retryCommand() {
        return Commands.literal("retry")
                .requires(ContributionCommands::admin)
                .then(
                        Commands.argument("id", StringArgumentType.word())
                                .then(
                                        Commands.argument("target", StringArgumentType.word())
                                                .then(amount(false, false, true))));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, Long> amount(
            boolean add, boolean selected, boolean retry) {
        var flag =
                Commands.argument("affectTotalIncome", BoolArgumentType.bool())
                        .executes(ctx -> retry ? retry(ctx, "") : change(ctx, add, selected, ""))
                        .then(
                                Commands.argument("note", StringArgumentType.greedyString())
                                        .executes(
                                                ctx -> {
                                                    String note =
                                                            StringArgumentType.getString(
                                                                    ctx, "note");
                                                    return retry
                                                            ? retry(ctx, note)
                                                            : change(ctx, add, selected, note);
                                                }));
        long min = retry ? Integer.MIN_VALUE : 1;
        long max = add || retry ? Integer.MAX_VALUE : 2147483648L;
        return Commands.argument("amount", LongArgumentType.longArg(min, max))
                .then(Commands.argument("reason", StringArgumentType.string()).then(flag));
    }

    private static int exportObservations(CommandSourceStack source) {
        if (!Telemetry.enabled()) {
            failure(source, Telemetry.status());
            return 0;
        }
        if (!permit(source)) return 0;
        ContributionRuntime.flushSamples(source.getServer());
        Telemetry.export()
                .whenComplete(
                        (path, error) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (error != null)
                                                        failure(
                                                                source,
                                                                "导出未完成，请检查磁盘空间与目录权限，两次导出至少间隔 30 秒");
                                                    else
                                                        success(
                                                                source,
                                                                "已保存到世界目录"
                                                                    + " contribution/telemetry/server/exports/"
                                                                        + path.getFileName()
                                                                        + "。请确认后仅分享"
                                                                        + " ZIP，内含假名化玩家活动。");
                                                }));
        return 1;
    }

    static boolean admin(CommandSourceStack source) {
        return Commands.hasPermission(Commands.LEVEL_ADMINS).test(source);
    }

    static UUID uuid(String value) {
        UUID id = UUID.fromString(value);
        if (!id.toString().equalsIgnoreCase(value))
            throw new IllegalArgumentException("请使用完整的 UUID");
        return id;
    }

    private static int pageSize(CommandSourceStack source) {
        return source.getPlayer() == null ? 20 : 8;
    }

    static Component accountLine(AccountRecord account, boolean console) {
        String summary =
                account.playerName()
                        + " · 余额 "
                        + account.balance()
                        + " · 总收入 "
                        + account.totalIncome();
        String id = account.playerUuid().toString();
        if (console) return Component.literal("[贡献值] " + summary + " · " + id);
        return Component.literal(summary)
                .append(
                        Component.literal("  [流水]")
                                .withStyle(
                                        style ->
                                                style.withColor(0x74E0C1)
                                                        .withHoverEvent(
                                                                new HoverEvent.ShowText(
                                                                        Component.literal(
                                                                                "查看该账户流水\n" + id)))
                                                        .withClickEvent(
                                                                new ClickEvent.RunCommand(
                                                                        "/contribution history "
                                                                                + id))));
    }

    static Component historyLine(TransactionRecord row, java.time.ZoneId zone, boolean console) {
        String amount = (row.amount() > 0 ? "+" : "") + row.amount();
        String id = row.transactionId().toString();
        String date = LedgerDisplay.time(row.createdAt(), zone);
        if (console)
            return Component.literal(
                    "[贡献值] "
                            + date
                            + " "
                            + row.playerName()
                            + " "
                            + amount
                            + "，余额 "
                            + row.balanceAfter()
                            + "，"
                            + row.type()
                            + " · "
                            + row.reason()
                            + "，流水 ID "
                            + id);
        String details =
                date + " · " + row.type() + "\n" + row.reason() + "\n流水 ID " + id + "\n点击复制流水 ID";
        return Component.literal(
                        LedgerDisplay.shortTime(row.createdAt(), zone)
                                + " "
                                + row.playerName()
                                + " ")
                .append(Component.literal(amount).withColor(row.amount() > 0 ? 0x74E0C1 : 0xFFAB90))
                .append(" · 余额 " + row.balanceAfter() + " · " + row.reason())
                .withStyle(
                        style ->
                                style.withHoverEvent(
                                                new HoverEvent.ShowText(Component.literal(details)))
                                        .withClickEvent(new ClickEvent.CopyToClipboard(id)));
    }

    private static Component nextPage(CommandSourceStack source, String label, String command) {
        if (source.getPlayer() == null) return Component.literal("[贡献值] " + label + "  " + command);
        return Component.literal("[贡献值] 点击查看" + label)
                .withStyle(
                        style ->
                                style.withColor(0x74E0C1)
                                        .withClickEvent(new ClickEvent.RunCommand(command)));
    }

    private static boolean permit(CommandSourceStack source) {
        if (RequestLimiter.allow(source)) return true;
        failure(source, "操作过快，请稍后重试");
        return false;
    }

    private static AccountTarget self(CommandContext<CommandSourceStack> context)
            throws CommandSyntaxException {
        return AccountTarget.byUuid(context.getSource().getPlayerOrException().getUUID());
    }

    private static AccountTarget target(CommandSourceStack source, String text)
            throws CommandSyntaxException {
        if (text.startsWith("@")) {
            var reader = new StringReader(text);
            var selector = new EntitySelectorParser(reader, true).parse();
            if (reader.canRead()) throw new IllegalArgumentException("选择器末尾有多余字符");
            List<ServerPlayer> players = selector.findPlayers(source);
            if (players.size() != 1) {
                throw new IllegalArgumentException("目标选择器必须恰好选择一名玩家");
            }
            return AccountTarget.byUuid(players.getFirst().getUUID());
        }
        try {
            return AccountTarget.byUuid(uuid(text));
        } catch (IllegalArgumentException ignored) {
            if (!text.matches("[A-Za-z0-9_]{3,16}"))
                throw new IllegalArgumentException("请输入玩家名、完整 UUID 或只选择一名玩家的选择器");
            return AccountTarget.byName(text);
        }
    }

    private static int queryTarget(CommandContext<CommandSourceStack> context, String value)
            throws CommandSyntaxException {
        if (value.equals("*")) {
            failure(context.getSource(), "请使用 /contribution admin account list 查看账户列表");
            return 0;
        }
        try {
            return query(context, target(context.getSource(), value));
        } catch (IllegalArgumentException error) {
            failure(context.getSource(), error.getMessage());
            return 0;
        }
    }

    private static int accountsNext(CommandContext<CommandSourceStack> context) {
        UUID cursor;
        try {
            cursor = uuid(StringArgumentType.getString(context, "cursor"));
        } catch (IllegalArgumentException error) {
            failure(context.getSource(), "账户翻页游标无效");
            return 0;
        }
        return accounts(context.getSource(), cursor);
    }

    private static int accounts(CommandSourceStack source, UUID cursor) {
        if (!permit(source)) return 0;
        AccountService service = ContributionRuntime.accounts();
        if (service == null) {
            failure(source, "数据服务尚未启动");
            return 0;
        }
        dispatch(
                source,
                service.allAccountsPage(cursor, pageSize(source)),
                page -> {
                    if (!page.validCursor()) {
                        failure(source, "账户翻页游标无效或已过期");
                        return;
                    }
                    if (page.rows().isEmpty()) {
                        success(source, "暂无账户");
                    }
                    for (AccountRecord account : page.rows()) {
                        source.sendSuccess(
                                () -> accountLine(account, source.getPlayer() == null), false);
                    }
                    page.nextCursor()
                            .ifPresent(
                                    next ->
                                            source.sendSuccess(
                                                    () ->
                                                            nextPage(
                                                                    source,
                                                                    "下一页账户",
                                                                    "/contribution admin account"
                                                                            + " list "
                                                                            + next),
                                                    false));
                });
        return 1;
    }

    private static int query(CommandContext<CommandSourceStack> context, AccountTarget target) {
        if (!permit(context.getSource())) return 0;
        AccountService service = ContributionRuntime.accounts();
        if (service == null) {
            failure(context.getSource(), "数据服务尚未启动");
            return 0;
        }
        dispatch(
                context.getSource(),
                service.account(target),
                result -> {
                    if (result.isEmpty()) {
                        failure(context.getSource(), "未找到该玩家账户");
                    } else {
                        AccountRecord account = result.get();
                        success(
                                context.getSource(),
                                account.playerName()
                                        + "：余额 "
                                        + account.balance()
                                        + "，历史总收入 "
                                        + account.totalIncome());
                    }
                });
        return 1;
    }

    private static int historyNext(CommandContext<CommandSourceStack> context, String targetText)
            throws CommandSyntaxException {
        UUID cursor;
        try {
            cursor = uuid(StringArgumentType.getString(context, "cursor"));
        } catch (IllegalArgumentException error) {
            failure(context.getSource(), "流水翻页游标无效");
            return 0;
        }
        return targetText == null
                ? history(context, self(context), cursor, null)
                : historyTarget(context, targetText, cursor);
    }

    private static int historySearchNext(CommandContext<CommandSourceStack> context)
            throws CommandSyntaxException {
        UUID cursor;
        try {
            cursor = uuid(StringArgumentType.getString(context, "cursor"));
        } catch (IllegalArgumentException error) {
            failure(context.getSource(), "流水翻页游标无效");
            return 0;
        }
        return historySearch(context, cursor);
    }

    private static int historyRequest(CommandContext<CommandSourceStack> context)
            throws CommandSyntaxException {
        var source = context.getSource();
        String request = StringArgumentType.getString(context, "request").trim();
        if (request.isEmpty()) {
            failure(source, "请用 /contribution history 查流水，或追加 type=SHOP_BUY 等筛选条件。");
            return 0;
        }
        if (!request.startsWith("@") && request.split("\\s+", 2)[0].contains("="))
            return filteredHistory(context, null, "self", request);
        if (!admin(source)) {
            failure(source, "只能查自己的流水。示例 /contribution history type=SHOP_BUY");
            return 0;
        }
        var reader = new StringReader(request);
        if (request.startsWith("@")) new EntitySelectorParser(reader, true).parse();
        else while (reader.canRead() && !Character.isWhitespace(reader.peek())) reader.skip();
        String target = reader.getRead();
        if (reader.canRead() && !Character.isWhitespace(reader.peek())) {
            failure(source, "选择器后请用空格分隔筛选条件");
            return 0;
        }
        String filters = reader.getRemaining().trim();
        if (filters.isEmpty()) return historyTarget(context, target, null);
        // The old search syntax reserves 'self'. An administrator can still address a player named
        // self.
        return filteredHistory(context, null, target, filters, false);
    }

    private static int historySearch(CommandContext<CommandSourceStack> context, UUID cursor)
            throws CommandSyntaxException {
        String request = StringArgumentType.getString(context, "request").trim();
        int separator = request.indexOf(' ');
        if (separator < 1 || separator == request.length() - 1) {
            failure(
                    context.getSource(),
                    "请输入查询范围和筛选条件。查自己可直接用 /contribution history type=SHOP_BUY");
            return 0;
        }
        return filteredHistory(
                context,
                cursor,
                request.substring(0, separator),
                request.substring(separator + 1).trim());
    }

    private static int filteredHistory(
            CommandContext<CommandSourceStack> context, UUID cursor, String scope, String filters)
            throws CommandSyntaxException {
        return filteredHistory(context, cursor, scope, filters, true);
    }

    private static int filteredHistory(
            CommandContext<CommandSourceStack> context,
            UUID cursor,
            String scope,
            String filters,
            boolean allowSelf)
            throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        if (!permit(source)) return 0;
        if (!(allowSelf && scope.equals("self")) && !admin(source)) {
            failure(source, "只能查自己的流水。示例 /contribution history type=SHOP_BUY");
            return 0;
        }
        AccountService service = ContributionRuntime.accounts();
        if (service == null) {
            failure(source, "数据服务尚未启动");
            return 0;
        }
        int maxAgeDays = admin(source) ? 365 : 90;
        HistoryFilter filter;
        try {
            filter = HistoryFilter.parse(filters, maxAgeDays);
        } catch (IllegalArgumentException error) {
            failure(source, error.getMessage());
            return 0;
        }
        if (allowSelf && scope.equals("self")) {
            dispatch(
                    source,
                    service.historyPage(
                            self(context), cursor, pageSize(source), maxAgeDays, filter),
                    result -> {
                        if (result.isEmpty()) {
                            failure(source, "未找到该玩家账户");
                        } else {
                            displayHistory(source, result.get(), "self", filter);
                        }
                    });
            return 1;
        }
        if (!admin(source)) {
            failure(source, "你没有执行此命令的权限");
            return 0;
        }
        if (scope.equals("*")) {
            dispatch(
                    source,
                    service.allHistoryPage(cursor, pageSize(source), 365, filter),
                    page -> displayHistory(source, page, "*", filter));
            return 1;
        }
        try {
            AccountTarget selected = target(source, scope.equals("name:self") ? "self" : scope);
            String nextScope =
                    selected.playerUuid() == null
                            ? selected.playerName()
                            : selected.playerUuid().toString();
            dispatch(
                    source,
                    service.historyPage(selected, cursor, pageSize(source), 365, filter),
                    result -> {
                        if (result.isEmpty()) {
                            failure(source, "未找到该玩家账户");
                        } else {
                            displayHistory(
                                    source,
                                    result.get(),
                                    nextScope.equals("self") ? "name:self" : nextScope,
                                    filter);
                        }
                    });
            return 1;
        } catch (IllegalArgumentException error) {
            failure(source, error.getMessage());
            return 0;
        }
    }

    private static int historyTarget(
            CommandContext<CommandSourceStack> context, String value, UUID cursor)
            throws CommandSyntaxException {
        if (value.equals("*")) {
            if (!permit(context.getSource())) return 0;
            AccountService service = ContributionRuntime.accounts();
            if (service != null) {
                dispatch(
                        context.getSource(),
                        service.allHistoryPage(cursor, pageSize(context.getSource()), 365),
                        page -> displayHistory(context.getSource(), page, "*"));
            } else {
                failure(context.getSource(), "数据服务尚未启动");
                return 0;
            }
            return 1;
        }
        try {
            AccountTarget selected = target(context.getSource(), value);
            String nextTarget =
                    selected.playerUuid() != null
                            ? selected.playerUuid().toString()
                            : selected.playerName();
            return history(context, selected, cursor, nextTarget);
        } catch (IllegalArgumentException error) {
            failure(context.getSource(), error.getMessage());
            return 0;
        }
    }

    private static int history(
            CommandContext<CommandSourceStack> context,
            AccountTarget target,
            UUID cursor,
            String nextTarget) {
        if (!permit(context.getSource())) return 0;
        AccountService service = ContributionRuntime.accounts();
        if (service == null) {
            failure(context.getSource(), "数据服务尚未启动");
            return 0;
        }
        int maxAgeDays = admin(context.getSource()) ? 365 : 90;
        dispatch(
                context.getSource(),
                service.historyPage(target, cursor, pageSize(context.getSource()), maxAgeDays),
                result -> {
                    if (result.isEmpty()) {
                        failure(context.getSource(), "未找到该玩家账户");
                    } else {
                        displayHistory(context.getSource(), result.get(), nextTarget);
                    }
                });
        return 1;
    }

    private static void displayHistory(
            CommandSourceStack source, HistoryPage page, String nextTarget) {
        displayHistory(source, page, nextTarget, null);
    }

    private static void displayHistory(
            CommandSourceStack source, HistoryPage page, String nextTarget, HistoryFilter filter) {
        if (!page.validCursor()) {
            failure(source, "流水翻页游标无效或已过期");
            return;
        }
        if (page.rows().isEmpty()) {
            success(source, "暂无流水");
        }
        for (TransactionRecord row : page.rows()) {
            source.sendSuccess(
                    () ->
                            historyLine(
                                    row,
                                    ContributionRuntime.displayZone(),
                                    source.getPlayer() == null),
                    false);
        }
        page.nextCursor()
                .ifPresent(
                        next -> {
                            String command =
                                    filter == null
                                            ? "/contribution history-next "
                                                    + next
                                                    + (nextTarget == null ? "" : " " + nextTarget)
                                            : "/contribution history-search-next "
                                                    + next
                                                    + " "
                                                    + nextTarget
                                                    + " "
                                                    + filter.commandArguments();
                            source.sendSuccess(() -> nextPage(source, "下一页流水", command), false);
                        });
    }

    private static int statsTarget(CommandContext<CommandSourceStack> context, String value)
            throws CommandSyntaxException {
        try {
            return stats(context, target(context.getSource(), value));
        } catch (IllegalArgumentException error) {
            failure(context.getSource(), error.getMessage());
            return 0;
        }
    }

    private static int stats(CommandContext<CommandSourceStack> context, AccountTarget target) {
        if (!permit(context.getSource())) return 0;
        AccountService service = ContributionRuntime.accounts();
        if (service == null || ContributionRuntime.statistics() == null) {
            failure(context.getSource(), "数据服务尚未启动");
            return 0;
        }
        dispatch(
                context.getSource(),
                service.account(target),
                account -> {
                    if (account.isEmpty()) {
                        failure(context.getSource(), "未找到该玩家账户");
                        return;
                    }
                    dispatch(
                            context.getSource(),
                            ContributionRuntime.statistics()
                                    .playerSummary(account.get().playerUuid()),
                            text ->
                                    success(
                                            context.getSource(),
                                            account.get().playerName() + "：" + text));
                });
        return 1;
    }

    private static int change(
            CommandContext<CommandSourceStack> context, boolean add, boolean selected, String note)
            throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        if (!permit(source)) return 0;
        AccountService service = ContributionRuntime.accounts();
        if (service == null) {
            failure(source, "数据服务尚未启动");
            return 0;
        }
        AccountTarget target;
        try {
            target =
                    selected
                            ? AccountTarget.byUuid(
                                    EntityArgument.getPlayer(context, "selected").getUUID())
                            : target(source, StringArgumentType.getString(context, "target"));
        } catch (IllegalArgumentException error) {
            failure(source, error.getMessage());
            return 0;
        }
        long quantity = LongArgumentType.getLong(context, "amount");
        int amount = (int) (add ? quantity : -quantity);
        String reason = StringArgumentType.getString(context, "reason");
        BalanceChangeRequest request =
                new BalanceChangeRequest(
                        UUID.randomUUID(),
                        target,
                        amount,
                        BalanceChangeType.EXTERNAL,
                        Identifier.fromNamespaceAndPath("contribution", "admin_command"),
                        reason,
                        note,
                        BoolArgumentType.getBool(context, "affectTotalIncome"));
        submitAdmin(source, service, request);
        return 1;
    }

    private static int retry(CommandContext<CommandSourceStack> context, String note)
            throws CommandSyntaxException {
        var source = context.getSource();
        if (!permit(source)) return 0;
        try {
            AccountService service = ContributionRuntime.accounts();
            if (service == null) {
                failure(source, "数据服务尚未启动");
                return 0;
            }
            var request =
                    new BalanceChangeRequest(
                            uuid(StringArgumentType.getString(context, "id")),
                            target(source, StringArgumentType.getString(context, "target")),
                            (int) LongArgumentType.getLong(context, "amount"),
                            BalanceChangeType.EXTERNAL,
                            Identifier.fromNamespaceAndPath("contribution", "admin_command"),
                            StringArgumentType.getString(context, "reason"),
                            note,
                            BoolArgumentType.getBool(context, "affectTotalIncome"));
            submitAdmin(source, service, request);
            return 1;
        } catch (IllegalArgumentException error) {
            failure(source, "重试参数无效");
            return 0;
        }
    }

    private static void submitAdmin(
            CommandSourceStack source, AccountService service, BalanceChangeRequest request) {
        String who =
                request.target().playerUuid() == null
                        ? request.target().playerName()
                        : request.target().playerUuid().toString();
        String retry =
                "/contribution admin balance retry "
                        + request.idempotencyId()
                        + " "
                        + who
                        + " "
                        + request.amount()
                        + " "
                        + StringArgumentType.escapeIfRequired(request.reason())
                        + " "
                        + request.affectTotalIncome()
                        + (request.note().isEmpty() ? "" : " " + request.note());
        source.sendSuccess(
                () ->
                        Component.literal(
                                        "[贡献值] 请求 ID "
                                                + request.idempotencyId()
                                                + (source.getPlayer() == null
                                                        ? "\n结果不明时核对后重试  " + retry
                                                        : " [填入原请求重试]"))
                                .withStyle(
                                        style ->
                                                style.withClickEvent(
                                                        new ClickEvent.SuggestCommand(retry))),
                false);
        dispatch(
                source,
                service.changeAdmin(request, source.getTextName()),
                result -> {
                    if (result.successful()) {
                        success(
                                source,
                                "操作成功，余额 "
                                        + result.balanceBefore().orElseThrow()
                                        + " → "
                                        + result.balanceAfter().orElseThrow()
                                        + "，流水 ID "
                                        + result.transactionId().orElseThrow());
                    } else {
                        failure(source, result.message());
                    }
                });
    }

    private static <T> void dispatch(
            CommandSourceStack source, CompletableFuture<T> future, Consumer<T> display) {
        future.whenComplete(
                (value, error) ->
                        source.getServer()
                                .execute(
                                        () -> {
                                            if (error != null) {
                                                failure(source, "数据服务暂时不可用，请稍后重试");
                                            } else {
                                                display.accept(value);
                                            }
                                        }));
    }

    private static void success(CommandSourceStack source, String message) {
        source.sendSuccess(() -> Component.literal("[贡献值] " + message), false);
    }

    private static void failure(CommandSourceStack source, String message) {
        source.sendFailure(Component.literal("[贡献值] " + message));
    }
}
