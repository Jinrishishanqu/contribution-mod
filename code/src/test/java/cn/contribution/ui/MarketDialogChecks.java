package cn.contribution.ui;

import cn.contribution.auction.AuctionService;
import cn.contribution.shop.LotteryService;

import com.mojang.serialization.JsonOps;

import io.netty.buffer.Unpooled;

import net.minecraft.server.dialog.Dialog;

import java.util.List;
import java.util.stream.IntStream;

public final class MarketDialogChecks {
    public static void run() {
        verifyCommunityPages();
        var lots =
                IntStream.range(1, 7)
                        .mapToObj(
                                i ->
                                        new AuctionService.Lot(
                                                i, "skin", "商品" + i, 30, 101, 103, "竞拍者", i == 2,
                                                i == 3, i, 60))
                        .toList();
        var json =
                wire(
                        MarketDialogs.board(
                                new AuctionService.Board(500, 1, 123, 0, lots, List.of())));
        if (!json.contains("/shop back")
                || !json.contains("最高 101")
                || !json.contains("/shop auction bid 6")
                || json.contains("/shop auction bid 3")
                || !json.contains("我正领先")
                || !json.contains("已拥有")) throw new AssertionError(json);
        var closed =
                new LotteryService.Board(500, new LotteryService.Offer(0, List.of()), List.of());
        if (wire(MarketDialogs.drawPage(closed, false)).contains("lottery preview"))
            throw new AssertionError("closed");
        var open =
                new LotteryService.Board(
                        500,
                        new LotteryService.Offer(
                                12,
                                IntStream.range(1, 13)
                                        .mapToObj(
                                                i -> new LotteryService.Prize("p" + i, "奖品" + i, i))
                                        .toList()),
                        List.of("奖品"));
        String v = wire(MarketDialogs.drawPage(open, false));
        var poor =
                wire(
                        MarketDialogs.drawPage(
                                new LotteryService.Board(10, open.offer(), List.of()), false));
        if (poor.contains("lottery preview")
                || poor.contains("lottery confirm")
                || !poor.contains("余额不足")
                || !poor.contains("还差 2 点"))
            throw new AssertionError(
                    "Insufficient funds must have a visible shortfall, without payment actions");
        if (!v.contains("12 / 78")
                || !v.contains("lottery preview")
                || !v.contains("/shop back")
                || v.contains("lottery confirm")
                || !wire(MarketDialogs.drawPage(open, true)).contains("/shop lottery")
                || !wire(MarketDialogs.drawPage(open, true)).contains("shop claim"))
            throw new AssertionError("weights");
    }

    private static void verifyCommunityPages() {
        var entry =
                new cn.contribution.chronicle.ChronicleService.Entry(
                        9,
                        "manual",
                        1782921600,
                        "机器竣工",
                        "开机",
                        12,
                        "Admin",
                        1,
                        false,
                        List.of("Alex", "Steve"));
        if (!wire(ChronicleDialogs.editor(entry)).contains("chronicle admin save")
                || !wire(ChronicleDialogs.editor(null)).contains("$(headline)")
                || !wire(ChronicleDialogs.detail(entry, true)).contains("facility view 12")
                || wire(ChronicleDialogs.detail(entry, false)).contains("chronicle admin"))
            throw new AssertionError("event permissions and form");
        var quote =
                new cn.contribution.stock.MarketInsights.Quote(
                        8, "sky", "天际建筑", 37, 34, 12, 234, 2222, 1, 2, 2, false, true, 1, 41);
        var daily =
                new cn.contribution.stock.MarketInsights.Daily(
                        530000, List.of(quote), List.of("市场快讯"));
        if (!wire(InsightDialogs.desk(daily, true)).contains("stock report 8")
                || !wire(InsightDialogs.desk(daily, false)).contains("stock contest")
                || !wire(InsightDialogs.desk(daily, false)).contains("/weekly"))
            throw new AssertionError("watch and news");
        var q =
                new cn.contribution.stock.MarketInsights.Quarter(
                        "2026 Q3", 490000, 491000, 1111, 3, 2, 30, 34, true);
        String report =
                wire(
                        InsightDialogs.report(
                                new cn.contribution.stock.MarketInsights.Report(
                                        quote, 530000, q, q)));
        if (!report.contains("stock watch above 8 $(price)")
                || !report.contains("stock check 8 month"))
            throw new AssertionError("quote commands");
        var contest =
                new cn.contribution.stock.MarketInsights.Contest(
                        530000, List.of(quote), List.of(), null);
        if (!wire(InsightDialogs.contestPage(contest, false)).contains("stock contest pick 8"))
            throw new AssertionError("contest");
        if (!wire(InsightDialogs.recordPage(
                        new cn.contribution.stock.InvestmentRecord(
                                10, -1, 2, 3, 2, List.of(7L, 10L), List.of("卖出"))))
                .contains("最高 10")) throw new AssertionError("profit curve");
    }

    private static String wire(Dialog d) {
        var encoded = Dialog.DIRECT_CODEC.encodeStart(JsonOps.INSTANCE, d).getOrThrow();
        Dialog.DIRECT_CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        var buffer = Unpooled.buffer();
        try {
            Dialog.CONTEXT_FREE_STREAM_CODEC.encode(buffer, d);
            Dialog.CONTEXT_FREE_STREAM_CODEC.decode(buffer);
        } finally {
            buffer.release();
        }
        return encoded.toString();
    }
}
