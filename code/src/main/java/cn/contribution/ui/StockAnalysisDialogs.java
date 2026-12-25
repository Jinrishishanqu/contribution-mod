package cn.contribution.ui;

import static cn.contribution.ui.CommunityDialogs.*;

import static com.mojang.brigadier.arguments.IntegerArgumentType.*;
import static com.mojang.brigadier.arguments.LongArgumentType.*;

import static net.minecraft.commands.Commands.*;

import cn.contribution.runtime.ContributionRuntime;
import cn.contribution.stock.*;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.dialog.*;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** The same read models serve the optional chart receiver and vanilla dialogs. */
final class StockAnalysisDialogs {
    private StockAnalysisDialogs() {}

    private static final String DESK = "stock news";
    private static final DateTimeFormatter UTC =
            DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withZone(ZoneOffset.UTC);

    static void attach(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(
                literal("candles")
                        .then(
                                argument("id", longArg(1))
                                        .executes(x -> candles(x, 30, 1))
                                        .then(
                                                argument("days", integer(1, 360))
                                                        .executes(
                                                                x ->
                                                                        candles(
                                                                                x,
                                                                                getInteger(
                                                                                        x, "days"),
                                                                                1))
                                                        .then(
                                                                argument("page", integer(1, 12))
                                                                        .executes(
                                                                                x ->
                                                                                        candles(
                                                                                                x,
                                                                                                getInteger(
                                                                                                        x,
                                                                                                        "days"),
                                                                                                getInteger(
                                                                                                        x,
                                                                                                        "page")))))));
        root.then(
                literal("compare")
                        .executes(x -> compare(x.getSource(), 30, ""))
                        .then(
                                argument("days", integer(1, 360))
                                        .executes(
                                                x ->
                                                        compare(
                                                                x.getSource(),
                                                                getInteger(x, "days"),
                                                                ""))
                                        .then(
                                                argument("ids", StringArgumentType.greedyString())
                                                        .executes(
                                                                x ->
                                                                        compare(
                                                                                x.getSource(),
                                                                                getInteger(
                                                                                        x, "days"),
                                                                                StringArgumentType
                                                                                        .getString(
                                                                                                x,
                                                                                                "ids"))))));
        root.then(
                literal("events")
                        .executes(x -> events(x.getSource(), 0, 1))
                        .then(
                                argument("id", longArg(0))
                                        .executes(x -> events(x.getSource(), getLong(x, "id"), 1))
                                        .then(
                                                argument("page", integer(1, 10000))
                                                        .executes(
                                                                x ->
                                                                        events(
                                                                                x.getSource(),
                                                                                getLong(x, "id"),
                                                                                getInteger(
                                                                                        x,
                                                                                        "page"))))));
    }

    static LiteralArgumentBuilder<CommandSourceStack> detail() {
        return literal("detail")
                .executes(x -> investment(x.getSource(), 1))
                .then(
                        argument("page", integer(1, 1000000))
                                .executes(x -> investment(x.getSource(), getInteger(x, "page"))));
    }

    private static int candles(CommandContext<CommandSourceStack> ctx, int days, int page) {
        long stock = getLong(ctx, "id");
        var src = ctx.getSource();
        var player = src.getPlayer();
        if (player == null) return fail(src, "请在游戏内打开");
        var service = ContributionRuntime.insights();
        if (service == null) return fail(src, "行情服务尚未启动");
        var owner = player.getUUID();
        if (StockUiNetwork.analysisUi(player))
            return StockUiNetwork.analysis(
                    src,
                    () ->
                            service.chart(owner, stock, days, page)
                                    .thenApply(
                                            chart -> new StockAnalysisPayload.View(chart, null)));
        return run(
                src,
                () ->
                        service.chart(owner, stock, days, page)
                                .thenApply(StockAnalysisDialogs::chart));
    }

    static Dialog chart(StockAnalysis.Chart data) {
        if (data == null) return note("未找到公司报价，请核对股票编号", DESK);
        var lines = new ArrayList<String>();
        lines.add(dates(data.first(), data.last()) + " · " + data.page() + "/" + data.pages());
        lines.add("日 K 影线为高低，空心涨、实心跌，点为单一报价。今日收盘栏为最新价。");
        lines.add(
                "持仓均价 "
                        + (data.cost() > 0
                                ? String.format(Locale.ROOT, "%.2f 点", data.cost())
                                : "暂无持仓")
                        + " · 量为实成交股数，分红为全公司派发点数");
        lines.addAll(StockCandleText.plot(data));
        for (var b : data.bars().reversed()) {
            String row =
                    StockAnalysis.date(b.day())
                            + "   "
                            + (b.complete()
                                    ? "开 " + b.open() + " 高 " + b.high() + " 低 " + b.low() + " 收 "
                                            + b.close()
                                    : "报价 " + b.close());
            lines.add(
                    row
                            + " · 量 "
                            + b.volume()
                            + (b.fair() > 0 ? " · 基本 " + b.fair() : "")
                            + (b.dividend() > 0 ? " · 分红 " + b.dividend() : "")
                            + (b.events() > 0 ? " · 事件 " + b.events() : ""));
        }
        if (data.bars().isEmpty()) lines.add("区间内没有报价记录");
        var actions = new ArrayList<ActionButton>();
        String root = "stock candles " + data.id() + " ";
        if (data.page() > 1)
            actions.add(link("较新日期", root + data.days() + " " + (data.page() - 1)));
        if (data.page() < data.pages())
            actions.add(link("较早日期", root + data.days() + " " + (data.page() + 1)));
        for (int days : new int[] {7, 30, 90, 360})
            if (days != data.days()) actions.add(link("近 " + days + " 日", root + days));
        actions.add(link("公司事件", "stock events " + data.id()));
        actions.add(link("区间比较", "stock compare " + data.days()));
        actions.add(link("行情与交易", "stock check " + data.id() + " month"));
        return page(data.name() + " · 日 K 与成交量", lines, actions, DESK);
    }

    private static int compare(CommandSourceStack src, int days, String text) {
        List<Long> ids;
        try {
            ids = parseIds(text);
        } catch (IllegalArgumentException bad) {
            return fail(src, "请输入最多 12 个不同的公司编号，用英文逗号分隔");
        }
        var service = ContributionRuntime.insights();
        if (service == null) return fail(src, "行情服务尚未启动");
        if (StockUiNetwork.analysisUi(src.getPlayer()))
            return StockUiNetwork.analysis(
                    src,
                    () ->
                            service.compare(days, ids)
                                    .thenApply(comp -> new StockAnalysisPayload.View(null, comp)));
        return run(
                src, () -> service.compare(days, ids).thenApply(StockAnalysisDialogs::comparison));
    }

    static List<Long> parseIds(String text) {
        if (text.isEmpty()) return List.of();
        if (text.length() > 260) throw new IllegalArgumentException();
        var ids = new LinkedHashSet<Long>();
        for (String token : text.split(",", -1)) {
            String id = token.strip();
            if (!id.matches("[1-9][0-9]{0,18}") || !ids.add(Long.parseLong(id)) || ids.size() > 12)
                throw new IllegalArgumentException();
        }
        return List.copyOf(ids);
    }

    static String dates(long first, long last) {
        return StockAnalysis.date(first) + " 至 " + StockAnalysis.date(last) + " UTC";
    }

    static Dialog comparison(StockAnalysis.Comparison data) {
        var lines = new ArrayList<String>();
        var actions = new ArrayList<ActionButton>();
        if (data.last() < 0)
            return page(
                    "公司区间比较",
                    List.of("公司行情尚未开市，暂无可比较的日线。"),
                    List.of(link("刷新行情", "stock compare " + data.days() + data.filter())),
                    DESK);
        if (!data.lines().isEmpty()) lines.add(dates(data.first(), data.last()));
        lines.add("各自走势按区间高低缩放，点为缺报价。按首末实价比较，不含分红和手续费。");
        if (data.requested().size() > data.lines().size()) lines.add("部分公司编号未找到，仅列出已匹配公司。");
        for (var line : data.lines()) {
            int a = line.firstIndex(), b = line.lastIndex();
            lines.add(
                    line.name()
                            + "  "
                            + StockAnalysis.percent(line.change())
                            + (line.listed() > data.first() ? " · 上市不足整段" : ""));
            if (a >= 0)
                lines.add(
                        StockCandleText.trend(line.prices())
                                + "   "
                                + line.prices().get(a)
                                + " → "
                                + line.prices().get(b)
                                + "  ·  "
                                + StockAnalysis.date(data.first() + a)
                                + " 至 "
                                + StockAnalysis.date(data.first() + b));
            actions.add(
                    link(line.name() + " · 日 K", "stock candles " + line.id() + " " + data.days()));
        }
        if (data.lines().isEmpty()) lines.add("没有匹配的公司，请核对编号");
        for (int days : new int[] {7, 30, 90, 360})
            if (days != data.days())
                actions.add(link("近 " + days + " 日", "stock compare " + days + data.filter()));
        actions.add(link("公司事件", "stock events"));
        return page("公司区间比较", lines, actions, DESK);
    }

    private static int events(CommandSourceStack src, long stock, int page) {
        return run(
                src,
                () ->
                        ContributionRuntime.insights()
                                .events(stock)
                                .thenApply(all -> eventsPage(all, stock, page)));
    }

    static Dialog eventsPage(List<CompanyEvents.Event> all, long stock, int requested) {
        int pages = Math.max(1, Math.ceilDiv(all.size(), 7)),
                index = Math.clamp(requested, 1, pages);
        var lines = new ArrayList<String>();
        lines.add("近 365 天 · UTC · 仅作资讯，不参与定价");
        if (all.isEmpty()) lines.add("该范围内暂无公开公司事件");
        for (var e : all.subList((index - 1) * 7, Math.min(index * 7, all.size()))) {
            lines.add(
                    UTC.format(Instant.ofEpochSecond(e.seconds()))
                            + " · "
                            + e.name()
                            + "  #"
                            + e.stock());
            lines.add(e.headline() + "  ·  " + e.source());
        }
        var actions = new ArrayList<ActionButton>();
        if (index > 1) actions.add(link("上一页", "stock events " + stock + " " + (index - 1)));
        if (index < pages) actions.add(link("下一页", "stock events " + stock + " " + (index + 1)));
        if (stock > 0) {
            actions.add(link("所有公司", "stock events"));
            actions.add(link("日 K 与成交量", "stock candles " + stock));
        }
        actions.add(link("区间比较", "stock compare"));
        return page("公司事件 · " + index + " / " + pages, lines, actions, DESK);
    }

    private static int investment(CommandSourceStack src, int page) {
        return run(
                src,
                () ->
                        ContributionRuntime.insights()
                                .investment(src.getPlayer().getUUID(), page)
                                .thenApply(StockAnalysisDialogs::report));
    }

    static Dialog report(InvestmentReport r) {
        var lines = new ArrayList<String>();
        lines.add(
                "累计净收益 "
                        + r.profit()
                        + " 点  ·  已实现 "
                        + r.realized()
                        + "  ·  浮动 "
                        + r.floating()
                        + "  ·  分红 "
                        + r.dividends());
        lines.add(
                "买入投入 "
                        + r.invested()
                        + "  ·  卖出及清算净回款 "
                        + r.returned()
                        + "  ·  持仓市值 "
                        + r.value());
        lines.add("已含手续费 " + r.fees() + "  ·  另有待领 " + r.pending() + " 点，领取不重复计入收益");
        lines.add(
                r.mismatches() == 0
                        ? "买卖及清算已与当前、归档流水核对"
                        : "有 " + r.mismatches() + " 处记录待核对，请检查股票流水");
        lines.add(
                r.best().isEmpty() ? "暂无盈利公司" : "获利最多  " + r.best() + "  +" + r.bestGain() + " 点");
        lines.add(
                r.worst().isEmpty()
                        ? "暂无单笔亏损"
                        : "最大单笔亏损  " + r.worst() + "  " + r.worstLoss() + " 点");
        if (r.peakDay() >= 0)
            lines.add(
                    "持仓市值峰值  "
                            + r.peak()
                            + " 点  ·  "
                            + StockAnalysis.date(r.peakDay())
                            + " UTC 日线");
        if (r.skipped() > 0) lines.add(r.skipped() + " 个持股日缺少报价，未纳入峰值及区间计算");
        for (var e : r.industries())
            lines.add(
                    e.name()
                            + "  "
                            + e.value()
                            + " 点  ·  "
                            + String.format(Locale.ROOT, "%.1f%%", 100.0 * e.value() / r.value()));
        lines.add("同期价格收益  ·  " + r.samples() + " 个可比日");
        lines.add(
                "我的持仓 "
                        + StockAnalysis.percent(r.portfolioReturn())
                        + "   市场 "
                        + StockAnalysis.percent(r.benchmarkReturn()));
        lines.add("按可比相邻日连乘，不含分红。买入计日初、卖出计日末，个人含手续费。市场按十家常驻公司每日等权。");
        lines.add("交易回放  ·  " + r.trades() + " 笔  ·  " + r.page() + "/" + r.pages() + "  ·  UTC");
        for (var f : r.replay()) {
            String action =
                    switch (f.side()) {
                        case "BUY" -> "买入";
                        case "EXIT" -> "清算";
                        default -> "卖出";
                    };
            lines.add(
                    UTC.format(Instant.ofEpochSecond(f.hour() * 3600))
                            + "  "
                            + f.company()
                            + "  "
                            + action
                            + f.quantity()
                            + " 股");
            lines.add(
                    "毛额 "
                            + f.gross()
                            + "  ·  费 "
                            + f.fee()
                            + "  ·  净收支 "
                            + f.net()
                            + (f.side().equals("BUY") ? "" : "  ·  实现 " + f.gain()));
        }
        var actions = new ArrayList<ActionButton>();
        if (r.page() > 1) actions.add(link("较新成交", "stock record detail " + (r.page() - 1)));
        if (r.page() < r.pages())
            actions.add(link("较早成交", "stock record detail " + (r.page() + 1)));
        actions.add(link("持仓", "stock portfolio"));
        actions.add(link("账户流水", "contribution history"));
        actions.add(link("快讯", "stock news"));
        return page("个人投资报告", lines, actions, "stock record");
    }
}
