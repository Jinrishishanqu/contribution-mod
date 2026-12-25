package cn.contribution.client;

import cn.contribution.stock.StockChart;
import cn.contribution.stock.StockOrder;
import cn.contribution.stock.StockPricing;
import cn.contribution.stock.StockTrading;
import cn.contribution.stock.StockView;
import cn.contribution.ui.StockBriefing;

import java.util.List;
import java.util.Locale;

/** Presentation values valid only for one server snapshot. No order or clock state is cached. */
final class StockDisplay {
    private StockDisplay() {}

    record Holding(String average, String percent) {}

    record TradeQuote(String buy, String sell) {}

    static TradeQuote tradeQuote(StockView.Listing listing, int amount, StockOrder order) {
        String buy = "买入支付    —", sell = "卖出净得    —";
        if (order != null && amount > 0 && amount <= StockTrading.MAX_SHARES) {
            if (amount <= order.maxBuy() && !StockBriefing.closing(listing)) {
                long payment = listing.gross(true, amount);
                buy = "买入支付    " + (payment + StockTrading.fee(true, payment)) + " 点";
            }
            if (amount <= order.maxSell()) {
                long gross = listing.gross(false, amount);
                long fee = StockTrading.fee(false, gross);
                sell = "卖出净得    " + (gross - fee) + " 点    手续费 " + fee;
            }
        }
        return new TradeQuote(buy, sell);
    }

    static Holding holding(StockView.Listing row, StockView.PositionInfo position) {
        if (row.owned() <= 0 || position == null) return null;
        long cost = position.costBasis();
        return new Holding(
                String.format(Locale.ROOT, "%.2f", cost / (double) row.owned()),
                percent((long) row.price() * row.owned() - cost, cost));
    }

    record Axis(String first, String middle, String last) {}

    private static String tick(boolean company, long day) {
        return company ? StockBriefing.monthDay(day) : Long.toString(day);
    }

    static Axis axis(boolean company, List<StockView.PricePoint> points) {
        if (points.isEmpty()) return new Axis("", "", "");
        long first = points.getFirst().day(), last = points.getLast().day();
        if (first == last) return new Axis("", tick(company, first), "");
        return new Axis(
                tick(company, first),
                last - first >= 2 ? tick(company, first + (last - first) / 2) : "",
                tick(company, last));
    }

    static int movement(
            int current, int previous, List<StockView.PricePoint> history, int lastDirection) {
        int movement = Integer.compare(current, previous);
        if (movement == 0) movement = StockChart.lastMovement(history);
        if (movement == 0) movement = lastDirection;
        return movement;
    }

    static final class Detail {
        final String change, listed, firstBuy, lastBuy, thresholdText, week, month, year;
        final int direction, threshold;
        final boolean nearThreshold;
        final Axis axis;
        final Holding holding;

        Detail(StockView.Detail detail) {
            var row = detail.listing();
            var position = detail.position();
            int previous = detail.previousPrice();
            change = changeText(dailyPercent(row.price(), previous));
            direction = movement(row.price(), previous, detail.prices(), detail.lastDirection());
            axis = axis(row.report() != null, detail.prices());
            listed = StockBriefing.date(row, row.listedDay());
            holding = holding(row, position);
            firstBuy = holding == null ? "" : StockBriefing.date(row, position.firstBuyDay());
            lastBuy = holding == null ? "" : StockBriefing.date(row, position.lastBuyDay());
            threshold =
                    row.report() == null
                            ? StockPricing.retirementThreshold(
                                    row.initialPrice(), detail.range().high())
                            : row.report().fair();
            double multiple = row.price() / (double) Math.max(1, threshold);
            nearThreshold = row.report() == null && multiple <= 1.25;
            thresholdText =
                    row.report() == null
                            ? String.format(Locale.ROOT, "当前/阈值 %.2f 倍", multiple)
                            : "";
            week = trend(detail.trends(), 7);
            month = trend(detail.trends(), 30);
            year = trend(detail.trends(), 360);
        }
    }

    static int amount(String text) {
        if (text.isEmpty() || text.length() > 5 || text.charAt(0) == '+') return -1;
        try {
            int value = Integer.parseInt(text);
            return value >= 1 && value <= StockTrading.MAX_SHARES ? value : -1;
        } catch (NumberFormatException invalid) {
            return -1;
        }
    }

    static double dailyPercent(int price, int previous) {
        return previous == 0 ? 0 : (price - previous) * 100.0 / previous;
    }

    static int gainColor(long value) {
        return value > 0 ? UiKit.RED : value < 0 ? UiKit.GREEN : UiKit.TEXT;
    }

    static String signed(long value) {
        return value >= 0 ? "+" + value : String.valueOf(value);
    }

    static String percent(long difference, long base) {
        return base <= 0 ? "--" : String.format(Locale.ROOT, "%+.1f%%", difference * 100.0 / base);
    }

    static String changeText(double change) {
        return change > 0
                ? String.format(Locale.ROOT, "↑%.1f%%", change)
                : change < 0 ? String.format(Locale.ROOT, "↓%.1f%%", -change) : "→0.0%";
    }

    private static String trend(java.util.Map<Integer, StockView.PriceTrend> trends, int days) {
        var value = trends.get(days);
        return value == null
                ? "--"
                : signed(value.change())
                        + " ("
                        + String.format(Locale.ROOT, "%+.1f%%", value.percent())
                        + ")";
    }
}
