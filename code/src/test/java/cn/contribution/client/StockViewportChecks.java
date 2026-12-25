package cn.contribution.client;

import cn.contribution.client.StockRowLayout.Cell;
import cn.contribution.client.StockScrollbar.Layout;
import cn.contribution.stock.StockOrder;
import cn.contribution.stock.StockView.Company;
import cn.contribution.stock.StockView.Listing;
import cn.contribution.stock.StockView.PositionInfo;

import java.util.ArrayList;
import java.util.List;

/** Count real row preparations and label fits without loading fonts or a client world. */
final class StockViewportChecks {
    private StockViewportChecks() {}

    private static final StockOrder LIMITS = new StockOrder(1, 300, 100, 0, 0, 0, 8, 2, "", "");

    static void run() {
        var display = new Layout(640, 360);
        int size = display.rowCount(false);
        int[] fits = {0};
        var layout =
                new StockRowLayout(
                        display,
                        (text, span) -> {
                            check(span > 0, "positive column width");
                            fits[0]++;
                            return text;
                        });
        var view =
                new StockViewport<>(
                        size, row -> layout.market(row, LIMITS, 25, UiKit.RED, 15, false));
        var listings = new ArrayList<Listing>();
        for (int i = 0; i < 512; i++) listings.add(stock(i, 26, "采矿"));
        var all = List.copyOf(listings);
        check(
                view.update(all, 0) && view.size() == size && fits[0] == size * 10,
                "only the first page is prepared");
        var first = view.get(0);
        var second = view.get(1);
        for (int i = 0; i < 600; i++) check(!view.update(all, 0), "cached unchanged viewport");
        check(fits[0] == 10 * size && view.get(0) == first, "idle frames never refit");
        view.update(all, 1);
        check(
                fits[0] == 10 * (size + 1) && view.get(0) == second,
                "one new listing for a single scroll step");
        for (int i = 2; i <= all.size() - size; i++) view.update(all, i);
        check(fits[0] == all.size() * 10 && view.size() == size, "bounded sequential traversal");
        view.update(all, 0);
        check(
                view.get(0) != first && fits[0] == 10 * (all.size() + size),
                "off-screen rows released");
        var original = view.get(1);
        view.update(List.of(all.get(1), all.get(0)), 0);
        check(
                view.size() == 2 && view.get(0) == original && view.listing(0) == all.get(1),
                "reorder and shrink reuse listings");
        view.update(List.of(stock(1, 27, "采矿")), 0);
        check(
                view.get(0) != original && view.get(0)[2].value().equals("27"),
                "same id with another quote");
        view.update(List.of(), 0);
        check(view.size() == 0, "empty result");
        var selected = new java.util.HashSet<Long>();
        for (var row : all) selected.add(row.id());
        StockFilters.retainVisible(selected, all);
        check(selected.size() == all.size(), "select all survives a full refresh");
        StockFilters.retainVisible(selected, all.subList(0, 2));
        check(selected.equals(java.util.Set.of(0L, 1L)), "filter removes hidden selections");
        StockFilters.retainVisible(selected, List.of());
        check(selected.isEmpty(), "empty list clears selections");
        checkRows();
    }

    private static Listing stock(long id, int price, String business) {
        var report = new Company(26, 15, 300, 400, 9, 7, business, 100);
        return new Listing(id, "company:" + id, "公司", "资源", price, 25, "ACTIVE", 3, 20, report);
    }

    private static void checkRows() {
        var wide = new StockRowLayout(new Layout(640, 360), (text, width) -> text);
        var compact = new StockRowLayout(new Layout(320, 240), (text, width) -> text);
        var row = stock(1, 26, "采矿");
        var quote = StockDisplay.tradeQuote(row, 2, LIMITS);
        long sellGross = row.gross(false, 2);
        long fee = cn.contribution.stock.StockTrading.fee(false, sellGross);
        check(
                quote.buy().contains(row.gross(true, 2) + " 点")
                        && quote.sell().contains((sellGross - fee) + " 点"),
                "order rail uses real stepped price and net proceeds");
        check(
                StockDisplay.tradeQuote(row, 3, LIMITS).sell().endsWith("—"),
                "no proceeds above sell limit");
        check(StockDisplay.tradeQuote(row, -1, LIMITS).buy().endsWith("—"), "invalid amount");
        check(StockDisplay.tradeQuote(row, 2, null).buy().endsWith("—"), "no quote");
        var full = wide.market(row, LIMITS, 25, UiKit.RED, 0, true);
        check(
                values(full)
                        .equals(
                                List.of(
                                        "公司 #1", "资源 · 扶持", "26", "昨 25", "↑4.0%", "+1", "300",
                                        "预算 9", "3 股", "卖 2")),
                "market labels");
        check(full[1].color() == UiKit.GOLD && full[4].color() == UiKit.RED, "market colors");
        var project = stock(2, 25, "@R:112:限时项目");
        var small = compact.market(project, LIMITS, 25, UiKit.GREEN, 0, false);
        check(
                values(small)
                        .equals(
                                List.of(
                                        "公司 #2", "只卖 · 资源", "25", "持 3", "→0.0%", "+0", "300",
                                        "剩12h")),
                "compact closing project");
        check(
                small[7].color() == UiKit.RED && small[4].color() == UiKit.MUTED,
                "closing and unchanged");
        var old = new Listing(3, "minecraft:stone", "石头", "采矿", 20, 25, "ACTIVE", 0, 3);
        var legacy = wide.market(old, null, 25, UiKit.GREEN, 16, false);
        check(
                legacy.length == 9
                        && legacy[6].value().equals("临近")
                        && legacy[7].value().equals("退市 16"),
                "legacy warning and missing order");
        var position = new PositionInfo(3, 60, 12, 14, 25, 0);
        check(
                values(wide.portfolio(row, LIMITS, position))
                        .equals(
                                List.of(
                                        "公司",
                                        "资源 · 持 3  可卖 2",
                                        "市值 78 · 现价 26",
                                        "均价 20.00 · 合格 7 股",
                                        "浮盈亏 +18",
                                        "+30.0%")),
                "portfolio labels");
        check(
                compact.portfolio(project, LIMITS, position)[3].value().equals("均价 20.00 · 剩12h"),
                "compact portfolio deadline");
        check(wide.portfolio(row, null, null).length == 3, "missing position details");
    }

    private static List<String> values(Cell[] cells) {
        return java.util.Arrays.stream(cells).map(Cell::value).toList();
    }

    private static void check(boolean value, String reason) {
        if (!value) throw new AssertionError(reason);
    }
}
