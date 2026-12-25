package cn.contribution.ui;

import static cn.contribution.ui.CommunityDialogs.*;

import static com.mojang.brigadier.arguments.IntegerArgumentType.*;
import static com.mojang.brigadier.arguments.LongArgumentType.*;
import static com.mojang.brigadier.arguments.StringArgumentType.*;

import static net.minecraft.commands.Commands.*;

import cn.contribution.runtime.ContributionRuntime;
import cn.contribution.stock.InvestmentRecord;
import cn.contribution.stock.MarketInsights;
import cn.contribution.stock.MarketInsights.*;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.dialog.*;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

public final class InsightDialogs {
    private InsightDialogs() {}

    private static final String DESK = "stock news";
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneOffset.ofHours(8));

    private static String hour(long h) {
        return DATE.format(Instant.ofEpochSecond(h * 3600));
    }

    private static MarketInsights api() {
        return ContributionRuntime.insights();
    }

    private static int load(
            CommandSourceStack source, Function<UUID, CompletableFuture<Dialog>> request) {
        return run(source, () -> request.apply(source.getPlayer().getUUID()));
    }

    public static LiteralArgumentBuilder<CommandSourceStack> attach(
            LiteralArgumentBuilder<CommandSourceStack> root) {
        StockAnalysisDialogs.attach(root);
        root.then(literal("news").executes(x -> news(x.getSource(), false)));
        root.then(
                literal("report")
                        .then(
                                argument("id", longArg(1))
                                        .executes(
                                                x ->
                                                        load(
                                                                x.getSource(),
                                                                id ->
                                                                        api().report(
                                                                                        id,
                                                                                        getLong(
                                                                                                x,
                                                                                                "id"))
                                                                                .thenApply(
                                                                                        InsightDialogs
                                                                                                ::report)))));
        var watch = literal("watch").executes(x -> news(x.getSource(), true));
        for (String op : List.of("add", "remove", "above", "below")) {
            var branch = argument("id", longArg(1));
            if (op.equals("add") || op.equals("remove")) branch.executes(x -> watch(x, op, 0));
            else
                branch.then(
                        argument("price", integer(1))
                                .executes(x -> watch(x, op, getInteger(x, "price"))));
            watch.then(literal(op).then(branch));
        }
        root.then(watch);
        root.then(
                literal("record")
                        .then(StockAnalysisDialogs.detail())
                        .executes(
                                x ->
                                        load(
                                                x.getSource(),
                                                id ->
                                                        api().record(id)
                                                                .thenApply(
                                                                        InsightDialogs
                                                                                ::recordPage))));
        root.then(
                literal("album")
                        .executes(x -> album(x.getSource(), null, 1))
                        .then(
                                argument("player", word())
                                        .executes(
                                                x ->
                                                        album(
                                                                x.getSource(),
                                                                getString(x, "player"),
                                                                1))
                                        .then(
                                                argument("page", integer(1, 100000))
                                                        .executes(
                                                                x ->
                                                                        album(
                                                                                x.getSource(),
                                                                                getString(
                                                                                        x,
                                                                                        "player"),
                                                                                getInteger(
                                                                                        x,
                                                                                        "page"))))));
        root.then(
                literal("contest")
                        .executes(x -> contest(x.getSource(), false))
                        .then(literal("last").executes(x -> contest(x.getSource(), true)))
                        .then(
                                literal("pick")
                                        .then(
                                                argument("id", longArg(1))
                                                        .executes(
                                                                x ->
                                                                        pick(
                                                                                x.getSource(),
                                                                                getLong(x, "id")))))
                        .then(
                                literal("enter")
                                        .then(
                                                argument("id", longArg(1))
                                                        .then(
                                                                argument("week", longArg(0))
                                                                        .then(
                                                                                argument(
                                                                                                "price",
                                                                                                integer(
                                                                                                        1))
                                                                                        .executes(
                                                                                                InsightDialogs
                                                                                                        ::enter))))));
        root.then(
                literal("pin")
                        .then(
                                argument("id", longArg(0))
                                        .executes(
                                                x ->
                                                        load(
                                                                x.getSource(),
                                                                viewer ->
                                                                        api().pin(
                                                                                        viewer,
                                                                                        getLong(
                                                                                                x,
                                                                                                "id"))
                                                                                .thenApply(
                                                                                        msg ->
                                                                                                note(
                                                                                                        msg,
                                                                                                        "profile"))))));
        return root;
    }

    private static int watch(CommandContext<CommandSourceStack> x, String op, int price) {
        int dir = op.equals("above") ? 1 : op.equals("below") ? -1 : 0;
        return load(
                x.getSource(),
                id ->
                        api().watch(id, getLong(x, "id"), op.equals("remove"), dir, price)
                                .thenApply(msg -> note(msg, "stock watch")));
    }

    private static int news(CommandSourceStack src, boolean watch) {
        return load(src, id -> api().news(id).thenApply(data -> desk(data, watch)));
    }

    private static ActionButton quoteButton(Quote q, boolean watch) {
        String label = (q.watching() ? "★ " : "") + DialogStyle.cut(q.name(), 7);
        String price = Integer.toString(q.price());
        if (watch && q.direction() != 0) price += (q.direction() > 0 ? " ≥" : " ≤") + q.target();
        String hint =
                q.name()
                        + " #"
                        + q.id()
                        + "  ·  "
                        + (q.project() ? "限时项目" : "常驻公司")
                        + "\n现价 "
                        + q.price()
                        + "  ·  业绩价 "
                        + q.fair()
                        + q.alert()
                        + "\n近 24 小时 "
                        + q.day()
                        + " 分  ·  近七天 "
                        + q.week()
                        + " 分\n"
                        + (q.closing() ? "只可卖出  ·  " : "")
                        + "查看价格组成和到价提醒";
        return StockDialogSession.command(
                DialogStyle.entry(
                        null,
                        label,
                        price,
                        q.closing()
                                ? DialogStyle.MUTED
                                : q.watching() ? DialogStyle.GOLD : DialogStyle.JADE,
                        hint),
                "stock report " + q.id());
    }

    static Dialog desk(Daily data, boolean watch) {
        var lines = new ArrayList<String>();
        if (data.hour() < 0) lines.add("公司行情暂未就绪。");
        else lines.add("行情截至 " + hour(data.hour()) + "（北京时间）");
        if (!watch) lines.addAll(data.headlines());
        var actions = new ArrayList<ActionButton>();
        for (var q : data.quotes()) if (!watch || q.watching()) actions.add(quoteButton(q, watch));
        if (watch) {
            if (actions.isEmpty()) lines.add("暂无自选。到市场快讯点选公司，加入自选并设置价格提醒。");
            else lines.add("现价后的 ≥ 或 ≤ 为提醒条件。点选股票可调整提醒。");
            actions.add(link("市场快讯", DESK));
        } else {
            if (!actions.isEmpty()) lines.add("★ 表示已自选。悬停看业绩，点选查看季报和到价提醒。");
            actions.add(link("我的自选", "stock watch"));
        }
        actions.add(link("投资档案", "stock record"));
        actions.add(link("区间比较", "stock compare"));
        actions.add(link("公司事件", "stock events"));
        actions.add(link("股东纪念册", "stock album"));
        actions.add(link("模拟周赛", "stock contest"));
        actions.add(link("服务器周报", "weekly"));
        actions.add(link("刷新本页", watch ? "stock watch" : DESK));
        var view =
                ContributionDialogs.create(
                        "stock", watch ? "我的自选" : "方块财经 · 市场快讯", lines, List.of(), actions, 2);
        return DialogLinks.origin(
                watch ? "stock watch" : DESK,
                ContributionDialogs.cancelTo(view, link("返回市场", "stock")));
    }

    static Dialog report(Report report) {
        if (report == null) return note("股票已退市或报价暂不可用", DESK);
        var q = report.quote();
        var lines = new ArrayList<String>();
        lines.add(hour(report.hour()) + " · " + (q.closing() ? "只可卖出" : "在市") + q.alert());
        lines.add(
                "现价 "
                        + q.price()
                        + " = 业绩价 "
                        + q.fair()
                        + " + 持仓溢价 "
                        + (q.price() - q.fair())
                        + " · 发行 "
                        + q.supply()
                        + " 股");
        lines.add("近 24 小时 " + q.day() + " 分 · 近七天 " + q.week() + " 分");
        if (q.project()) lines.add("限时项目无季度分红，参与后在纪念册保留本期票根。");
        else {
            lines.add(
                    "本周预算 "
                            + q.budget()
                            + " 点 · 上周分配 "
                            + q.distributed()
                            + " / "
                            + q.previous()
                            + " 点");
            lines.add(quarter(report.current()));
            lines.add(quarter(report.last()));
            lines.add("季度按 UTC 划分。自有记录起汇总有效分和实际分配，价格为首末可用日线值。");
        }

        lines.add("自选提醒触发一次后自动停止，保留自选。可修改目标价后重新设置。");
        var actions = new ArrayList<ActionButton>();
        actions.add(
                link(
                        q.watching() ? "移出自选" : "加入自选",
                        "stock watch " + (q.watching() ? "remove " : "add ") + q.id()));
        actions.add(link("行情与交易", "stock check " + q.id() + " month"));
        actions.add(link("日 K 与成交量", "stock candles " + q.id()));
        actions.add(link("公司事件", "stock events " + q.id()));
        actions.add(
                ContributionDialogs.template(
                        "涨至目标提醒", "stock watch above " + q.id() + " $(price)"));
        actions.add(
                ContributionDialogs.template(
                        "跌至目标提醒", "stock watch below " + q.id() + " $(price)"));
        if (q.watching() && q.direction() != 0)
            actions.add(link("仅取消提醒", "stock watch add " + q.id()));
        actions.add(link("我的自选", "stock watch"));
        var view =
                ContributionDialogs.create(
                        "stock",
                        q.name() + " · " + (q.project() ? "项目动态" : "公司季报"),
                        lines,
                        List.of(
                                ContributionDialogs.input(
                                        "price",
                                        "提醒目标价（点）",
                                        Integer.toString(
                                                q.direction() != 0 ? q.target() : q.price() + 1),
                                        9)),
                        actions,
                        2);
        return ContributionDialogs.cancelTo(view, link("返回市场快讯", DESK));
    }

    private static String quarter(Quarter q) {
        if (!q.covered()) return q.label() + " · 暂无季度记录";
        String prices = q.opening() > 0 ? " · 价格 " + q.opening() + " → " + q.close() : "";
        return q.label()
                + " · 从 "
                + hour(q.start())
                + " 起 · 有效分 "
                + q.work()
                + " · 分配 "
                + q.payout()
                + " / "
                + q.budget()
                + prices;
    }

    static Dialog recordPage(InvestmentRecord r) {
        var lines = new ArrayList<String>();
        lines.add("累计实现 " + r.realized() + " 点 · 持仓浮动 " + r.floating() + " 点");
        lines.add(r.trades() + " 笔成交 · 已含手续费 " + r.fees() + " · 最大回撤 " + r.drawdown() + " 点");
        lines.add("仅计公司及项目买卖与清算，不含分红、旧股兑回。回撤按逐笔已实现盈亏计算。");
        if (r.trades() > 0) {
            lines.add("最近 " + r.curve().size() + " 个成交日 · 已实现盈亏");
            lines.add(r.chart());
            lines.add("最近成交 · UTC 日期及净收支");
            lines.addAll(r.history());
        } else lines.add("暂无成交记录");
        return page(
                "我的投资档案",
                lines,
                List.of(
                        link("投资报告与回放", "stock record detail"),
                        link("查看持仓", "stock portfolio"),
                        link("查看股票流水", "contribution history type=STOCK"),
                        link("股东纪念册", "stock album"),
                        link("市场快讯", DESK)),
                DESK);
    }

    private static int album(CommandSourceStack src, String name, int index) {
        return load(
                src,
                id ->
                        api().album(id, name, index)
                                .thenApply(
                                        a -> {
                                            if (!a.message().isBlank())
                                                return note(a.message(), DESK);
                                            var lines = new ArrayList<String>();
                                            lines.add("常驻公司连续持股跨过两个周一结算点可得徽章。买入限时项目可得当期票根。");
                                            for (var ticket : a.tickets())
                                                lines.add(
                                                        (ticket.kind().equals("股东徽章") ? "◆ " : "◇ ")
                                                                + ticket.name()
                                                                + " · "
                                                                + ticket.kind()
                                                                + " #"
                                                                + ticket.id()
                                                                + " · "
                                                                + hour(ticket.hour()));
                                            if (a.tickets().isEmpty()) lines.add("暂无纪念品。");
                                            String root = "stock album " + a.owner() + " ";
                                            var actions = new ArrayList<ActionButton>();
                                            if (a.self()) {
                                                lines.add("主动佩戴的徽章会公开展示在主页，即使图鉴设为私密。");
                                                for (var ticket : a.tickets())
                                                    if (ticket.kind().equals("股东徽章"))
                                                        actions.add(
                                                                link(
                                                                        "展示 · " + ticket.name(),
                                                                        "stock pin "
                                                                                + ticket.id()));
                                                actions.add(link("摘下股东徽章", "stock pin 0"));
                                            }
                                            if (index > 1)
                                                actions.add(link("上一页", root + (index - 1)));
                                            if (a.more())
                                                actions.add(link("下一页", root + (index + 1)));
                                            actions.add(link("个人主页", "profile view " + a.owner()));
                                            actions.add(link("市场快讯", DESK));
                                            return DialogLinks.origin(
                                                    root + index,
                                                    page(
                                                            a.owner() + " 的股东纪念册 · " + index,
                                                            lines,
                                                            actions,
                                                            DESK));
                                        }));
    }

    private static int contest(CommandSourceStack src, boolean last) {
        return load(src, id -> api().contest(id, last).thenApply(c -> contestPage(c, last)));
    }

    static Dialog contestPage(Contest data, boolean last) {
        if (data.week() < 0) return note("市场尚未开放", DESK);
        var lines = new ArrayList<String>();
        lines.add("结算 " + hour(data.week() + 168) + "（北京时间） · 模拟资金 500 点");
        lines.add("每周只选一次，按报名时业绩价买入整股，保留余款。周一按业绩价结算。无手续费、分红或实际奖励。");
        if (data.mine() != null)
            lines.add("我的选择 · " + data.mine().company() + " · " + data.mine().points() + " 点");
        int rank = 0;
        for (var p : data.standings())
            lines.add(
                    ++rank
                            + ". "
                            + p.name()
                            + " · "
                            + p.company()
                            + " "
                            + p.entry()
                            + " → "
                            + p.mark()
                            + " · "
                            + p.points()
                            + " 点");
        if (data.standings().isEmpty()) lines.add("本期无人参赛");
        var actions = new ArrayList<ActionButton>();
        for (var q : data.options())
            actions.add(link(q.name() + " " + q.fair(), "stock contest pick " + q.id()));
        actions.add(link(last ? "本周赛场" : "上周榜单", last ? "stock contest" : "stock contest last"));
        actions.add(link("市场快讯", DESK));
        return page(last ? "上周模拟赛 · 前十" : "模拟周赛 · 实时前十", lines, actions, DESK);
    }

    private static int pick(CommandSourceStack src, long stock) {
        return load(
                src,
                id ->
                        api().contest(id, false)
                                .thenApply(
                                        c -> {
                                            var q =
                                                    c.options().stream()
                                                            .filter(row -> row.id() == stock)
                                                            .findFirst()
                                                            .orElse(null);
                                            if (q == null)
                                                return note("本期已选或该公司不可选", "stock contest");
                                            return page(
                                                    "模拟赛 · " + q.name(),
                                                    List.of(
                                                            "500 点模拟资金 · "
                                                                    + q.fair()
                                                                    + " 点 / 股 × "
                                                                    + 500 / q.fair()
                                                                    + " 股，保留 "
                                                                    + 500 % q.fair()
                                                                    + " 点。",
                                                            "确定后本周不能更换。参赛玩家名、选择和分数公开。不会触动贡献值和真实市场。"),
                                                    List.of(
                                                            link(
                                                                    "确认参赛",
                                                                    "stock contest enter "
                                                                            + stock
                                                                            + " "
                                                                            + c.week()
                                                                            + " "
                                                                            + q.fair()),
                                                            link("再想想", "stock contest")),
                                                    "stock contest");
                                        }));
    }

    private static int enter(CommandContext<CommandSourceStack> x) {
        return load(
                x.getSource(),
                id ->
                        api().enter(
                                        id,
                                        getLong(x, "id"),
                                        getLong(x, "week"),
                                        getInteger(x, "price"))
                                .thenApply(msg -> note(msg, "stock contest")));
    }
}
