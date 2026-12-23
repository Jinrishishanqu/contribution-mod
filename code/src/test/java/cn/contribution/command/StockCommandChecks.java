package cn.contribution.command;

import cn.contribution.stock.StockCommandSymbols;
import cn.contribution.stock.StockView;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;

import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * No running server, market or database is needed to complete and validate the real command tree.
 */
public final class StockCommandChecks {
    private final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
    private final CommandSourceStack source =
            new CommandSourceStack(
                    CommandSource.NULL,
                    Vec3.ZERO,
                    Vec2.ZERO,
                    null,
                    PermissionSet.ALL_PERMISSIONS,
                    Component.literal("test"),
                    null);

    private StockCommandChecks() {
        dispatcher.register(StockCommands.command());
    }

    public static void run() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var checks = new StockCommandChecks();
        checks.commands();
        checks.retries();
        checks.validation();
    }

    private void commands() throws Exception {
        for (var command :
                List.of(
                        "stock",
                        "stock ui_vanilla",
                        "stock portfolio",
                        "stock sectors",
                        "stock claim",
                        "stock ui 12 buy 3",
                        "stock order sell 42 3 96 480001",
                        "stock check 54",
                        "stock check brick week",
                        "stock browse risk all",
                        "stock batch buy 1 01,2",
                        "stock sell brick 10000")) {
            parse(command);
        }
        for (String symbol : List.of("天际建筑", "minecraft:brick", "54", "brick", "含 空格")) {
            String escaped = StringArgumentType.escapeIfRequired(symbol);
            check(
                    argument("stock check " + escaped + " month", "symbol").equals(symbol),
                    "quoted check");
            check(argument("stock buy " + escaped + " 1", "symbol").equals(symbol), "quoted buy");
            check(argument("stock sell " + escaped + " 1", "symbol").equals(symbol), "quoted sell");
        }
        for (String invalid :
                List.of(
                        "stock buy brick 0",
                        "stock sell 54 10001",
                        "stock check \"未闭合",
                        "stock batch buy 0 1,2",
                        "stock check brick week extra")) {
            var parsed = dispatcher.parse(invalid, source);
            check(
                    parsed.getReader().canRead() || parsed.getContext().getCommand() == null,
                    "invalid syntax accepted " + invalid);
        }
        hints("stock browse ", "name", "price", "change", "points", "budget", "owned", "risk");
        hints("stock browse price ", "all", "土建园林", "项目股", "退市", "天际建筑");
        hints("stock check brick ", "week", "month", "year", "all");
        hints("stock check \"天", "\"天际建筑\"");
        hints("stock sell minecraft", "\"minecraft:brick\"");
        hints("stock buy br", "brick");
        hints("stock buy brick ", "1");
        hints("stock batch ", "buy", "sell");
        var suggestions = hints("stock check ", "\"天际建筑\"", "\"minecraft:brick\"", "brick");
        for (String value : StockCommandSymbols.permanent()) {
            String escaped = StringArgumentType.escapeIfRequired(value);
            check(suggestions.contains(escaped), "missing permanent stock " + value);
            check(
                    argument("stock check " + escaped, "symbol").equals(value),
                    "unusable symbol hint");
        }
    }

    private void retries() throws Exception {
        UUID id = UUID.randomUUID();
        check(
                StockCommands.requestId(id.toString().toUpperCase(Locale.ROOT)).equals(id),
                "UUID case");
        hints("stock retry " + id + " ", "buy", "sell");
        hints("stock batch-retry " + id + " ", "buy", "sell");
        hints("stock retry " + id + " sell ", "\"红石智造\"", "redstone");
        String symbol = "项目 \"一号\" \\ 试验";
        String single = StockCommands.retryCommand(id, false, 2, symbol);
        check(argument(single.substring(1), "symbol").equals(symbol), "retry changed symbol");
        check(argument(single.substring(1), "side").equals("sell"), "retry changed direction");
        var ids = StockCommands.stockIds("03, 2, 0001");
        check(ids.equals(List.of("03", "2", "0001")), "preserve numeric spelling and ordering");
        String batch = StockCommands.batchRetryCommand(id, true, 3, ids);
        check(
                batch.equals("/stock batch-retry " + id + " buy 3 03,2,0001")
                        && argument(batch.substring(1), "stockIds").equals("03,2,0001"),
                "batch retry identity");
        for (String command : List.of(single, batch)) {
            var hint = StockCommands.retryHint(id, command.equals(batch), command);
            check(
                    hint.getString().contains(id.toString())
                            && hint.getSiblings().getLast().getStyle().getClickEvent()
                                    instanceof ClickEvent.SuggestCommand suggestion
                            && suggestion.command().equals(command),
                    "retry must only populate chat");
        }
        var replay = new StockView.TradeResult(true, "已完成", 54, 3, 33, 2, 594, true, 96);
        String receipt = StockCommands.receipt(replay, false);
        check(
                receipt.contains("#54")
                        && receipt.contains("原成交")
                        && receipt.contains("净得 94")
                        && receipt.contains("当前余额 594"),
                "replayed gross and current balance");
    }

    private void validation() throws Exception {
        check(StockCommands.buy("buy") && !StockCommands.buy("sell"), "buy and sell");
        check(
                StockCommands.days("week") == 7
                        && StockCommands.days("month") == 30
                        && StockCommands.days("year") == 360
                        && StockCommands.days("all") == -1,
                "price windows");
        check(
                StockCommands.filter(argument("stock browse name \"天际建筑\"", "filter"))
                                .equals("天际建筑")
                        && StockCommands.filter("采矿冶金").equals("采矿冶金")
                        && StockCommands.filter("#054").equals("#054"),
                "quoted and unquoted filters");
        for (String input :
                List.of("0", "-3", "+8", "000", "1234567890123456789", "", " ", "a\nb")) {
            reject(() -> StockCommands.symbol(input));
            reject(() -> StockCommands.filter(input));
        }
        for (String input : List.of("\"\"", "\"未闭合", "\"名称\" 多余", "#abc", "#0", "a".repeat(65)))
            reject(() -> StockCommands.filter(input));
        for (String input :
                List.of(
                        "1,01",
                        "0,1",
                        "1,+2",
                        "1,2,",
                        ",1",
                        "1，，3",
                        "1,  ,3",
                        "1,2.0",
                        "1234567890123456789",
                        "1,".repeat(20) + "2")) reject(() -> StockCommands.stockIds(input));
        for (String input : List.of("1-1-1-1-1", "no-id", "0123456789abcdef0123456789abcdef"))
            reject(() -> StockCommands.requestId(input));
        reject(() -> StockCommands.symbol("a".repeat(129)));
        reject(() -> StockCommands.buy("bid"));
        reject(() -> StockCommands.sort("unsorted"));
        reject(() -> StockCommands.days("day"));
    }

    private List<String> hints(String input, String... required) throws Exception {
        var values =
                dispatcher
                        .getCompletionSuggestions(dispatcher.parse(input, source))
                        .get()
                        .getList()
                        .stream()
                        .map(Suggestion::getText)
                        .toList();
        check(values.containsAll(List.of(required)), "suggestions for " + input + " got " + values);
        return values;
    }

    private String argument(String input, String argument) {
        return StringArgumentType.getString(parse(input), argument);
    }

    private CommandContext<CommandSourceStack> parse(String input) {
        var result = dispatcher.parse(input, source);
        check(!result.getReader().canRead() && result.getContext().getCommand() != null, input);
        return result.getContext().build(input);
    }

    @FunctionalInterface
    private interface Parse {
        void run() throws CommandSyntaxException;
    }

    private static void reject(Parse action) {
        try {
            action.run();
            throw new AssertionError("invalid stock argument accepted");
        } catch (CommandSyntaxException expected) {
            check(expected.getMessage().contains("[股票]"), "actionable argument error");
        }
    }

    private static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
    }
}
