package cn.contribution.ui;

import static cn.contribution.ui.StockDialogLists.signed;

import cn.contribution.stock.StockChart;
import cn.contribution.stock.StockPricing;
import cn.contribution.stock.StockTicket;
import cn.contribution.stock.StockTrading;

import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.dialog.Input;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class StockDialogOrders {
    private StockDialogOrders() {}

    private static String range(int days) {
        return days == -1 ? "全部" : "近 " + days + " 日";
    }

    static Dialog detail(StockDialogSession s, String info) {
        var detail = s.detail;
        var row = detail.listing();
        var order = detail.order();
        var lines = new ArrayList<String>();
        var buttons = new ArrayList<ActionButton>();
        List<Input> inputs = List.of();
        int previous = detail.previousPrice();
        double rate = previous <= 0 ? 0 : (row.price() - previous) * 100.0 / previous;
        lines.add(
                "现价 "
                        + row.price()
                        + "  ·  "
                        + String.format(Locale.ROOT, "%+.1f%%", rate)
                        + "  ·  "
                        + row.industry()
                        + "  ·  "
                        + StockBriefing.type(row));
        if (row.report() != null) lines.addAll(StockBriefing.report(row));
        if (row.report() == null && "RETIRING".equals(row.status()))
            lines.add("待退市 · 当日 14:00 前可卖，自动返还免手续费");
        if ("DELISTED".equals(row.status())) lines.add("已退市");
        if (StockBriefing.settled(row)) lines.add("未到账的清算余款可用 /stock claim 领取");
        else if (order == null) lines.add("报价暂不可用，请刷新后再交易");
        else {
            lines.add(
                    "余额 "
                            + order.balance()
                            + "  ·  持有 "
                            + row.owned()
                            + (row.report() == null ? " 股  ·  今日买入 " : " 股  ·  本小时买入 ")
                            + order.boughtToday()
                            + " 股");
            int maxBuy = StockBriefing.closing(row) ? 0 : order.maxBuy();
            lines.add(
                    "可买 "
                            + maxBuy
                            + " 股"
                            + (maxBuy > 0
                                    ? ""
                                    : StockBriefing.closing(row)
                                            ? " · 已停买"
                                            : " · " + order.buyReason()));
            lines.add(
                    "可卖 "
                            + order.maxSell()
                            + " 股"
                            + (order.maxSell() > 0 ? "" : " · " + order.sellReason()));
            lines.addAll(StockOutlook.current(row, order));
            if (maxBuy > 0 || order.maxSell() > 0) {
                inputs =
                        List.of(
                                ContributionDialogs.input(
                                        "quantity",
                                        "交易股数 · 下一步核对金额",
                                        Integer.toString(s.quantity),
                                        5));
                if (maxBuy > 0) buttons.add(s.field("核对买入", "buy", "quantity"));
                if (order.maxSell() > 0) buttons.add(s.field("核对卖出", "sell", "quantity"));
                if (maxBuy > 0 && order.maxSell() == 0)
                    buttons.add(s.button("核对买满 · " + maxBuy + " 股", "maxbuy"));
                if (order.maxSell() > 0 && maxBuy == 0)
                    buttons.add(s.button("核对卖满 · " + order.maxSell() + " 股", "maxsell"));
            }
        }
        if (detail.position() != null && row.owned() > 0)
            lines.add(
                    "持仓成本 "
                            + detail.position().costBasis()
                            + "  ·  未实现盈亏 "
                            + signed(
                                    (long) row.price() * row.owned()
                                            - detail.position().costBasis()));
        if (!info.isBlank()) lines.addFirst(info);
        buttons.add(s.button("走势 · " + range(s.range), "chart " + s.range));
        if (row.report() != null)
            buttons.add(CommunityDialogs.link("日 K 与成交量", "stock candles " + row.id()));
        buttons.add(s.button(StockBriefing.metricsTitle(row), "metrics"));
        if (row.report() != null && !StockBriefing.settled(row))
            buttons.add(
                    CommunityDialogs.link(
                            StockBriefing.project(row) ? "项目动态与自选" : "季报与自选",
                            "stock report " + row.id()));
        buttons.add(s.button("公告与规则", "rules"));
        buttons.add(s.button("公司与行业简报", "sectors"));
        buttons.add(s.button("刷新报价", "quote"));
        buttons.add(s.button(s.holdings ? "前往市场" : "我的股票", s.holdings ? "market" : "holdings"));
        return ContributionDialogs.cancelTo(
                ContributionDialogs.create(
                        "stock", row.name() + "  #" + row.id(), lines, inputs, buttons, 2),
                s.button(s.parent(), "home"));
    }

    static Dialog review(StockDialogSession s, boolean buy, boolean changed) {
        var row = s.detail.listing();
        var limit = s.detail.order();
        if (limit == null || StockBriefing.settled(row)) return detail(s, "");
        if (buy && StockBriefing.closing(row)) return detail(s, "项目已进入退市期，无法买入");
        int max = buy ? limit.maxBuy() : limit.maxSell();
        if (s.quantity < 1 || s.quantity > max || s.quantity > StockTrading.MAX_SHARES)
            return detail(
                    s,
                    max == 0 ? "可交易数量已更新，请查看上方原因" : "数量超限，最多可" + (buy ? "买 " : "卖 ") + max + " 股");
        long gross = row.gross(buy, s.quantity);
        long fee = StockTrading.fee(buy, gross);
        long delta = buy ? -gross - fee : gross - fee;
        String side = buy ? "买入" : "卖出";
        List<String> lines = new ArrayList<>();
        boolean company = row.report() != null;
        lines.add(
                row.name()
                        + "  #"
                        + row.id()
                        + "  ·  "
                        + (company ? StockBriefing.hour(limit.day()) : "核算日 " + limit.day()));
        if (changed) lines.add(company ? "报价或交易小时已变化，请按新金额核对" : "报价或核算日已变化，请按新报价核对");
        lines.add(StockBriefing.orderAmount(row, s.quantity, gross) + " 点");
        lines.add("手续费 " + fee + " 点  ·  " + (buy ? "应付 " : "净得 ") + Math.abs(delta) + " 点");
        lines.add("余额 " + limit.balance() + "  →  " + (limit.balance() + delta));
        lines.add(
                "持股 "
                        + row.owned()
                        + "  →  "
                        + (row.owned() + (buy ? s.quantity : -s.quantity))
                        + " 股");
        if (buy)
            lines.add(
                    "24h 买入剩余 " + limit.remainingBuy() + "  →  " + (limit.remainingBuy() - gross));
        lines.addAll(StockOutlook.trade(row, limit, buy, s.quantity, delta));
        lines.add(
                company
                        ? StockBriefing.COMPANY_RULES
                        : "本股本核算日只能" + side + "一次" + (buy ? "，下个核算日才可卖出" : "，卖出不恢复买入额度"));
        if (StockBriefing.project(row)) {
            lines.add(StockBriefing.benefits(row));
            lines.add(StockBriefing.deadline(row));
            lines.add(StockBriefing.CLEARING);
        }
        if (!company && !buy && row.status().equals("RETIRING")) lines.add("14:00 自动退市返还免手续费");
        var ticket =
                new StockTicket(
                        buy,
                        s.quantity,
                        limit.day(),
                        List.of(
                                new StockTicket.Line(
                                        row.id(), StockBriefing.ticketPrice(row, buy, s.quantity))),
                        0);
        var confirm =
                StockDialogSession.command(
                        StockDialogSession.side(
                                "确认" + side + " · " + (buy ? "付 " : "得 ") + Math.abs(delta) + " 点",
                                buy,
                                DialogStyle.WIDTH),
                        ticket.command());
        var back = s.button("返回修改股数", "return");
        return ContributionDialogs.cancelTo(
                ContributionDialogs.create(
                        "stock", "核对" + side, lines, List.of(), List.of(confirm), 1),
                back);
    }

    static Dialog chart(StockDialogSession s) {
        var row = s.detail.listing();
        var points = s.detail.prices();
        var lines = new ArrayList<String>();
        lines.add(
                "现价 "
                        + row.price()
                        + " · 昨收 "
                        + s.detail.previousPrice()
                        + (row.report() == null ? " · 横轴为游戏日" : " · 按 UTC 日记录"));
        // StockChart also supplies a legacy game-day footer. Company series use UTC dates instead.
        for (String line : StockChart.draw(points))
            if (row.report() == null || !line.startsWith("游戏日 ")) lines.add(line);
        if (!points.isEmpty())
            lines.add(
                    StockBriefing.date(row, points.getFirst().day())
                            + " 至 "
                            + StockBriefing.date(row, points.getLast().day()));
        var buttons = new ArrayList<ActionButton>();
        for (int span : new int[] {7, 30, 360, -1})
            buttons.add(s.button((s.range == span ? "当前 · " : "") + range(span), "chart " + span));
        return ContributionDialogs.cancelTo(
                ContributionDialogs.create(
                        "stock",
                        row.name() + " · " + range(s.range) + "走势",
                        lines,
                        List.of(),
                        buttons,
                        2),
                s.button("返回详情", "return"));
    }

    static Dialog metrics(StockDialogSession s) {
        var d = s.detail;
        var row = d.listing();
        var lines = new ArrayList<String>();
        if (row.report() != null) {
            lines.add(StockBriefing.hour(row.report().hour()));
            lines.addAll(StockBriefing.report(row));
            lines.addAll(StockOutlook.current(row, d.order()));
            if (StockBriefing.project(row)) {
                lines.add(StockBriefing.SOURCES);
                lines.add(StockBriefing.EXIT);
                lines.add(StockBriefing.CLEARING);
            } else {
                lines.add(StockBriefing.DIVIDENDS);
                lines.add(StockBriefing.BUDGET);
                lines.add(StockBriefing.SENSITIVITY);
            }
            lines.add("历史最高 " + d.range().high() + " · 最低 " + d.range().low());
        } else {
            lines.add(row.itemId() + "  ·  上市日 " + row.listedDay());
            lines.add(
                    "现价 "
                            + row.price()
                            + " · 上市价 "
                            + row.initialPrice()
                            + " · 上限 "
                            + StockPricing.priceCap(row.initialPrice()));
            lines.add(
                    "历史最高 "
                            + d.range().high()
                            + " · 最低 "
                            + d.range().low()
                            + " · 退市阈值 "
                            + StockPricing.retirementThreshold(
                                    row.initialPrice(), d.range().high()));
        }
        for (int span : new int[] {7, 30, 360}) {
            var t = d.trends().get(span);
            lines.add(
                    "较前 "
                            + span
                            + " 日  "
                            + (t == null
                                    ? "历史不足"
                                    : signed(t.change())
                                            + "  "
                                            + String.format(Locale.ROOT, "%+.1f%%", t.percent())));
        }
        if (d.position() != null) {
            var pos = d.position();
            lines.add(
                    "持有 "
                            + row.owned()
                            + " 股 · 成本 "
                            + pos.costBasis()
                            + " · 已实现盈亏 "
                            + signed(pos.realizedProfit()));
            lines.add(
                    "首次买入 "
                            + StockBriefing.date(row, pos.firstBuyDay())
                            + " · 最近买入 "
                            + StockBriefing.date(row, pos.lastBuyDay()));
            lines.add("最近买价 " + pos.lastBuyPrice());
        }
        if (d.order() != null) {
            var order = d.order();
            lines.add("24h 买入剩余 " + order.remainingBuy() + "/" + StockTrading.MAX_24H_BUY);
            lines.add(
                    "总市值 "
                            + order.totalValue()
                            + "/"
                            + StockTrading.MAX_PORTFOLIO
                            + " · 本行业市值 "
                            + order.industryValue()
                            + "/"
                            + StockTrading.MAX_INDUSTRY);
        }
        return ContributionDialogs.cancelTo(
                ContributionDialogs.create(
                        "stock",
                        row.name() + " · " + StockBriefing.metricsTitle(row),
                        lines,
                        List.of(),
                        List.of(s.button("股价走势", "chart " + s.range), s.button("公告与规则", "rules")),
                        2),
                s.button("返回详情", "return"));
    }
}
