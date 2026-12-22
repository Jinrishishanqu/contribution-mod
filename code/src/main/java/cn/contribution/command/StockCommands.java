package cn.contribution.command;

import cn.contribution.runtime.ContributionRuntime;
import cn.contribution.stock.StockService;
import cn.contribution.stock.StockTicket;
import cn.contribution.stock.StockUiNetwork;
import cn.contribution.stock.StockView;
import cn.contribution.ui.StockDialogs;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class StockCommands {
    private StockCommands() {}

    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("stock")
                .executes(
                        context -> {
                            cn.contribution.stock.StockUiNetwork.openDefault(context.getSource());
                            return 1;
                        })
                .then(
                        Commands.literal("ui_vanilla")
                                .executes(
                                        context -> {
                                            cn.contribution.stock.StockUiNetwork.openVanilla(
                                                    context.getSource());
                                            return 1;
                                        }))
                .then(
                        Commands.literal("sectors")
                                .executes(
                                        context -> {
                                            var source = context.getSource();
                                            if (source.getPlayer() == null
                                                    || ContributionRuntime.stocks() == null) {
                                                error(
                                                        source,
                                                        source.getPlayer() == null
                                                                ? "请在游戏内查看行业简报"
                                                                : "股票市场尚未启动");
                                                return 0;
                                            }
                                            if (!RequestLimiter.allow(source)) {
                                                error(source, "操作过快，请稍后重试");
                                                return 0;
                                            }
                                            cn.contribution.ui.StockDialogs.sectors(source);
                                            return 1;
                                        }))
                .then(
                        Commands.literal("ui")
                                .then(
                                        Commands.argument(
                                                        "action", StringArgumentType.greedyString())
                                                .executes(
                                                        ctx -> {
                                                            var source = ctx.getSource();
                                                            if (source.getPlayer() == null
                                                                    || !RequestLimiter.allow(
                                                                            source)) {
                                                                error(source, "请在游戏内稍后重试");
                                                                return 0;
                                                            }
                                                            return StockDialogs.ui(
                                                                    source,
                                                                    StringArgumentType.getString(
                                                                            ctx, "action"));
                                                        })))
                .then(
                        Commands.literal("order")
                                .then(
                                        Commands.argument(
                                                        "ticket", StringArgumentType.greedyString())
                                                .executes(
                                                        ctx ->
                                                                order(
                                                                        ctx.getSource(),
                                                                        StringArgumentType
                                                                                .getString(
                                                                                        ctx,
                                                                                        "ticket")))))
                .then(side("buy", true))
                .then(side("sell", false))
                .then(
                        Commands.literal("portfolio")
                                .executes(
                                        context -> {
                                            cn.contribution.stock.StockUiNetwork.portfolio(
                                                    context.getSource());
                                            return 1;
                                        }))
                .then(
                        Commands.literal("browse")
                                .then(
                                        Commands.argument("sort", StringArgumentType.word())
                                                .executes(context -> browse(context, "all"))
                                                .then(
                                                        Commands.argument(
                                                                        "filter",
                                                                        StringArgumentType
                                                                                .greedyString())
                                                                .executes(
                                                                        context ->
                                                                                browse(
                                                                                        context,
                                                                                        StringArgumentType
                                                                                                .getString(
                                                                                                        context,
                                                                                                        "filter"))))))
                .then(
                        Commands.literal("batch")
                                .then(
                                        Commands.argument("side", StringArgumentType.word())
                                                .then(
                                                        Commands.argument(
                                                                        "quantity",
                                                                        IntegerArgumentType.integer(
                                                                                1, 10000))
                                                                .then(
                                                                        Commands.argument(
                                                                                        "stockIds",
                                                                                        StringArgumentType
                                                                                                .greedyString())
                                                                                .executes(
                                                                                        context ->
                                                                                                batch(
                                                                                                        context,
                                                                                                        UUID
                                                                                                                .randomUUID(),
                                                                                                        false))))))
                .then(
                        Commands.literal("batch-retry")
                                .then(
                                        Commands.argument("id", StringArgumentType.word())
                                                .then(
                                                        Commands.argument(
                                                                        "side",
                                                                        StringArgumentType.word())
                                                                .then(
                                                                        Commands.argument(
                                                                                        "quantity",
                                                                                        IntegerArgumentType
                                                                                                .integer(
                                                                                                        1,
                                                                                                        10000))
                                                                                .then(
                                                                                        Commands
                                                                                                .argument(
                                                                                                        "stockIds",
                                                                                                        StringArgumentType
                                                                                                                .greedyString())
                                                                                                .executes(
                                                                                                        context ->
                                                                                                                batch(
                                                                                                                        context,
                                                                                                                        null,
                                                                                                                        true)))))))
                .then(
                        Commands.literal("check")
                                .then(
                                        Commands.argument("symbol", StringArgumentType.string())
                                                .executes(context -> check(context, 360))
                                                .then(
                                                        Commands.argument(
                                                                        "range",
                                                                        StringArgumentType.word())
                                                                .executes(
                                                                        context ->
                                                                                check(
                                                                                        context,
                                                                                        days(
                                                                                                StringArgumentType
                                                                                                        .getString(
                                                                                                                context,
                                                                                                                "range")))))))
                .then(Commands.literal("claim").executes(StockCommands::claim))
                .then(
                        Commands.literal("retry")
                                .then(
                                        Commands.argument("id", StringArgumentType.word())
                                                .then(
                                                        Commands.argument(
                                                                        "side",
                                                                        StringArgumentType.word())
                                                                .then(
                                                                        Commands.argument(
                                                                                        "symbol",
                                                                                        StringArgumentType
                                                                                                .string())
                                                                                .then(
                                                                                        Commands
                                                                                                .argument(
                                                                                                        "quantity",
                                                                                                        IntegerArgumentType
                                                                                                                .integer(
                                                                                                                        1,
                                                                                                                        10000))
                                                                                                .executes(
                                                                                                        StockCommands
                                                                                                                ::retry))))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> side(String name, boolean buy) {
        return Commands.literal(name)
                .then(
                        Commands.argument("symbol", StringArgumentType.string())
                                .then(
                                        Commands.argument(
                                                        "quantity",
                                                        IntegerArgumentType.integer(1, 10000))
                                                .executes(
                                                        context ->
                                                                trade(
                                                                        context,
                                                                        buy,
                                                                        UUID.randomUUID()))));
    }

    private static int browse(CommandContext<CommandSourceStack> context, String filter) {
        if (context.getSource().getPlayer() == null) {
            error(context.getSource(), "请在游戏内浏览股票");
            return 0;
        }
        String sort = StringArgumentType.getString(context, "sort");
        if (!List.of("name", "price", "change", "risk", "owned").contains(sort)) {
            error(context.getSource(), "排序方式只能是 name、price、change、risk 或 owned");
            return 0;
        }
        if (filter.length() > 64) {
            error(context.getSource(), "筛选词过长");
            return 0;
        }
        StockUiNetwork.useVanilla(context.getSource().getPlayer().getUUID());
        StockDialogs.market(context.getSource(), 0, sort, filter);
        return 1;
    }

    private static int order(CommandSourceStack source, String input) {
        var player = source.getPlayer();
        if (player == null) {
            error(source, "请在游戏内交易");
            return 0;
        }
        StockTicket ticket;
        try {
            ticket = StockTicket.parse(input);
        } catch (IllegalArgumentException malformed) {
            error(source, "交易数据无效，请刷新行情重新核对");
            return 0;
        }
        long version = StockDialogs.version(player.getUUID());
        var service = ContributionRuntime.stocks();
        if (!RequestLimiter.allow(source) || service == null) {
            reply(source, ticket, version, false, service == null ? "股票数据暂不可用" : "操作过快，请稍后刷新");
            return 0;
        }
        // A multi-stock order is intentionally sequential. The next instrument sees the
        // balance and limits after its predecessor, just like the text batch command.
        var results = new ArrayList<StockView.TradeResult>();
        CompletableFuture<Void> work = CompletableFuture.completedFuture(null);
        UUID account = player.getUUID();
        for (var line : ticket.lines()) {
            UUID id = UUID.randomUUID();
            work =
                    work.thenCompose(
                            ignored ->
                                    service.tradeAt(
                                                    account,
                                                    Long.toString(line.id()),
                                                    ticket.quantity(),
                                                    ticket.buy(),
                                                    id,
                                                    line.price(),
                                                    ticket.day())
                                            .handle(
                                                    (result, error) -> {
                                                        if (error != null) {
                                                            results.add(null);
                                                            source.getServer()
                                                                    .execute(
                                                                            () ->
                                                                                    error(
                                                                                            source,
                                                                                            "#"
                                                                                                    + line
                                                                                                            .id()
                                                                                                    + " 结果待核实，请先刷新持仓。请求"
                                                                                                    + " ID "
                                                                                                    + id));
                                                        } else results.add(result);
                                                        return null;
                                                    }));
        }
        work.whenComplete(
                (ignored, error) ->
                        source.getServer()
                                .execute(
                                        () -> {
                                            if (player.hasDisconnected()) return;
                                            if (error != null) {
                                                reply(
                                                        source,
                                                        ticket,
                                                        version,
                                                        false,
                                                        "交易结果待核实，请刷新持仓");
                                                return;
                                            }
                                            int done = 0;
                                            long total = 0, fees = 0;
                                            String failure = "";
                                            int balance = 0;
                                            for (int i = 0; i < results.size(); i++) {
                                                var result = results.get(i);
                                                if (result == null || !result.success()) {
                                                    String reason =
                                                            "#"
                                                                    + ticket.lines().get(i).id()
                                                                    + " "
                                                                    + (result == null
                                                                            ? "结果待核实"
                                                                            : result.message());
                                                    if (failure.isEmpty()) failure = reason;
                                                    if (results.size() > 1) error(source, reason);
                                                } else {
                                                    done++;
                                                    total +=
                                                            (long) result.price()
                                                                    * result.quantity();
                                                    fees += result.fee();
                                                    balance = result.balance();
                                                }
                                            }
                                            boolean all = done == results.size();
                                            String label =
                                                    results.size() == 1
                                                            ? "#"
                                                                    + ticket.lines().getFirst().id()
                                                                    + " × "
                                                                    + ticket.quantity()
                                                                    + " 股，单价 "
                                                                    + ticket.lines()
                                                                            .getFirst()
                                                                            .price()
                                                            : "成交 "
                                                                    + done
                                                                    + "/"
                                                                    + results.size()
                                                                    + " 只，每只 "
                                                                    + ticket.quantity()
                                                                    + " 股";
                                            String message =
                                                    done == 0
                                                            ? failure
                                                            : (ticket.buy() ? "买入 " : "卖出 ")
                                                                    + label
                                                                    + "\n"
                                                                    + (ticket.buy()
                                                                            ? "实付 " + (total + fees)
                                                                            : "到账 "
                                                                                    + (total
                                                                                            - fees))
                                                                    + " · 手续费 "
                                                                    + fees
                                                                    + " · 余额 "
                                                                    + balance;
                                            if (done > 0 && !all)
                                                message += "\n" + failure + "，逐只结果见聊天";
                                            reply(source, ticket, version, all, message);
                                        }));
        return 1;
    }

    private static void reply(
            CommandSourceStack source,
            StockTicket ticket,
            long version,
            boolean success,
            String message) {
        var player = source.getPlayer();
        if (player == null || player.hasDisconnected()) return;
        if (success) source.sendSuccess(() -> Component.literal("[股票] " + message), false);
        else error(source, message);
        if (ticket.tag() > 0 && StockUiNetwork.clientUi(player))
            StockUiNetwork.receipt(
                    player, new StockUiNetwork.Receipt(ticket.tag(), success, message));
        else if (version > 0 && version == StockDialogs.version(player.getUUID()))
            StockDialogs.receipt(source, message, success);
    }

    private static int check(CommandContext<CommandSourceStack> context, int days) {
        if (days == 0) {
            error(context.getSource(), "查询范围只能是 week、month、year 或 all");
            return 0;
        }
        cn.contribution.stock.StockUiNetwork.detail(
                context.getSource(), StringArgumentType.getString(context, "symbol"), days);
        return 1;
    }

    private static int days(String range) {
        return switch (range) {
            case "week" -> 7;
            case "month" -> 30;
            case "year" -> 360;
            case "all" -> -1;
            default -> 0;
        };
    }

    private static int retry(CommandContext<CommandSourceStack> context)
            throws CommandSyntaxException {
        UUID id;
        try {
            id = UUID.fromString(StringArgumentType.getString(context, "id"));
        } catch (IllegalArgumentException error) {
            error(context.getSource(), "请求 ID 格式无效");
            return 0;
        }
        String side = StringArgumentType.getString(context, "side");
        if (!side.equals("buy") && !side.equals("sell")) {
            error(context.getSource(), "交易方向只能是 buy 或 sell");
            return 0;
        }
        return trade(context, side.equals("buy"), id);
    }

    private static int batch(
            CommandContext<CommandSourceStack> context, UUID generated, boolean retry) {
        CommandSourceStack source = context.getSource();
        if (!RequestLimiter.allow(source)) {
            error(source, "操作过快，请稍后重试");
            return 0;
        }
        if (source.getPlayer() == null) {
            error(source, "请在游戏内交易");
            return 0;
        }
        StockService service = ContributionRuntime.stocks();
        if (service == null) {
            error(source, "股票市场尚未启动");
            return 0;
        }
        String side = StringArgumentType.getString(context, "side");
        if (!side.equals("buy") && !side.equals("sell")) {
            error(source, "方向只能是 buy 或 sell");
            return 0;
        }
        String ids = StringArgumentType.getString(context, "stockIds").strip();
        String[] parts = ids.split(",", -1);
        if (parts.length < 1 || parts.length > 20) {
            error(source, "一次最多选择 20 支股票");
            return 0;
        }
        List<String> symbols = new ArrayList<>();
        java.util.Set<Long> uniqueIds = new java.util.HashSet<>();
        try {
            for (String part : parts) {
                long id = Long.parseLong(part);
                if (id <= 0 || !uniqueIds.add(id)) throw new IllegalArgumentException();
                symbols.add(part);
            }
        } catch (IllegalArgumentException invalid) {
            error(source, "股票 ID 列表无效或重复");
            return 0;
        }
        int quantity = IntegerArgumentType.getInteger(context, "quantity");
        UUID request;
        try {
            request =
                    retry
                            ? UUID.fromString(StringArgumentType.getString(context, "id"))
                            : generated;
        } catch (IllegalArgumentException invalid) {
            error(source, "批量请求 ID 无效");
            return 0;
        }
        String retryCommand =
                "/stock batch-retry " + request + " " + side + " " + quantity + " " + ids;
        source.sendSuccess(
                () ->
                        Component.literal(
                                "[股票] 批量请求 ID " + request + "；逐只成交，失败可用 " + retryCommand + " 重试"),
                false);
        UUID player = source.getPlayer().getUUID();
        service.openBatch(player, request, ids, quantity, side.equals("buy"))
                .whenComplete(
                        (accepted, failure) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (failure != null) {
                                                        error(source, "批量请求登记失败；请保留原请求 ID 重试");
                                                        return;
                                                    }
                                                    if (!accepted) {
                                                        error(source, "批量请求 ID 已用于不同交易列表或参数");
                                                        return;
                                                    }
                                                    submitBatch(
                                                            source, service, player, request, side,
                                                            quantity, symbols);
                                                }));
        return 1;
    }

    private static void submitBatch(
            CommandSourceStack source,
            StockService service,
            UUID player,
            UUID request,
            String side,
            int quantity,
            List<String> symbols) {
        CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
        for (String symbol : symbols) {
            UUID itemRequest =
                    UUID.nameUUIDFromBytes(
                            (request + "|" + symbol).getBytes(StandardCharsets.UTF_8));
            chain =
                    chain.thenCompose(
                            ignored ->
                                    service.trade(
                                                    player,
                                                    symbol,
                                                    quantity,
                                                    side.equals("buy"),
                                                    itemRequest)
                                            .handle(
                                                    (result, failure) -> {
                                                        source.getServer()
                                                                .execute(
                                                                        () -> {
                                                                            if (failure != null)
                                                                                error(
                                                                                        source,
                                                                                        symbol
                                                                                                + " 数据暂时不可用，请保留批量请求"
                                                                                                + " ID 重试");
                                                                            else if (!result
                                                                                    .success())
                                                                                error(
                                                                                        source,
                                                                                        symbol
                                                                                                + "："
                                                                                                + result
                                                                                                        .message());
                                                                            else
                                                                                source.sendSuccess(
                                                                                        () ->
                                                                                                Component
                                                                                                        .literal(
                                                                                                                "[股票] "
                                                                                                                        + symbol
                                                                                                                        + "："
                                                                                                                        + result
                                                                                                                                .message()
                                                                                                                        + "，成交价 "
                                                                                                                        + result
                                                                                                                                .price()
                                                                                                                        + "，手续费 "
                                                                                                                        + result
                                                                                                                                .fee()
                                                                                                                        + "，余额 "
                                                                                                                        + result
                                                                                                                                .balance()),
                                                                                        false);
                                                                        });
                                                        return null;
                                                    }));
        }
    }

    private static int trade(CommandContext<CommandSourceStack> context, boolean buy, UUID id)
            throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        if (!RequestLimiter.allow(source)) {
            error(source, "操作过快，请稍后重试");
            return 0;
        }
        StockService service = ContributionRuntime.stocks();
        if (service == null) {
            error(source, "股票数据服务尚未启动");
            return 0;
        }
        UUID player = source.getPlayerOrException().getUUID();
        String symbol = StringArgumentType.getString(context, "symbol");
        int quantity = IntegerArgumentType.getInteger(context, "quantity");
        source.sendSuccess(
                () ->
                        Component.literal(
                                "[股票] 请求 ID："
                                        + id
                                        + "；网络异常时使用 /stock retry "
                                        + id
                                        + " "
                                        + (buy ? "buy" : "sell")
                                        + " "
                                        + com.mojang.brigadier.arguments.StringArgumentType
                                                .escapeIfRequired(symbol)
                                        + " "
                                        + quantity),
                false);
        service.trade(player, symbol, quantity, buy, id)
                .whenComplete(
                        (result, error) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (error != null) {
                                                        error(source, "数据暂时不可用，请使用原请求 ID 重试");
                                                        return;
                                                    }
                                                    if (!result.success()) {
                                                        error(source, result.message());
                                                        return;
                                                    }
                                                    source.sendSuccess(
                                                            () ->
                                                                    Component.literal(
                                                                            "[股票] "
                                                                                    + result
                                                                                            .message()
                                                                                    + "；股数 "
                                                                                    + result
                                                                                            .quantity()
                                                                                    + "，成交价 "
                                                                                    + result.price()
                                                                                    + "，手续费 "
                                                                                    + result.fee()
                                                                                    + "，当前余额 "
                                                                                    + result
                                                                                            .balance()),
                                                            false);
                                                }));
        return 1;
    }

    private static int claim(CommandContext<CommandSourceStack> context)
            throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        if (!RequestLimiter.allow(source)) {
            error(source, "操作过快，请稍后重试");
            return 0;
        }
        StockService service = ContributionRuntime.stocks();
        if (service == null) {
            error(source, "股票数据服务尚未启动");
            return 0;
        }
        UUID id = UUID.randomUUID();
        source.sendSuccess(() -> Component.literal("[股票] 退市返还请求 ID：" + id), false);
        service.claim(source.getPlayerOrException().getUUID(), id)
                .whenComplete(
                        (message, failure) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (failure != null) error(source, "退市返还暂时不可用");
                                                    else
                                                        source.sendSuccess(
                                                                () ->
                                                                        Component.literal(
                                                                                "[股票] " + message),
                                                                false);
                                                }));
        return 1;
    }

    private static void error(CommandSourceStack source, String message) {
        source.sendFailure(Component.literal("[股票] " + message));
    }
}
