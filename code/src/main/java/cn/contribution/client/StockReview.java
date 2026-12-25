package cn.contribution.client;

import cn.contribution.stock.StockOrder;
import cn.contribution.stock.StockTrading;
import cn.contribution.stock.StockView;
import cn.contribution.ui.StockBriefing;
import cn.contribution.ui.StockOutlook;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Read-only order preview, in the same stock-id order the server will process. */
record StockReview(
        boolean buy,
        int amount,
        List<Line> lines,
        long gross,
        long fee,
        Integer balance,
        String problem) {
    record Line(
            StockView.Listing stock,
            long gross,
            long fee,
            long settlement,
            String problem,
            List<String> outlook) {}

    /** Only old item shares use the in-game 14:00 cutoff. Company limits come from the quote. */
    static boolean open(StockView.Listing stock, int clockTime) {
        if ("DELISTED".equals(stock.status())) return false;
        return stock.report() != null
                || !"RETIRING".equals(stock.status())
                || clockTime < 0
                || StockTrading.canTrade("RETIRING", clockTime);
    }

    /** Ignore the second press of a double-click that opened a different screen. */
    static boolean canConfirm(long elapsedNanos, boolean current, boolean pending) {
        return !pending && current && elapsedNanos >= UiKit.CONFIRM_DELAY_NANOS;
    }

    static StockReview calculate(
            List<StockView.Listing> rows, Map<Long, StockOrder> orders, int amount, boolean buy) {
        if (rows.isEmpty() || amount < 1 || amount > StockTrading.MAX_SHARES) {
            return new StockReview(
                    buy, amount, List.of(), 0, 0, null, rows.isEmpty() ? "未选择股票" : "请检查交易股数");
        }
        var lines = new ArrayList<Line>(rows.size());
        var byIndustry = new HashMap<String, Long>();
        StockOrder first = orders.get(rows.getFirst().id());
        long gross = 0, fees = 0, marked = 0, lastId = -1;
        boolean company = rows.getFirst().report() != null;
        String problem = "";
        for (var stock : rows) {
            var quote = orders.get(stock.id());
            long value = stock.gross(buy, amount);
            long fee = StockTrading.fee(buy, value);
            gross += value;
            fees += fee;
            long increase = buy ? stock.markIncrease(amount) : 0;
            marked += increase;
            long industry = byIndustry.merge(stock.industry(), increase, Long::sum);
            String reason;
            if (first == null || quote == null || stock.price() <= 0) {
                reason = "缺少报价，请刷新行情";
            } else if (company != (stock.report() != null)) {
                reason = "公司和旧股请分开下单";
            } else if (stock.id() <= lastId
                    || quote.day() != first.day()
                    || quote.balance() != first.balance()
                    || quote.totalValue() != first.totalValue()
                    || quote.remainingBuy() != first.remainingBuy()) {
                reason = "报价不一致，请刷新行情";
            } else {
                reason = check(stock, quote, buy, amount, gross, fees, marked, industry);
            }
            long settlement = buy ? value + fee : value - fee;
            lines.add(
                    new Line(
                            stock,
                            value,
                            fee,
                            settlement,
                            reason,
                            reason.isEmpty()
                                    ? StockOutlook.trade(
                                            stock,
                                            quote,
                                            buy,
                                            amount,
                                            buy ? -settlement : settlement)
                                    : List.of()));
            if (problem.isEmpty() && !reason.isEmpty())
                problem = "第 " + lines.size() + " 笔 · " + reason;
            lastId = stock.id();
        }
        return new StockReview(
                buy,
                amount,
                List.copyOf(lines),
                gross,
                fees,
                first == null ? null : first.balance(),
                problem);
    }

    private static String check(
            StockView.Listing stock,
            StockOrder quote,
            boolean buy,
            int amount,
            long gross,
            long fees,
            long marked,
            long industry) {
        String reason = buy ? quote.buyReason() : quote.sellReason();
        if (StockBriefing.settled(stock)) return "项目已清算，无法交易";
        if (buy && StockBriefing.closing(stock)) return "项目已进入退市期，只可卖出";
        if (!reason.isEmpty()) return reason;
        if (buy) {
            if (amount > StockTrading.MAX_SHARES - stock.owned()) return "超过单只持股上限";
            if (gross + fees > quote.balance()) return "累计付款超过可用余额";
            if (gross > quote.remainingBuy()) return "累计买入超过 24 小时剩余额度 " + quote.remainingBuy();
            if (marked > StockTrading.MAX_PORTFOLIO - quote.totalValue())
                return "总持仓市值将超过 " + StockTrading.MAX_PORTFOLIO;
            if (industry > StockTrading.MAX_INDUSTRY - quote.industryValue())
                return "同行业持仓市值将超过 " + StockTrading.MAX_INDUSTRY;
            if (amount > quote.maxBuy()) return "最多可买 " + quote.maxBuy() + " 股";
        } else {
            if (amount > stock.owned() - quote.boughtToday())
                return "可卖 "
                        + Math.max(0, stock.owned() - quote.boughtToday())
                        + (stock.report() == null ? " 股，当日买入次日可卖" : " 股，本小时买入下小时可卖");
            if (gross - fees > Integer.MAX_VALUE - (long) quote.balance()) return "累计净得将超出余额上限";
            if (amount > quote.maxSell()) return "最多可卖 " + quote.maxSell() + " 股";
        }
        return "";
    }

    long settlement() {
        return buy ? gross + fee : gross - fee;
    }

    Long projectedBalance() {
        return balance == null ? null : balance + (buy ? -settlement() : settlement());
    }

    /** Short orders stay centered. Only the detail area scrolls, even on a 320 x 240 GUI. */
    record Layout(int width, int height, int content) {
        static final int HEADER = 28;
        static final int FOOTER = 90;
        static final int BUTTON_H = 20;
        static final int SUMMARY_H = 40;

        static int panelWidth(int width) {
            return Math.min(560, width - 20);
        }

        int left() {
            return (width - panelWidth(width)) / 2;
        }

        int right() {
            return left() + panelWidth(width);
        }

        int viewport() {
            return Math.min(content, Math.max(1, height - HEADER - FOOTER - 10));
        }

        int top() {
            return (height - viewport() - HEADER - FOOTER) / 2 + HEADER;
        }

        int bottom() {
            return top() + viewport();
        }

        int maxScroll() {
            return content - viewport();
        }

        int summaryY() {
            return bottom() + 5;
        }

        int messageY() {
            return summaryY() + SUMMARY_H + 5;
        }

        int buttonY() {
            return bottom() + FOOTER - BUTTON_H;
        }

        int buttonWidth() {
            return (panelWidth(width) - 6) / 2;
        }
    }
}
