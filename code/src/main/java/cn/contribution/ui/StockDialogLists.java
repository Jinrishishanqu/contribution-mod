package cn.contribution.ui;

import cn.contribution.stock.StockPricing;
import cn.contribution.stock.StockTrading;
import cn.contribution.stock.StockView;
import cn.contribution.stock.StockView.Listing;

import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.CommonButtonData;
import net.minecraft.server.dialog.Dialog;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Filtering, sorting and pagination use the same bounded read, even on vanilla clients. */
final class StockDialogLists {
    private StockDialogLists() {}

    private static final int PAGE = 8;
    private static final int HOLDINGS = 5;
    private static final List<String> SORTS = List.of("name", "price", "change", "risk", "owned");

    private static String sortLabel(String sort) {
        return switch (sort) {
            case "price" -> "价格从高到低";
            case "change" -> "涨幅从高到低";
            case "risk" -> "风险从高到低";
            case "points" -> "24h 业绩优先";
            case "budget" -> "分红预算优先";
            case "owned" -> "持仓从多到少";
            default -> "股票名称";
        };
    }

    static Dialog sort(StockDialogSession s) {
        var buttons =
                (StockBriefing.companyHour(s.dashboard.market()) < 0
                                ? SORTS
                                : List.of("name", "price", "change", "points", "budget", "owned"))
                        .stream()
                                .map(
                                        key ->
                                                s.button(
                                                        (s.sort.equals(key) ? "当前 · " : "")
                                                                + sortLabel(key),
                                                        "sort " + key))
                                .toList();
        return ContributionDialogs.cancelTo(
                ContributionDialogs.create("市场排序", List.of("排序后保留筛选条件，回到第一页。"), List.of(), buttons),
                s.button("返回市场", "home"));
    }

    private static double change(StockView.Dashboard dashboard, Listing stock) {
        var points = dashboard.curves().get(stock.id());
        int prev =
                points == null || points.size() < 2
                        ? stock.price()
                        : points.get(points.size() - 2).price();
        return prev == 0 ? 0 : (stock.price() - prev) * 100.0 / prev;
    }

    private static int threshold(StockView.Dashboard dashboard, Listing stock) {
        var range = dashboard.ranges().get(stock.id());
        return StockPricing.retirementThreshold(
                stock.initialPrice(), range == null ? stock.price() : range.high());
    }

    static List<Listing> filtered(StockDialogSession s) {
        String term = s.filter.toLowerCase(Locale.ROOT);
        String number = term.startsWith("#") ? term.substring(1) : term;
        boolean byId = !number.isEmpty() && number.chars().allMatch(c -> c >= '0' && c <= '9');
        var dashboard = s.dashboard;
        Comparator<Listing> sorter =
                switch (s.sort) {
                    case "price" -> Comparator.comparingInt(Listing::price).reversed();
                    case "change" ->
                            Comparator.comparingDouble((Listing row) -> change(dashboard, row))
                                    .reversed();
                    case "points" ->
                            Comparator.comparingInt(
                                            (Listing row) ->
                                                    row.report() == null
                                                            ? -1
                                                            : row.report().points24())
                                    .reversed();
                    case "budget" -> Comparator.comparingInt(StockBriefing::budgetRank).reversed();
                    case "risk" ->
                            Comparator.comparingDouble(
                                    row ->
                                            row.report() != null
                                                    ? Double.MAX_VALUE
                                                    : row.price()
                                                            / (double) threshold(dashboard, row));
                    case "owned" -> Comparator.comparingInt(Listing::owned).reversed();
                    default -> Comparator.comparing(Listing::name);
                };
        return dashboard.market().listings().stream()
                .filter(
                        row ->
                                byId
                                        ? Long.toString(row.id()).equals(number)
                                        : term.isEmpty()
                                                || row.name()
                                                        .toLowerCase(Locale.ROOT)
                                                        .contains(term)
                                                || row.industry()
                                                        .toLowerCase(Locale.ROOT)
                                                        .contains(term)
                                                || row.itemId()
                                                        .toLowerCase(Locale.ROOT)
                                                        .contains(term)
                                                || StockBriefing.matchesCompany(row, term))
                .sorted(sorter.thenComparingLong(Listing::id))
                .toList();
    }

    private static String clock(StockView.Market market) {
        long hour = StockBriefing.companyHour(market);
        if (hour >= 0) return StockBriefing.hour(hour) + " · 每小时交易";
        return "旧股 · 游戏时钟";
    }

    static Dialog market(StockDialogSession s) {
        var data = s.dashboard;
        var market = data.market();
        var account = data.portfolio();
        var rows = filtered(s);
        int pages = Math.max(1, Math.ceilDiv(rows.size(), PAGE));
        int page = s.page = Math.clamp(s.page, 0, pages - 1);
        var lines = new ArrayList<String>();
        lines.add(
                "余额 "
                        + account.balance()
                        + "  ·  市值 "
                        + account.marketValue()
                        + "/"
                        + StockTrading.MAX_PORTFOLIO
                        + "  ·  "
                        + StockBriefing.quota(market));
        lines.add(clock(market) + "  ·  " + rows.size() + " 只");
        if (rows.isEmpty()) lines.add("暂无匹配股票，可清空筛选或换个关键词");
        var buttons = new ArrayList<ActionButton>();
        buttons.add(s.field("筛选", "find", "filter"));
        buttons.add(s.button("我的股票", "holdings"));
        buttons.add(s.button("排序 · " + sortLabel(s.sort), "sorts"));
        buttons.add(
                s.button(
                        s.filter.isEmpty() ? "刷新行情" : "清空筛选",
                        s.filter.isEmpty() ? "reload" : "clear"));
        for (var stock : rows.subList(page * PAGE, Math.min(rows.size(), (page + 1) * PAGE)))
            buttons.add(quoteButton(s, stock));
        pagination(s, buttons, page, pages);
        buttons.add(CommunityDialogs.link("市场快讯", "stock news"));
        buttons.add(CommunityDialogs.link("我的自选", "stock watch"));
        buttons.add(CommunityDialogs.link("区间比较", "stock compare"));
        buttons.add(s.button("公司与行业简报", "sectors"));
        buttons.add(
                s.button(
                        data.news().isEmpty() ? "公告与规则" : "市场公告 " + data.news().size() + " 条",
                        "rules"));
        if (!s.filter.isEmpty()) buttons.add(s.button("刷新行情", "reload"));
        buttons.add(CommunityDialogs.link("贡献值首页", "contribution ui home"));
        return ContributionDialogs.create(
                "股票市场 · " + (page + 1) + " / " + pages,
                lines,
                List.of(ContributionDialogs.input("filter", "名称、编号、行业、主营、项目股或物品 ID", s.filter, 64)),
                buttons);
    }

    private static void pagination(
            StockDialogSession s, List<ActionButton> buttons, int page, int pages) {
        if (pages <= 1) return;
        if (pages == 2) {
            buttons.add(s.button(page == 0 ? "下一页" : "上一页", "page " + (1 - page)));
            return;
        }
        buttons.add(
                page > 0
                        ? s.button("上一页", "page " + (page - 1))
                        : s.button("末页", "page " + (pages - 1)));
        buttons.add(
                page + 1 < pages
                        ? s.button("下一页", "page " + (page + 1))
                        : s.button("回到第一页", "page 0"));
    }

    private static ActionButton quoteButton(StockDialogSession s, Listing row) {
        var data = s.dashboard;
        double delta = change(data, row);
        String change = String.format(Locale.ROOT, "%+.1f%%", delta);
        var limit = data.orders().get(row.id());
        boolean retiring = row.report() == null && row.status().equals("RETIRING");
        String hint =
                row.name()
                        + " #"
                        + row.id()
                        + " · "
                        + row.industry()
                        + "\n"
                        + StockBriefing.type(row)
                        + " · 现价 "
                        + row.price()
                        + " · "
                        + change
                        + (row.report() == null
                                ? "\n退市阈值 " + threshold(data, row)
                                : "\n" + String.join("\n", StockBriefing.report(row)))
                        + " · 持有 "
                        + row.owned()
                        + " 股"
                        + (limit == null
                                ? ""
                                : "\n可买 " + limit.maxBuy() + " 股 · 可卖 " + limit.maxSell() + " 股")
                        + (retiring ? "\n待退市 · 14:00 前可卖出" : "");
        String name = StockBriefing.markedName(row);
        return s.button(
                DialogStyle.spriteEntry(
                        DialogSprites.item(row.itemId(), "stock"),
                        name,
                        row.price() + "  " + change,
                        delta > 0
                                ? DialogStyle.RED
                                : delta < 0 ? DialogStyle.GREEN : DialogStyle.MUTED,
                        hint,
                        false),
                "detail " + row.id());
    }

    static Dialog holdings(StockDialogSession s) {
        var data = s.dashboard;
        var account = data.portfolio();
        var rows =
                data.market().listings().stream()
                        .filter(row -> row.owned() > 0)
                        .sorted(Comparator.comparing(Listing::name).thenComparingLong(Listing::id))
                        .toList();
        int pages = Math.max(1, Math.ceilDiv(rows.size(), HOLDINGS));
        int page = s.portfolioPage = Math.clamp(s.portfolioPage, 0, pages - 1);
        var lines = new ArrayList<String>();
        lines.add(
                "余额 "
                        + account.balance()
                        + "  ·  市值 "
                        + account.marketValue()
                        + "  ·  成本 "
                        + account.costBasis());
        lines.add(
                "未实现盈亏 "
                        + signed(account.unrealizedProfit())
                        + "  ·  已实现盈亏 "
                        + signed(account.realizedProfit()));
        lines.add(
                StockBriefing.quota(data.market())
                        + "  ·  "
                        + (rows.isEmpty() ? "暂无持仓" : "点击持仓查看详情"));
        var buttons = new ArrayList<ActionButton>();

        for (var row :
                rows.subList(page * HOLDINGS, Math.min((page + 1) * HOLDINGS, rows.size()))) {
            var limit = data.orders().get(row.id());
            var position = account.positions().get(row.id());
            long value = (long) row.price() * row.owned();
            long gain = position == null ? 0 : value - position.costBasis();
            var text =
                    Component.literal(DialogStyle.cut(StockBriefing.markedName(row), 9) + "  ")
                            .withColor(DialogStyle.TEXT)
                            .append(
                                    Component.literal(
                                                    "持 "
                                                            + row.owned()
                                                            + "  可卖 "
                                                            + (limit == null
                                                                    ? "—"
                                                                    : limit.maxSell()))
                                            .withColor(DialogStyle.JADE))
                            .append(
                                    Component.literal(
                                                    "  盈亏 "
                                                            + (position == null
                                                                    ? "—"
                                                                    : signed(gain)))
                                            .withColor(
                                                    gain > 0
                                                            ? DialogStyle.RED
                                                            : gain < 0
                                                                    ? DialogStyle.GREEN
                                                                    : DialogStyle.MUTED));
            String hint =
                    row.name()
                            + " #"
                            + row.id()
                            + " · "
                            + row.industry()
                            + " · 现价 "
                            + row.price()
                            + " · 市值 "
                            + value
                            + (position == null
                                    ? ""
                                    : "\n成本 "
                                            + position.costBasis()
                                            + " · 已实现盈亏 "
                                            + signed(position.realizedProfit()))
                            + (row.report() == null
                                    ? ""
                                    : "\n"
                                            + StockBriefing.benefits(row)
                                            + (StockBriefing.project(row)
                                                    ? "\n" + StockBriefing.deadline(row)
                                                    : ""))
                            + (limit != null && limit.maxSell() == 0
                                    ? "\n" + limit.sellReason()
                                    : "");
            buttons.add(
                    s.button(
                            new CommonButtonData(
                                    text, Optional.of(Component.literal(hint)), DialogStyle.WIDTH),
                            "detail " + row.id()));
        }
        pagination(s, buttons, page, pages);
        buttons.add(s.button("刷新持仓", "reload"));
        buttons.add(CommunityDialogs.link("投资档案", "stock record"));
        buttons.add(CommunityDialogs.link("市场快讯", "stock news"));
        buttons.add(s.button("公司与行业简报", "sectors"));
        buttons.add(s.button("公告与规则", "rules"));
        return ContributionDialogs.cancelTo(
                ContributionDialogs.create(
                        "我的股票 · " + (page + 1) + " / " + pages,
                        lines,
                        List.of(),
                        buttons,
                        false,
                        1),
                s.button("返回市场", "market"));
    }

    static String signed(long value) {
        return value > 0 ? "+" + value : Long.toString(value);
    }
}
