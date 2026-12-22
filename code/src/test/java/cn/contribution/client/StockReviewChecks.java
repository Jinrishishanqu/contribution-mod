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

    public static void run() {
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
        for (int width : new int[] {320, 321, 439, 440, 579, 580, 640, 1291})
            for (int height : new int[] {240, 241, 360, 1080})
                for (int content : new int[] {0, 48, 99, 112, 113, 5000})
                    checkLayout(width, height, content);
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
