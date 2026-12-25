package cn.contribution.client;

import static cn.contribution.client.UiKit.*;

import cn.contribution.client.StockScrollbar.Layout;
import cn.contribution.stock.StockOrder;
import cn.contribution.stock.StockView.Listing;
import cn.contribution.stock.StockView.PositionInfo;
import cn.contribution.ui.StockBriefing;

import java.util.ArrayList;
import java.util.List;

/** Snapshot labels with row-relative coordinates. Only the final strings survive layout. */
final class StockRowLayout {
    @FunctionalInterface
    interface Fit {
        String fit(String text, int width);
    }

    record Cell(String value, int x, int y, int color) {}

    private final Layout layout;
    private final Fit fit;

    StockRowLayout(Layout layout, Fit fit) {
        this.layout = layout;
        this.fit = fit;
    }

    private void add(List<Cell> cells, String value, int x, int y, int right, int color) {
        if (right > x) cells.add(new Cell(fit.fit(value, right - x), x, y, color));
    }

    Cell[] market(
            Listing row,
            StockOrder order,
            int previous,
            int color,
            int threshold,
            boolean supported) {
        var cells = new ArrayList<Cell>(10);
        int price = layout.priceX(),
                change = layout.changeX(),
                risk = layout.riskX(),
                owned = layout.ownedX();
        int upper = (layout.rowHeight(false) - 24) / 2, lower = upper + 12;
        boolean small = layout.compact();
        boolean project = StockBriefing.project(row);
        boolean closing = StockBriefing.closing(row);
        String industry;
        if (project) industry = (closing ? "只卖 · " : "项目 · ") + row.industry();
        else if (supported) industry = row.industry() + " · 扶持";
        else industry = small ? row.industry() : row.industry() + " · " + StockBriefing.type(row);
        add(cells, row.name() + " #" + row.id(), 32, upper, price - 4, TEXT);
        add(
                cells,
                industry,
                32,
                lower,
                price - 4,
                closing ? RED : project || supported ? GOLD : MUTED);
        add(cells, Integer.toString(row.price()), price, upper, change - 2, GOLD);
        add(
                cells,
                small ? "持 " + row.owned() : "昨 " + previous,
                price,
                lower,
                change - 2,
                small && row.owned() > 0 ? JADE : MUTED);

        int today = previous == row.price() ? MUTED : color;
        double percent = StockDisplay.dailyPercent(row.price(), previous);
        add(cells, StockDisplay.changeText(percent), change, upper, risk - 2, today);
        add(cells, StockDisplay.signed(row.price() - previous), change, lower, risk - 2, today);

        var report = row.report();
        if (report != null) {
            add(
                    cells,
                    Integer.toString(report.points24()),
                    risk,
                    upper,
                    owned - 2,
                    report.points24() > 0 ? JADE : MUTED);
            String info =
                    project
                            ? (closing ? "剩" : "≤") + report.hoursLeft() + "h"
                            : (small ? "分红 " : "预算 ") + report.budget();
            add(
                    cells,
                    info,
                    risk,
                    lower,
                    owned - 2,
                    closing ? RED : project || report.budget() > 0 ? GOLD : MUTED);
        } else {
            boolean retiring = "RETIRING".equals(row.status());
            boolean warning = row.price() / (double) Math.max(1, threshold) <= 1.25;
            add(
                    cells,
                    retiring ? "待退市" : warning ? "临近" : "正常",
                    risk,
                    upper,
                    owned - 2,
                    retiring ? RED : warning ? GOLD : TEXT);
            add(cells, "退市 " + threshold, risk, lower, owned - 2, MUTED);
        }
        if (!small) {
            int end = layout.chartX() - 3;
            add(cells, row.owned() + " 股", owned, upper, end, row.owned() > 0 ? JADE : TEXT);
            if (order != null)
                add(
                        cells,
                        row.owned() > 0 ? "卖 " + order.maxSell() : "买 " + order.maxBuy(),
                        owned,
                        lower,
                        end,
                        MUTED);
        }
        return cells.toArray(Cell[]::new);
    }

    Cell[] portfolio(Listing row, StockOrder order, PositionInfo holding) {
        var cells = new ArrayList<Cell>(6);
        int second = layout.width() * 36 / 100, third = layout.width() * 70 / 100;
        int top = (layout.rowHeight(true) - 27) / 2, lower = top + 15;
        String prefix = layout.compact() ? "" : row.industry() + " · ";
        String limit = order == null ? "" : "  可卖 " + order.maxSell();
        add(
                cells,
                StockBriefing.markedName(row),
                17,
                top,
                second - 4,
                StockBriefing.closing(row) ? RED : TEXT);
        add(cells, prefix + "持 " + row.owned() + limit, 17, lower, second - 4, MUTED);
        long value = (long) row.price() * row.owned();
        add(cells, "市值 " + value + " · 现价 " + row.price(), second, top, third - 4, TEXT);

        var text = StockDisplay.holding(row, holding);
        if (text != null) {
            String suffix = "";
            if (StockBriefing.project(row))
                suffix =
                        " · "
                                + (StockBriefing.closing(row) ? "剩" : "≤")
                                + row.report().hoursLeft()
                                + "h";
            else if (!layout.compact())
                suffix =
                        row.report() != null
                                ? " · 合格 " + row.report().eligible() + " 股"
                                : " · 买入日 " + holding.lastBuyDay();
            add(cells, "均价 " + text.average() + suffix, second, lower, third - 4, MUTED);
            long gain = value - holding.costBasis();
            int color = StockDisplay.gainColor(gain);
            add(cells, "浮盈亏 " + StockDisplay.signed(gain), third, top, layout.width() - 16, color);
            add(cells, text.percent(), third, lower, layout.width() - 16, color);
        }
        return cells.toArray(Cell[]::new);
    }
}
