package cn.contribution.ui;

import cn.contribution.stock.CompanyEvents;
import cn.contribution.stock.StockAnalysis;
import cn.contribution.stock.StockOrder;
import cn.contribution.stock.StockView;

import com.google.gson.Gson;
import com.mojang.serialization.JsonOps;

import net.minecraft.server.dialog.Dialog;

import java.util.List;
import java.util.Map;

/** Round-trip the actual native detail and confirmation pages, including mixed-version quotes. */
final class StockPreviewChecks {
    private StockPreviewChecks() {}

    private record OldOrder(
            long day,
            int balance,
            long remainingBuy,
            long totalValue,
            long industryValue,
            int boughtToday,
            int maxBuy,
            int maxSell,
            String buyReason,
            String sellReason) {}

    static void run() {
        analysis();
        var company = new StockView.Company(32, 6, 0, 6000, 3, 3, "建筑施工", 480000);
        var order = new StockOrder(480000, 500, 300, 132, 132, 0, 1, 4, "", "", 4L);
        var page = session(company, order, 4);
        contains(StockDialogOrders.detail(page, ""), "本周预计分红 2 点", "全服合格 4 股");
        page.quantity = 2;
        contains(
                StockDialogOrders.review(page, false, false),
                "合格持股 3 → 1 股",
                "全服合格 4 → 2 股",
                "本周预计分红 2 → 1 点",
                "补买不恢复",
                "余额 500  →  565");
        page.quantity = 1;
        contains(
                StockDialogOrders.review(page, true, false),
                "新买股份本周不分红",
                "本周预计分红 2 → 2 点",
                "余额 500  →  467");

        var gson = new Gson();
        var old = gson.fromJson(gson.toJson(order), OldOrder.class);
        check(old.maxSell() == 4 && old.balance() == 500, "old client ignores eligibleTotal");
        var missing = gson.fromJson(gson.toJson(old), StockOrder.class);
        check(missing.eligibleTotal() == null, "old servers omit eligibleTotal");
        contains(StockDialogOrders.detail(session(company, missing, 4), ""), "无法按持股比例估算分红");
        var small = new StockView.Company(32, 6, 0, 1000, 1, 1, "建筑施工", 480000);
        contains(StockDialogOrders.metrics(session(small, order, 4)), "本周预计分红 0 点", "分摊不足 1 点");

        var project = new StockView.Company(32, 9, 0, 0, 0, 0, "@P:481008:铁路施工", 480000);
        var full = new StockOrder(480000, 500, 300, 102, 102, 0, 2, 3, "", "");
        page = session(project, full, 3);
        contains(
                StockDialogOrders.detail(page, ""),
                "现在可卖 3 股，净得 98 点",
                "余额将为 598",
                "我的 3 股预计净得 96 点",
                "假定按当前基本价值立即清算");
        page.quantity = 3;
        contains(
                StockDialogOrders.review(page, false, false),
                "净得 98 点",
                "比不交易多 2 点",
                "/stock order sell 91 3 100 480000");
        page.quantity = 1;
        contains(
                StockDialogOrders.review(page, false, false),
                "净得 33 点",
                "成交后持有 2 股",
                "全体清算预计净得 64 点",
                "比不交易多 1 点");
        contains(
                StockDialogOrders.review(page, true, false),
                "应付 34 点",
                "成交后持有 4 股",
                "全体清算预计净得 128 点",
                "比不交易少 2 点");
        var locked = new StockOrder(480000, 500, 300, 102, 102, 2, 0, 1, "本小时已买入", "");
        contains(
                StockDialogOrders.detail(session(project, locked, 3), ""),
                "现在可卖 1 股",
                "我的 3 股预计净得 96 点");
        check(
                !StockBriefing.quote(page.detail.listing(), locked, 2).contains("卖得"),
                "footer never offers to sell locked shares");
        var capped = new StockOrder(480000, Integer.MAX_VALUE, 300, 102, 102, 0, 1, 0, "", "余额超限");
        contains(
                StockDialogOrders.detail(session(project, capped, 3), ""),
                "当前不可卖出",
                "余额超限",
                "/stock claim");
    }

    private static StockDialogSession session(
            StockView.Company report, StockOrder order, int owned) {
        var row =
                new StockView.Listing(
                        91,
                        "minecraft:brick",
                        "天际建筑",
                        "土建园林",
                        report.fair() + report.supply() / 4,
                        32,
                        "ACTIVE",
                        owned,
                        20000,
                        report);
        var session = new StockDialogSession();
        session.detail =
                new StockView.Detail(
                        row,
                        List.of(),
                        7,
                        new StockView.PriceRange(row.price(), 32),
                        null,
                        Map.of(),
                        0,
                        32,
                        order);
        return session;
    }

    private static void analysis() {
        var bars =
                java.util.stream.IntStream.range(0, 30)
                        .mapToObj(
                                i ->
                                        new StockAnalysis.Bar(
                                                20000 + i,
                                                i < 3 ? 0 : 23,
                                                i < 3 ? 0 : 28,
                                                i < 3 ? 0 : 21,
                                                24,
                                                i < 3 ? 0 : 22,
                                                i,
                                                2,
                                                1))
                        .toList();
        var chart = new StockAnalysis.Chart(8, "天际建筑", 90, 2, 3, 20000, 20029, 23.7, bars);
        contains(
                StockAnalysisDialogs.chart(chart),
                "报价 24",
                "开 23 高 28 低 21 收 24",
                "stock candles 8 90 3",
                "stock candles 8 90 1",
                "stock events 8",
                "stock compare 90",
                "量 29",
                "基本 22",
                "23.70");
        var lines =
                List.of(
                        new StockAnalysis.Line(8, "天际建筑", 20001, List.of(0, 20, 30)),
                        new StockAnalysis.Line(10, "项目", 20002, List.of(0, 0, 19)));
        contains(
                StockAnalysisDialogs.comparison(
                        new StockAnalysis.Comparison(3, 20000, 20002, lines, List.of(8L, 10L))),
                "+50.00%",
                "上市不足整段",
                "样本不足",
                "stock compare 7 8,10",
                "stock candles 8 3");
        contains(
                StockAnalysisDialogs.eventsPage(
                        List.of(new CompanyEvents.Event(60000, 8, "天际建筑", "行业建设", "工作量纪录")), 8, 1),
                "行业建设",
                "工作量纪录",
                "stock candles 8");
        check(StockAnalysisDialogs.parseIds("8, 10").equals(List.of(8L, 10L)), "compare selection");
        for (String invalid :
                List.of(
                        "1,1",
                        "0",
                        "01",
                        ",2",
                        "2,",
                        "2,,3",
                        "1,other",
                        "1,2,3,4,5,6,7,8,9,10,11,12,13")) {
            try {
                StockAnalysisDialogs.parseIds(invalid);
                throw new AssertionError(invalid);
            } catch (IllegalArgumentException expected) {
            }
        }
    }

    private static void contains(Dialog dialog, String... fragments) {
        var json = Dialog.DIRECT_CODEC.encodeStart(JsonOps.INSTANCE, dialog).getOrThrow();
        Dialog.DIRECT_CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        String text = json.toString();
        for (String fragment : fragments)
            check(text.contains(fragment), "Missing " + fragment + " in " + text);
    }

    private static void check(boolean valid, String error) {
        if (!valid) throw new AssertionError(error);
    }
}
