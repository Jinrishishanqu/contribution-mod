package cn.contribution.ui;

import cn.contribution.stock.CompanyPricing;
import cn.contribution.stock.StockOrder;
import cn.contribution.stock.StockTrading;
import cn.contribution.stock.StockView;

import java.util.ArrayList;
import java.util.List;

/** Read-only consequences of the same snapshot and order shown by both stock interfaces. */
public final class StockOutlook {
    private StockOutlook() {}

    public static List<String> current(StockView.Listing row, StockOrder order) {
        return preview(row, order, 0, 0);
    }

    /** Use the exact signed cash change from the review, including this order's own fee. */
    public static List<String> trade(
            StockView.Listing row, StockOrder order, boolean buy, int quantity, long cashChange) {
        if (order == null
                || quantity <= 0
                || quantity > StockTrading.MAX_SHARES
                || quantity > (buy ? order.maxBuy() : order.maxSell())) return List.of();
        return preview(row, order, buy ? quantity : -quantity, cashChange);
    }

    // A positive change buys shares, a negative one sells them. Zero is the detail-page snapshot.
    private static List<String> preview(
            StockView.Listing row, StockOrder order, int change, long cashChange) {
        var company = row.report();
        if (company == null
                || order == null
                || "DELISTED".equals(row.status())
                || order.day() != company.hour()
                || company.fair() <= 0
                || row.owned() < 0
                || row.owned() > company.supply()
                || row.owned() + change < 0
                || (long) company.supply() + change > Integer.MAX_VALUE) return List.of();
        return company.project()
                ? project(row, order, change, cashChange)
                : dividend(row, order, change, cashChange);
    }

    private static List<String> dividend(
            StockView.Listing row, StockOrder order, int change, long cashChange) {
        var company = row.report();
        int mine = Math.min(row.owned(), company.eligible());
        if (mine < 0 || company.budget() < 0) return List.of();
        int remaining = Math.max(0, mine + Math.min(change, 0));
        var lines = new ArrayList<String>();
        if (change != 0) {
            lines.add(
                    "本周合格持股 "
                            + mine
                            + " → "
                            + remaining
                            + " 股"
                            + (change > 0 ? " · 新买股份本周不分红" : " · 卖出先扣合格股，补买不恢复"));
        }
        if (mine == 0) {
            lines.add("本周预计分红 0 点。须从周一 00:00 UTC 起连续持有一整周。");
            return lines;
        }
        Long total = order.eligibleTotal();
        if (total == null || total < mine || total > company.supply()) {
            lines.add("缺少全服合格股数，无法按持股比例估算分红。");
            return lines;
        }
        long after = total - (mine - remaining);
        int before = CompanyPricing.dividend(company.budget(), mine, total);
        int award = CompanyPricing.dividend(company.budget(), remaining, after);
        lines.add(
                "本周预算 "
                        + company.budget()
                        + " 点 · 全服合格 "
                        + total
                        + (after == total ? "" : " → " + after)
                        + " 股");
        lines.add("本周预计分红 " + before + (change == 0 ? "" : " → " + award) + " 点，按当前预算和持股比例估算。");
        if (award == 0 && remaining > 0 && company.budget() > 0) lines.add("分摊不足 1 点，向下取整为 0。");
        if (order.balance() + cashChange + award > Integer.MAX_VALUE)
            lines.add("分红时余额超限的部分可用 /stock claim 领取。");
        return lines;
    }

    private static List<String> project(
            StockView.Listing row, StockOrder order, int change, long cashChange) {
        var company = row.report();
        int held = row.owned();
        if (held == 0 && change == 0) return List.of();
        int supply = company.supply();
        long before = CompanyPricing.redemptionNet(company.fair(), supply, held);
        var lines = new ArrayList<String>();
        if (change == 0) {
            int sell = Math.min(held, order.maxSell());
            if (sell > 0) {
                long gross = row.gross(false, sell);
                long net = gross - StockTrading.fee(false, gross);
                lines.add(
                        "现在可卖 "
                                + sell
                                + " 股，净得 "
                                + net
                                + " 点，余额将为 "
                                + ((long) order.balance() + net)
                                + " 点。");
            } else lines.add("当前不可卖出 · " + order.sellReason());
        }
        if (held > 0) lines.add("若不交易，全体清算时我的 " + held + " 股预计净得 " + before + " 点。");
        long after = before;
        long balance = order.balance() + cashChange;
        if (change != 0) {
            int remaining = held + change;
            after = CompanyPricing.redemptionNet(company.fair(), supply + change, remaining);
            if (remaining > 0) lines.add("成交后持有 " + remaining + " 股，全体清算预计净得 " + after + " 点。");
            long difference = cashChange + after - before;
            lines.add(
                    "计入本次"
                            + (change > 0 ? "付款" : "卖出净额")
                            + (difference == 0
                                    ? "，与不交易持平。"
                                    : (difference > 0 ? "，比不交易多 " : "，比不交易少 ")
                                            + Math.abs(difference)
                                            + " 点。"));
        }
        lines.add("假定按当前基本价值立即清算，已扣费。实际到期金额会随业绩和持仓变化。");
        if ((long) order.balance() + before > Integer.MAX_VALUE
                || balance + after > Integer.MAX_VALUE) lines.add("清算时余额超限的部分可用 /stock claim 领取。");
        return lines;
    }
}
