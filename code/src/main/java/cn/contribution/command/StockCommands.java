package cn.contribution.command;

import cn.contribution.industry.BuiltInIndustry;
import cn.contribution.runtime.ContributionRuntime;
import cn.contribution.stock.StockCommandSymbols;
import cn.contribution.stock.StockService;
import cn.contribution.stock.StockTicket;
import cn.contribution.stock.StockTrading;
import cn.contribution.stock.StockUiNetwork;
import cn.contribution.stock.StockView;
import cn.contribution.ui.StockDialogs;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class StockCommands {
    private static final List<String> SORTS =
            List.of("name", "price", "change", "points", "budget", "owned", "risk");

    private StockCommands() {}

    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return cn.contribution.ui.InsightDialogs.attach(Commands.literal("stock"))
                .executes(
                        context -> {
                            StockUiNetwork.openDefault(context.getSource());
                            return 1;
                        })
                .then(
                        Commands.literal("ui_vanilla")
                                .executes(
                                        context -> {
                                            StockUiNetwork.openVanilla(context.getSource());
                                            return 1;
                                        }))
                .then(Commands.literal("sectors").executes(StockCommands::sectors))
                .then(
                        Commands.literal("ui")
                                .then(
                                        Commands.argument(
                                                        "action", StringArgumentType.greedyString())
                                                .executes(StockCommands::ui)))
                .then(
                        Commands.literal("order")
                                .then(
                                        Commands.argument(
                                                        "ticket", StringArgumentType.greedyString())
                                                .executes(
                                                        context ->
                                                                order(
                                                                        context.getSource(),
                                                                        StringArgumentType
                                                                                .getString(
                                                                                        context,
                                                                                        "ticket")))))
                .then(side("buy", true))
                .then(side("sell", false))
                .then(
                        Commands.literal("portfolio")
                                .executes(
                                        context -> {
                                            StockUiNetwork.portfolio(context.getSource());
                                            return 1;
                                        }))
                .then(
                        Commands.literal("browse")
                                .then(
                                        Commands.argument("sort", StringArgumentType.word())
                                                .suggests(
                                                        CommandHints.choices(
                                                                SORTS.toArray(String[]::new)))
                                                .executes(context -> browse(context, "all"))
                                                .then(
                                                        Commands.argument(
                                                                        "filter",
                                                                        StringArgumentType
                                                                                .greedyString())
                                                                .suggests(filterHints())
                                                                .executes(
                                                                        context ->
                                                                                browse(
                                                                                        context,
                                                                                        StringArgumentType
                                                                                                .getString(
                                                                                                        context,
                                                                                                        "filter"))))))
                .then(Commands.literal("batch").then(batchArguments(false)))
                .then(
                        Commands.literal("batch-retry")
                                .then(
                                        Commands.argument("id", StringArgumentType.word())
                                                .then(batchArguments(true))))
                .then(
                        Commands.literal("check")
                                .then(
                                        symbolArgument()
                                                .executes(context -> check(context, 360))
                                                .then(
                                                        Commands.argument(
                                                                        "range",
                                                                        StringArgumentType.word())
                                                                .suggests(
                                                                        CommandHints.choices(
                                                                                "week", "month",
                                                                                "year", "all"))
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
                                                        direction()
                                                                .then(
                                                                        symbolArgument()
                                                                                .then(
                                                                                        quantity()
                                                                                                .executes(
                                                                                                        StockCommands
                                                                                                                ::retry))))));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, Integer> quantity() {
        return Commands.argument(
                        "quantity", IntegerArgumentType.integer(1, StockTrading.MAX_SHARES))
                .suggests(CommandHints.choices("1", "2", "4", "8"));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> direction() {
        return Commands.argument("side", StringArgumentType.word())
                .suggests(CommandHints.choices("buy", "sell"));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> batchArguments(
            boolean retry) {
        return direction()
                .then(
                        quantity()
                                .then(
                                        Commands.argument(
                                                        "stockIds",
                                                        StringArgumentType.greedyString())
                                                .executes(context -> batch(context, retry))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> side(String name, boolean buy) {
        return Commands.literal(name)
                .then(
                        symbolArgument()
                                .then(
                                        quantity()
                                                .executes(
                                                        context ->
                                                                trade(
                                                                        context,
                                                                        buy,
                                                                        UUID.randomUUID()))));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> symbolArgument() {
        return Commands.argument("symbol", StringArgumentType.string())
                .suggests(
                        (context, builder) -> {
                            String raw = builder.getRemaining();
                            boolean quoted =
                                    !raw.isEmpty()
                                            && StringReader.isQuotedStringStart(raw.charAt(0));
                            String prefix =
                                    (quoted ? raw.substring(1) : raw).toLowerCase(Locale.ROOT);
                            for (String value : StockCommandSymbols.permanent()) {
                                if (!value.startsWith(prefix)) continue;
                                builder.suggest(
                                        quoted
                                                ? raw.charAt(0) + value + raw.charAt(0)
                                                : StringArgumentType.escapeIfRequired(value));
                            }
                            return builder.buildFuture();
                        });
    }

    private static SuggestionProvider<CommandSourceStack> filterHints() {
        var values = new ArrayList<>(List.of("all", "常驻公司", "项目股", "退市"));
        for (var industry : BuiltInIndustry.values()) values.add(industry.displayName());
        values.addAll(StockCommandSymbols.permanent());
        return CommandHints.choices(values.toArray(String[]::new));
    }

    private static int sectors(CommandContext<CommandSourceStack> context) {
        var source = context.getSource();
        if (source.getPlayer() == null || ContributionRuntime.stocks() == null) {
            error(source, source.getPlayer() == null ? "请在游戏内查看公司与行业简报" : "股票市场尚未启动");
            return 0;
        }
        if (!RequestLimiter.allow(source)) {
            error(source, "操作过快，请稍后重试");
            return 0;
        }
        StockDialogs.sectors(source);
        return 1;
    }

    private static int ui(CommandContext<CommandSourceStack> context) {
        var source = context.getSource();
        if (source.getPlayer() == null || !RequestLimiter.allow(source)) {
            error(source, source.getPlayer() == null ? "请在游戏内使用股票界面" : "操作过快，请稍后重试");
            return 0;
        }
        return StockDialogs.ui(source, StringArgumentType.getString(context, "action"));
    }

    private static int browse(CommandContext<CommandSourceStack> context, String input)
            throws CommandSyntaxException {
        String sort = sort(StringArgumentType.getString(context, "sort"));
        String term = filter(input);
        var player = context.getSource().getPlayerOrException();
        StockUiNetwork.useVanilla(player.getUUID());
        StockDialogs.market(context.getSource(), 0, sort, term);
        return 1;
    }

    private static CommandSyntaxException invalid(String message) {
        return new SimpleCommandExceptionType(Component.literal("[股票] " + message)).create();
    }

    static String sort(String sort) throws CommandSyntaxException {
        if (!SORTS.contains(sort))
            throw invalid(
                    "排序可用 name、price、change、points、budget、owned，旧股还可用 risk。示例 /stock browse price"
                            + " 项目股");
        return sort;
    }

    static String filter(String input) throws CommandSyntaxException {
        String term = input.strip();
        if (!term.isEmpty() && StringReader.isQuotedStringStart(term.charAt(0))) {
            var reader = new StringReader(term);
            try {
                term = reader.readQuotedString().strip();
            } catch (CommandSyntaxException malformed) {
                throw invalid("筛选词的引号或转义不完整。示例 /stock browse price \"天际建筑\"");
            }
            if (reader.canRead()) throw invalid("引号后还有多余内容，请把完整筛选词放在同一对引号内");
        }
        if (term.isBlank()
                || term.length() > 64
                || input.codePoints().anyMatch(Character::isISOControl))
            throw invalid("筛选词须为 1–64 个字符。查看全部请填写 all 或省略筛选词");
        if (term.startsWith("#")) {
            if (!validId(term.substring(1))) throw invalid("编号筛选应写成 #54 或 54，请使用市场上的实际编号");
        } else if (looksNumeric(term) && !validId(term)) {
            throw invalid("股票编号须为 1–18 位正整数");
        }
        return term;
    }

    static String symbol(String raw) throws CommandSyntaxException {
        if (raw.isBlank()
                || raw.length() > 128
                || !raw.strip().equals(raw)
                || raw.codePoints().anyMatch(Character::isISOControl)) {
            throw invalid("股票名称或物品路径须为 1–128 个字符，首尾不能有空格。示例 /stock check \"天际建筑\" month");
        }
        if (raw.startsWith("#") || looksNumeric(raw) && !validId(raw))
            throw invalid("股票编号须为 1–18 位正整数，不带 #。示例 /stock check 54 month");
        return raw;
    }

    private static boolean looksNumeric(String text) {
        int start = text.startsWith("-") || text.startsWith("+") ? 1 : 0;
        for (int i = start; i < text.length(); i++)
            if (!Character.isDigit(text.charAt(i))) return false;
        return true;
    }

    private static boolean validId(String text) {
        // The service resolves exactly 1–18 ASCII digits as a stock ID. Preserve leading zeroes for
        // replay.
        if (text.isEmpty() || text.length() > 18) return false;
        boolean positive = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < '0' || c > '9') return false;
            positive |= c != '0';
        }
        return positive;
    }

    static List<String> stockIds(String raw) throws CommandSyntaxException {
        String[] parts = raw.split(",", 21);
        if (parts.length > 20) throw invalid("一次最多选择 20 只股票，请拆成多个批次");
        var ids = new ArrayList<String>(parts.length);
        var unique = new HashSet<Long>();
        for (String part : parts) {
            String id = part.strip();
            if (!validId(id) || part.codePoints().anyMatch(Character::isISOControl))
                throw invalid("第 " + (ids.size() + 1) + " 个编号无效。请用英文逗号分隔 1–18 位正整数，例如 16,25,54");
            if (!unique.add(Long.parseLong(id))) throw invalid("股票编号 " + id + " 重复。同一批每只股票只能出现一次");
            ids.add(id);
        }
        return List.copyOf(ids);
    }

    static UUID requestId(String input) throws CommandSyntaxException {
        try {
            UUID id = UUID.fromString(input);
            if (id.toString().equalsIgnoreCase(input)) return id;
        } catch (IllegalArgumentException ignored) {
            // UUID.fromString also accepts abbreviated groups. Only accept complete IDs from
            // receipts.
        }
        throw invalid("请求 ID 须为完整 UUID。请点击原回执中的重试提示填入命令");
    }

    static boolean buy(String side) throws CommandSyntaxException {
        return switch (side) {
            case "buy" -> true;
            case "sell" -> false;
            default -> throw invalid("交易方向只能是 buy（买入）或 sell（卖出）");
        };
    }

    static int days(String range) throws CommandSyntaxException {
        return switch (range) {
            case "week" -> 7;
            case "month" -> 30;
            case "year" -> 360;
            case "all" -> -1;
            default -> throw invalid("请选择 week（7 日）、month（30 日）、year（360 日）或 all（全部）");
        };
    }

    private static int check(CommandContext<CommandSourceStack> context, int days)
            throws CommandSyntaxException {
        String symbol = symbol(StringArgumentType.getString(context, "symbol"));
        StockUiNetwork.detail(context.getSource(), symbol, days);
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
                                                    total += result.gross();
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
                                                                    + " 股，成交额 "
                                                                    + total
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

    private static int retry(CommandContext<CommandSourceStack> context)
            throws CommandSyntaxException {
        UUID id = requestId(StringArgumentType.getString(context, "id"));
        boolean buy = buy(StringArgumentType.getString(context, "side"));
        return trade(context, buy, id);
    }

    static String retryCommand(UUID request, boolean buy, int quantity, String symbol) {
        return "/stock retry "
                + request
                + (buy ? " buy " : " sell ")
                + StringArgumentType.escapeIfRequired(symbol)
                + " "
                + quantity;
    }

    static String batchRetryCommand(UUID request, boolean buy, int quantity, List<String> ids) {
        return "/stock batch-retry "
                + request
                + (buy ? " buy " : " sell ")
                + quantity
                + " "
                + String.join(",", ids);
    }

    static Component retryHint(UUID request, boolean batch, String command) {
        return Component.literal(
                        (batch ? "[股票] 批量请求 ID " : "[股票] 请求 ID ")
                                + request
                                + (batch ? "，逐只成交。" : "。")
                                + "结果不明时先查 /stock portfolio 和流水。")
                .append(
                        Component.literal("[填入原请求重试命令]")
                                .withStyle(
                                        style ->
                                                style.withUnderlined(true)
                                                        .withClickEvent(
                                                                new ClickEvent.SuggestCommand(
                                                                        command))));
    }

    private static int batch(CommandContext<CommandSourceStack> context, boolean retry)
            throws CommandSyntaxException {
        var source = context.getSource();
        if (!RequestLimiter.allow(source)) {
            error(source, "操作过快，请稍后重试");
            return 0;
        }
        UUID player = source.getPlayerOrException().getUUID();
        boolean buy = buy(StringArgumentType.getString(context, "side"));
        int quantity = IntegerArgumentType.getInteger(context, "quantity");
        var symbols = stockIds(StringArgumentType.getString(context, "stockIds"));
        UUID request =
                retry ? requestId(StringArgumentType.getString(context, "id")) : UUID.randomUUID();
        StockService service = ContributionRuntime.stocks();
        if (service == null) {
            error(source, "股票市场尚未启动");
            return 0;
        }
        String command = batchRetryCommand(request, buy, quantity, symbols);
        source.sendSuccess(() -> retryHint(request, true, command), false);
        service.openBatch(player, request, String.join(",", symbols), quantity, buy)
                .whenComplete(
                        (accepted, failure) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (failure != null) {
                                                        error(
                                                                source,
                                                                "批量请求登记结果待核实。请先查持仓和流水，再用原批量请求 ID"
                                                                        + " 重试");
                                                    } else if (!accepted) {
                                                        error(
                                                                source,
                                                                "批量请求 ID 已使用。请保留原方向、每只股数、编号写法及顺序");
                                                    } else {
                                                        submitBatch(
                                                                source, service, player, request,
                                                                buy, quantity, symbols);
                                                    }
                                                }));
        return 1;
    }

    private static void submitBatch(
            CommandSourceStack source,
            StockService service,
            UUID player,
            UUID request,
            boolean buy,
            int quantity,
            List<String> symbols) {
        CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
        for (String symbol : symbols) {
            // Preserve the request identity used by old receipts, including any leading zeroes.
            UUID itemRequest =
                    UUID.nameUUIDFromBytes(
                            (request + "|" + symbol).getBytes(StandardCharsets.UTF_8));
            chain =
                    chain.thenCompose(
                            ignored ->
                                    submit(
                                            source,
                                            service,
                                            player,
                                            symbol,
                                            quantity,
                                            buy,
                                            itemRequest,
                                            true));
        }
    }

    private static int trade(CommandContext<CommandSourceStack> context, boolean buy, UUID id)
            throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        if (!RequestLimiter.allow(source)) {
            error(source, "操作过快，请稍后重试");
            return 0;
        }
        UUID player = source.getPlayerOrException().getUUID();
        String symbol = symbol(StringArgumentType.getString(context, "symbol"));
        int quantity = IntegerArgumentType.getInteger(context, "quantity");
        StockService service = ContributionRuntime.stocks();
        if (service == null) {
            error(source, "股票数据服务尚未启动");
            return 0;
        }
        source.sendSuccess(
                () -> retryHint(id, false, retryCommand(id, buy, quantity, symbol)), false);
        submit(source, service, player, symbol, quantity, buy, id, false);
        return 1;
    }

    private static CompletableFuture<Void> submit(
            CommandSourceStack source,
            StockService service,
            UUID player,
            String symbol,
            int quantity,
            boolean buy,
            UUID id,
            boolean batch) {
        return service.trade(player, symbol, quantity, buy, id)
                .handle(
                        (result, failure) -> {
                            source.getServer()
                                    .execute(
                                            () -> {
                                                if (source.getPlayer() == null
                                                        || source.getPlayer().hasDisconnected())
                                                    return;
                                                String prefix = batch ? "#" + symbol + " " : "";
                                                if (failure != null) {
                                                    error(
                                                            source,
                                                            prefix
                                                                    + "成交结果待核实，请先查持仓和流水，再用原"
                                                                    + (batch ? "批量" : "")
                                                                    + "请求 ID 重试");
                                                } else if (!result.success()) {
                                                    error(source, prefix + result.message());
                                                } else {
                                                    source.sendSuccess(
                                                            () ->
                                                                    Component.literal(
                                                                            receipt(result, buy)),
                                                            false);
                                                }
                                            });
                            return null;
                        });
    }

    static String receipt(StockView.TradeResult result, boolean buy) {
        return "[股票] #"
                + result.stockId()
                + " "
                + result.message()
                + (result.replay() ? " · 原成交 " : " · ")
                + result.quantity()
                + " 股，成交额 "
                + result.gross()
                + (buy
                        ? "，实付 " + (result.gross() + result.fee())
                        : "，净得 " + (result.gross() - result.fee()))
                + "，手续费 "
                + result.fee()
                + "，当前余额 "
                + result.balance();
    }

    private static int claim(CommandContext<CommandSourceStack> context)
            throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        if (!RequestLimiter.allow(source)) {
            error(source, "操作过快，请稍后重试");
            return 0;
        }
        UUID player = source.getPlayerOrException().getUUID();
        StockService service = ContributionRuntime.stocks();
        if (service == null) {
            error(source, "股票数据服务尚未启动");
            return 0;
        }
        UUID id = UUID.randomUUID();
        source.sendSuccess(() -> Component.literal("[股票] 领取分红、清算及退市余款，请求 ID " + id), false);
        service.claim(player, id)
                .whenComplete(
                        (message, failure) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (failure != null)
                                                        error(
                                                                source,
                                                                "股票余款领取结果待核实。先检查账户流水，仍有余款时再执行"
                                                                        + " /stock claim");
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
