package cn.contribution.client;

import cn.contribution.stock.StockOrder;
import cn.contribution.stock.StockTrading;
import cn.contribution.stock.StockView;

import java.util.List;
import java.util.Map;

/** Runs without loading Minecraft client classes. */
public final class StockReviewChecks {
    private StockReviewChecks() {}

    public static void main(String[] args) {
        run();
    }

    private static void displaySnapshot() {
        check(
                !StockReview.canConfirm(349_999_999L, true, false)
                        && StockReview.canConfirm(350_000_000L, true, false)
                        && !StockReview.canConfirm(800_000_000L, false, false)
                        && !StockReview.canConfirm(800_000_000L, true, true),
                "reject opening gesture, expired quote and a second submission");
        var flat =
                new java.util.AbstractList<StockView.PricePoint>() {
                    int reads;

                    @Override
                    public int size() {
                        return 512;
                    }

                    @Override
                    public StockView.PricePoint get(int index) {
                        reads++;
                        return new StockView.PricePoint(index, 25);
                    }
                };
        var position = new StockView.PositionInfo(5, 100, 10, 15, 20, 0);
        var legacy = listing(1, "采矿", 25, 5);
        var text =
                new StockDisplay.Detail(
                        new StockView.Detail(
                                legacy,
                                flat,
                                360,
                                new StockView.PriceRange(25, 25),
                                position,
                                Map.of(7, new StockView.PriceTrend(7, 5, 25.0)),
                                -1,
                                25));
        int initialReads = flat.reads;
        check(initialReads <= flat.size() * 2 + 2, "one history pass for flat stock");
        for (int i = 0; i < 1000; i++) {
            check(text.direction == -1 && text.change.equals("→0.0%"), "flat day direction");
            check(text.week.equals("+5 (+25.0%)") && text.month.equals("--"), "cached trends");
            check(
                    text.holding.average().equals("20.00")
                            && text.holding.percent().equals("+25.0%"),
                    "cached position");
            check(
                    text.axis.middle().equals("255") && text.lastBuy.equals("第 15 日"),
                    "legacy dates");
        }
        check(initialReads == flat.reads, "cached labels do not revisit flat history");
        var report = new StockView.Company(24, 5, 100, 200, 0, 0, "采矿", 25L);
        var company =
                new StockView.Listing(
                        1, "minecraft:stone", "石头", "采矿", 23, 25, "ACTIVE", 5, 1, report);
        var first = new StockView.PricePoint(0, 25);
        var second = new StockView.PricePoint(1, 23);
        var refreshed =
                new StockDisplay.Detail(
                        new StockView.Detail(
                                company,
                                List.of(first, second),
                                7,
                                new StockView.PriceRange(25, 23),
                                position,
                                Map.of(),
                                1,
                                25));
        check(
                refreshed.change.equals("↓8.0%")
                        && refreshed.direction == -1
                        && refreshed.holding.percent().equals("+15.0%")
                        && !refreshed.nearThreshold,
                "new snapshot for same stock supersedes cached values");
        check(
                refreshed.listed.equals("1970-01-02")
                        && refreshed.axis.equals(new StockDisplay.Axis("01-01", "", "01-02"))
                        && StockDisplay.axis(true, List.of(first))
                                .equals(new StockDisplay.Axis("", "01-01", ""))
                        && StockDisplay.axis(true, List.of())
                                .equals(new StockDisplay.Axis("", "", "")),
                "UTC labels and short history");
        check(
                StockDisplay.holding(legacy, null) == null
                        && StockDisplay.percent(1, 0).equals("--"),
                "no position or zero basis");
        check(
                StockDisplay.amount("") == -1
                        && StockDisplay.amount("x") == -1
                        && StockDisplay.amount("0") == -1
                        && StockDisplay.amount("1") == 1
                        && StockDisplay.amount("10000") == 10000
                        && StockDisplay.amount("100000") == -1
                        && StockDisplay.amount("000001") == -1
                        && StockDisplay.amount("10001") == -1,
                "batch quantity parsing bounds");
    }

    public static void run() {
        displaySnapshot();
        reviewOutlook();
        var first = listing(1, "采矿", 25, 5);
        var same = listing(2, "采矿", 25, 5);
        var other = listing(3, "工程", 25, 5);
        var order = order(100, 100, 500, 100);
        var orders = Map.of(1L, order, 2L, order, 3L, order);
        var rows = List.of(first, same);
        var exact = StockReview.calculate(rows, orders, 2, true);
        check(exact.problem().isEmpty() && exact.lines().size() == 2, "inclusive buy limits");
        check(
                exact.gross() == 100 && exact.fee() == 0 && exact.projectedBalance() == 0,
                "buy balance");

        var sector = order(100, 100, 500, 101);
        var blocked = StockReview.calculate(rows, Map.of(1L, sector, 2L, sector), 2, true);
        check(
                blocked.problem().contains("行业") && blocked.lines().getFirst().problem().isEmpty(),
                "only the second purchase exceeds the sector cap");
        check(
                StockReview.calculate(
                                List.of(first, other), Map.of(1L, sector, 3L, sector), 2, true)
                        .problem()
                        .isEmpty(),
                "separate industry budgets");
        exceeded(rows, order(100, 100, 501, 100), "总持仓");
        exceeded(rows, order(100, 99, 500, 100), "24 小时");
        exceeded(rows, order(99, 100, 500, 100), "余额");
        check(
                !StockReview.calculate(rows, Map.of(1L, order), 1, true).problem().isEmpty(),
                "missing quote");
        check(
                !StockReview.calculate(List.of(first, first), orders, 1, true).problem().isEmpty(),
                "duplicate");
        check(!StockReview.calculate(rows, orders, 0, true).problem().isEmpty(), "zero shares");
        check(
                !StockReview.calculate(rows, orders, StockTrading.MAX_SHARES + 1, false)
                        .problem()
                        .isEmpty(),
                "out-of-range sale");
        var limited = new StockOrder(8, 100, 100, 500, 100, 4, 0, 1, "今日已买入", "");
        check(
                StockReview.calculate(List.of(first), Map.of(1L, limited), 1, true)
                        .problem()
                        .contains("今日已买入"),
                "per-stock server reason");
        check(
                StockReview.calculate(List.of(first), Map.of(1L, limited), 2, false)
                        .problem()
                        .contains("次日"),
                "new purchases are not immediately sellable");

        var sale = StockReview.calculate(rows, orders, 1, false);
        check(
                sale.problem().isEmpty()
                        && sale.gross() == 50
                        && sale.fee() == 2
                        && sale.settlement() == 48
                        && sale.projectedBalance() == 148,
                "two minimum fees, not a single fee on the total");
        check(sale.lines().get(1).settlement() == 24, "per-stock net");
        var threshold = StockReview.calculate(List.of(first), orders, 3, false);
        check(threshold.fee() == 2 && threshold.settlement() == 73, "round half up");
        var full = order(Integer.MAX_VALUE - 47, 0, 800, 500);
        check(
                StockReview.calculate(rows, Map.of(1L, full, 2L, full), 1, false)
                        .problem()
                        .contains("余额"),
                "combined sale exceeds account limit");
        var tiny =
                StockReview.calculate(List.of(listing(1, "采矿", 1, 1)), Map.of(1L, full), 1, false);
        check(tiny.problem().isEmpty() && tiny.settlement() == 0, "zero-net sale is allowed");
        var huge =
                StockReview.calculate(
                        List.of(listing(1, "采矿", Integer.MAX_VALUE, 3)), orders, 2, false);
        check(
                !huge.problem().isEmpty() && huge.gross() == Integer.MAX_VALUE * 2L,
                "long arithmetic");
        companies();
        for (int width : new int[] {320, 321, 439, 440, 579, 580, 640, 1291})
            for (int height : new int[] {240, 241, 360, 1080})
                for (int content : new int[] {0, 48, 99, 112, 113, 5000})
                    checkLayout(width, height, content);
    }

    private static void reviewOutlook() {
        var permanent =
                new StockView.Listing(
                        21,
                        "minecraft:brick",
                        "天际建筑",
                        "土建园林",
                        33,
                        32,
                        "ACTIVE",
                        3,
                        20000,
                        new StockView.Company(32, 6, 0, 8000, 4, 3, "建筑施工", 480000));
        var project =
                new StockView.Listing(
                        22,
                        "minecraft:stone",
                        "桥梁施工",
                        "土建园林",
                        34,
                        32,
                        "RETIRING",
                        3,
                        20000,
                        new StockView.Company(32, 9, 0, 0, 0, 0, "@R:480072:桥梁施工", 480000));
        var qualified = new StockOrder(480000, 500, 300, 201, 201, 0, 0, 3, "行业持仓额度不足", "", 4L);
        var retiring = new StockOrder(480000, 500, 300, 201, 201, 0, 0, 3, "待退市仅可卖出", "");
        var mixed =
                StockReview.calculate(
                        List.of(permanent, project),
                        Map.of(21L, qualified, 22L, retiring),
                        3,
                        false);
        String weekly = String.join(" ", mixed.lines().getFirst().outlook());
        String closing = String.join(" ", mixed.lines().getLast().outlook());
        check(
                mixed.problem().isEmpty()
                        && mixed.projectedBalance() == 694
                        && weekly.contains("本周预计分红 3 → 0 点")
                        && weekly.contains("全服合格 4 → 1 股")
                        && closing.contains("我的 3 股预计净得 96 点")
                        && closing.contains("比不交易多 2 点")
                        && !closing.contains("分红"),
                "batch projects only executed cash, per-stock cards include separate estimates");
        var impossible = StockReview.calculate(List.of(project), Map.of(22L, retiring), 1, true);
        check(
                !impossible.problem().isEmpty()
                        && impossible.lines().getFirst().outlook().isEmpty(),
                "blocked purchase has no hypothetical benefits");
        var last = new StockOrder(480000, 500, 300, 99, 99, 0, 1, 3, "", "", 3L);
        var alone = StockReview.calculate(List.of(permanent), Map.of(21L, last), 3, false);
        check(
                String.join(" ", alone.lines().getFirst().outlook()).contains("全服合格 3 → 0 股"),
                "last eligible owner exits without division by zero");
    }

    private static void companies() {
        var report = new StockView.Company(32, 3, 1150, 4020, 2, 0, "建筑施工", 480001L);
        var first =
                new StockView.Listing(
                        100, "minecraft:brick", "天际建筑", "土建园林", 32, 31, "ACTIVE", 0, 20000, report);
        var second =
                new StockView.Listing(
                        101, "minecraft:brick", "测试公司", "土建园林", 32, 31, "ACTIVE", 0, 20000, report);
        var order = new StockOrder(report.hour(), 500, 300, 0, 0, 0, 6, 0, "", "暂无持仓");
        var buy = StockReview.calculate(List.of(first), Map.of(100L, order), 2, true);
        check(
                buy.problem().isEmpty() && buy.gross() == 65 && buy.projectedBalance() == 435L,
                "crossing a four-share price step");
        var limited = new StockOrder(report.hour(), 500, 300, 135, 135, 0, 1, 0, "", "暂无持仓");
        var batch =
                StockReview.calculate(
                        List.of(first, second), Map.of(100L, limited, 101L, limited), 1, true);
        check(
                batch.gross() == 64
                        && batch.problem().contains("行业")
                        && batch.lines().getFirst().problem().isEmpty(),
                "revalue both positions at the new marginal quotes");
        var past = new StockView.Company(32, 4, 1000, 4050, 2, 3, "建筑施工", 480001L);
        var held =
                new StockView.Listing(
                        100, "minecraft:brick", "天际建筑", "土建园林", 33, 31, "ACTIVE", 3, 20000, past);
        var sell = new StockOrder(past.hour(), 500, 300, 99, 99, 0, 3, 3, "", "");
        var sale = StockReview.calculate(List.of(held), Map.of(100L, sell), 3, false);
        check(
                sale.problem().isEmpty()
                        && sale.gross() == 96
                        && sale.fee() == 2
                        && sale.projectedBalance() == 594L,
                "reverse sale steps");
        check(
                StockReview.calculate(List.of(held), Map.of(100L, sell), 4, false)
                        .problem()
                        .contains("下小时"),
                "hourly resale notice");
        var project =
                new StockView.Listing(
                        101,
                        "minecraft:brick",
                        "桥梁工程",
                        "土建园林",
                        32,
                        32,
                        "ACTIVE",
                        0,
                        20000,
                        new StockView.Company(
                                32, 3, 1100, 3900, 0, 0, "@P:481008:建筑和物流", report.hour()));
        var retiring =
                new StockView.Listing(
                        102,
                        "minecraft:brick",
                        "沿岸工程",
                        "土建园林",
                        33,
                        32,
                        "RETIRING",
                        3,
                        20000,
                        new StockView.Company(
                                32, 4, 800, 2800, 0, 0, "@R:480072:航运和物流", report.hour()));
        check(
                StockFilters.matches(project, "项目股")
                        && StockFilters.matches(retiring, "退市")
                        && StockFilters.matches(project, "物流")
                        && !StockFilters.matches(project, "@p:")
                        && !StockFilters.matches(first, "项目股"),
                "project and display-only description filters");
        check(
                StockReview.calculate(
                                List.of(first, project),
                                Map.of(100L, limited, 101L, limited),
                                1,
                                true)
                        .problem()
                        .contains("行业"),
                "project shares the primary industry's cap");
        check(
                StockReview.calculate(List.of(project), Map.of(101L, order), 2, true).gross() == 65,
                "project purchase uses the same volume ladder");
        var stopped =
                StockReview.calculate(
                        List.of(first, retiring), Map.of(100L, sell, 102L, sell), 1, true);
        check(
                stopped.problem().contains("退市"),
                "do not allow a partial purchase from a stale quote");
        var exiting = StockReview.calculate(List.of(retiring), Map.of(102L, sell), 3, false);
        check(
                exiting.problem().isEmpty()
                        && exiting.gross() == 96
                        && exiting.fee() == 2
                        && exiting.projectedBalance() == 594L,
                "manual exit order keeps its regular fee and reverse steps");
        var old =
                new StockView.Listing(
                        99, "minecraft:brick", "旧股", "土建园林", 33, 32, "RETIRING", 3, 20000);
        var closed =
                new StockView.Listing(
                        98,
                        "minecraft:brick",
                        "旧项目",
                        "土建园林",
                        33,
                        32,
                        "DELISTED",
                        0,
                        20000,
                        retiring.report());
        check(
                StockReview.open(old, 7999)
                        && !StockReview.open(old, 8000)
                        && StockReview.open(retiring, 8000)
                        && StockReview.open(retiring, 23999)
                        && !StockReview.open(closed, 7000),
                "game time can close only the old item-share sale window");
    }

    private static StockView.Listing listing(long id, String industry, int price, int owned) {
        return new StockView.Listing(
                id, "minecraft:stone", "石头", industry, price, 25, "ACTIVE", owned, 0);
    }

    private static StockOrder order(int balance, long remaining, long total, long industry) {
        return new StockOrder(8, balance, remaining, total, industry, 0, 2, 5, "", "");
    }

    private static void exceeded(List<StockView.Listing> rows, StockOrder order, String reason) {
        var review = StockReview.calculate(rows, Map.of(1L, order, 2L, order), 2, true);
        check(
                review.problem().contains(reason)
                        && review.lines().get(1).problem().contains(reason),
                "batch exceeded " + reason);
    }

    private static void checkLayout(int width, int height, int content) {
        var l = new StockReview.Layout(width, height, content);
        check(l.left() >= 10 && l.right() + 7 < width, "horizontal space for scrollbar");
        check(
                l.top() >= StockReview.Layout.HEADER && l.bottom() <= l.summaryY() - 5,
                "list clipping");
        check(l.viewport() + l.maxScroll() == content && l.maxScroll() >= 0, "last line reachable");
        check(l.summaryY() + StockReview.Layout.SUMMARY_H + 5 <= l.messageY(), "summary gap");
        check(l.messageY() + 13 <= l.buttonY(), "warning above controls");
        check(l.buttonY() + StockReview.Layout.BUTTON_H <= height - 5, "screen margin");
        check(
                l.buttonWidth() >= 140 && l.left() + 2 * l.buttonWidth() + 6 <= l.right(),
                "button gap");
    }

    private static void check(boolean result, String description) {
        if (!result) throw new AssertionError(description);
    }
}
