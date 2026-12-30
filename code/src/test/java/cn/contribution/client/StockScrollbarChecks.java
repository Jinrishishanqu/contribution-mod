package cn.contribution.client;

import cn.contribution.client.StockScrollbar.Layout;
import cn.contribution.client.StockScrollbar.Plot;
import cn.contribution.stock.StockLineRaster;
import cn.contribution.stock.StockView.PricePoint;

import java.util.BitSet;
import java.util.List;

/** Deterministic scrollbar checks without starting a client or a game world. */
public final class StockScrollbarChecks {
    private StockScrollbarChecks() {}

    public static void main(String[] args) {
        StockReviewChecks.run();
        StockViewportChecks.run();
        for (int height : new int[] {240, 241, 270, 320, 480, 800}) {
            var brief = new StockSectorScreen.Layout(height);
            for (int n : new int[] {9, 10, 11, 12}) {
                int bottom = brief.tableTop(n) + n * brief.rowHeight(n);
                check(
                        brief.tableTop(n) >= 46
                                && brief.rowHeight(n) >= 11
                                && bottom + 40 <= height,
                        "briefing rows and navigation");
            }
            for (int lineHeight : new int[] {9, 12, 14}) {
                int end = 40 + brief.noticeRows(lineHeight) * (lineHeight + 5);
                check(
                        brief.noticeRows(lineHeight) > 0 && end <= height - 36,
                        "news stays above paging controls");
            }
        }
        checkNavigation();
        checkPaging();
        var cache = new StockListCache<String>();
        var industries = new java.util.HashSet<String>();
        industries.add("mining");
        var rows = cache.replace("iron", 1, false, industries, java.util.List.of("a", "b"));
        check(cache.matches("iron", 1, false, industries), "unchanged filters reuse cached rows");
        check(rows == cache.rows(), "cache hit reuses the same immutable list");
        check(!cache.matches("gold", 1, false, industries), "search invalidates");
        check(!cache.matches("iron", 2, false, industries), "sorting invalidates");
        check(!cache.matches("iron", 1, true, industries), "ownership invalidates");
        industries.add("energy");
        check(!cache.matches("iron", 1, false, industries), "industry mutation invalidates");
        check(
                !new StockListCache<String>().matches("iron", 1, false, industries),
                "new dashboard has a new cache");
        StockScrollbar list = new StockScrollbar(78, 238, 8, 16, 4);
        check(list.scrollable(), "long list has a scrollbar");
        check(list.thumbHeight() >= 12 && list.thumbHeight() < 160, "proportional thumb");
        check(list.thumbTop() > 78 && list.thumbTop() < 238, "middle scroll has middle thumb");
        StockScrollbar detail = new StockScrollbar(29, 245, 130, 260, 180);
        check(
                detail.thumbTop() > detail.top()
                        && detail.thumbTop() + detail.thumbHeight() < detail.bottom(),
                "detail thumb stays within visual track");
        check(!new StockScrollbar(78, 238, 0, 0, 4).scrollable(), "short list needs no scrollbar");
        StockClockOrder clock = new StockClockOrder();
        check(clock.accept(10), "first server clock accepted");
        check(!clock.accept(9), "delayed dashboard cannot replace newer heartbeat");
        check(clock.accept(11), "new server sample accepted even if world time goes backwards");
        clock.reset();
        check(clock.accept(1), "new connection starts a new clock sequence");
        checkLayout(320, 240, 4);
        checkLayout(480, 270, 5);
        checkLayout(640, 360, 8);
        checkLayout(640, 338, 7);
        check(
                new Layout(640, 338).tableWidth() < 640 && new Layout(640, 338).orderRail(),
                "desktop market and detail panels");
        check(
                new Layout(320, 240).tableWidth() == 320 && !new Layout(320, 240).orderRail(),
                "small single column");
        for (int w : new int[] {519, 520, 611, 612, 683, 684, 800, 1280})
            for (int h : new int[] {279, 280, 281, 282, 338}) checkLayout(w, h, 2);
        for (int w : new int[] {321, 398, 439, 440, 501, 609, 610, 910, 1600})
            for (int h : new int[] {240, 263, 300, 399, 400, 1024}) checkLayout(w, h, 2);
        checkPlot();
        System.out.println(
                "STOCK_SCROLLBAR_PASS: indicators, compact layout and cached stock charts");
    }

    private static void checkPaging() {
        var empty = StockNavigation.Pages.forRow(0, 0, 5);
        check(
                empty.count() == 1 && !empty.previous() && !empty.next(),
                "empty navigation disabled");
        var middle = StockNavigation.Pages.forRow(5, 12, 5);
        check(middle.page() == 1 && middle.previous() && middle.next(), "middle page");
        var end = StockNavigation.Pages.forRow(10, 12, 5);
        check(end.page() * 5 == 10 && end.previous() && !end.next(), "no duplicate final rows");
        var resized = StockNavigation.Pages.forRow(10, 12, 8);
        check(resized.page() == 1 && resized.count() == 2, "resizing keeps current row in view");
        for (int n = 0; n <= 512; n++)
            for (int capacity = 1; capacity <= 12; capacity++) {
                int last = StockNavigation.Pages.forRow(n + 1, n, capacity).page();
                check(last == Math.max(0, n - 1) / capacity, "shorter refresh clamps page");
            }
    }

    private static void checkNavigation() {
        var scroller = new StockScrollbar(70, 190, 2, 8, 4);
        check(scroller.valueAt(2, 0) == 0 && scroller.valueAt(250, 0) == 8, "track clamps jumps");
        check(scroller.valueAt(scroller.thumbTop() + 9, 9) == 2, "grab thumb stays put");
        check(new StockScrollbar(10, 10, 1, 0, 4).valueAt(14, 0) == 0, "empty track");
        var a =
                new cn.contribution.stock.StockView.Listing(
                        3, "minecraft:stone", "石头", "采矿", 24, 24, "ACTIVE", 0, 2);
        var b =
                new cn.contribution.stock.StockView.Listing(
                        13, "minecraft:beacon", "信标", "建筑", 27, 27, "ACTIVE", 1, 2);
        for (var term : List.of("石", "采矿", "stone", "#3", "3"))
            check(StockFilters.matches(a, term) && !StockFilters.matches(b, term), "match " + term);
        var selected = new java.util.HashSet<>(java.util.Set.of(3L, 13L));
        check(
                StockFilters.selected(List.of(b), selected).equals(List.of(b)),
                "cannot trade a hidden stock");
        check(
                StockFilters.selected(List.of(b, a), selected).equals(List.of(a, b)),
                "deterministic execution");
        StockFilters.retainVisible(selected, List.of(a));
        check(selected.equals(java.util.Set.of(3L)), "filter drops hidden selection");
        var ticket = cn.contribution.stock.StockTicket.parse("buy 3,13 2 24,27 3 6");
        check(
                cn.contribution.stock.StockTicket.parse(
                                ticket.command().substring("stock order ".length()))
                        .equals(ticket),
                "quoted batch round trip");
        check(cn.contribution.stock.StockTicket.parse("sell 13 1 27 3").tag() == 0, "native order");
        for (String invalid :
                List.of(
                        "sell 13 0 27 3",
                        "buy 1,2 1 33 3",
                        "buy 1,1 1 33,33 3",
                        "buy 1 1 33 1",
                        "sell 13 10001 22 3",
                        "buy 1 1 0 3",
                        "BUY 1 1 3 4",
                        "buy 1 1 2 3 7 1")) {
            try {
                cn.contribution.stock.StockTicket.parse(invalid);
                throw new AssertionError(invalid);
            } catch (IllegalArgumentException expected) {
            }
        }
    }

    private static void checkLayout(int width, int height, int minRows) {
        var layout = new Layout(width, height);
        check(
                layout.clockEnd() - 88 >= 32
                        && layout.clockEnd() + 6 <= layout.noticeX()
                        && layout.noticeX() + layout.noticeWidth() <= width - 146
                        && layout.noticeWidth() >= (layout.compact() ? 32 : 52),
                "quote, notices and comparison are disjoint");
        if (layout.tableWidth() != width) {
            var columns = new Layout(layout.tableWidth(), height);
            check(
                    !columns.compact() && width - columns.width() >= 172,
                    "full quote columns beside inspector");
            check(
                    columns.chartX() + columns.chartW() + 12 < columns.width(),
                    "chart before scrollbar");
            check(layout.listBottom() - 2 >= 64 + 8 * 14 + 3 * 7, "inspector labels stay visible");
        }
        if (layout.orderRail()) {
            check(
                    layout.detailWidth() >= 320 && width - layout.detailWidth() >= 184,
                    "detail and trade controls fit");
            check(
                    layout.railInputY() >= 130
                            && layout.railInputY() + 85 <= layout.chartBottom() - 5,
                    "order inputs and action clearance");
            check(layout.chartBottom() < layout.footerY(), "chart above tabs");
        }
        int right = 12 + layout.searchW();
        for (int i = 0; i < 4; i++) {
            check(layout.optionX(i) >= right + 4, "filter gap");
            right = layout.optionX(i) + layout.optionW();
        }
        check(right <= width - 12, "filter margin");
        check(
                layout.menuX() >= 12 && layout.menuX() + layout.menuW() <= width - 12,
                "industry popup width");
        check(
                Layout.MENU_Y + layout.menuH(10) <= layout.listBottom(),
                "industry popup above footer");
        check(
                layout.rowCount(false) >= minRows && layout.rowCount(true) >= 2,
                "market and profile capacity");
        for (boolean profile : new boolean[] {false, true}) {
            check(layout.rowHeight(profile) >= (profile ? 39 : 29), "room for quote lines");
            check(layout.rowsEnd(profile) <= layout.listBottom(), "rows above footer");
        }
        check(layout.priceX() >= 108 && layout.changeX() - layout.priceX() >= 40, "price text");
        check(
                layout.riskX() - layout.changeX() >= 46 && layout.ownedX() - layout.riskX() >= 46,
                "risk columns");
        check(layout.chartW() >= 50, "sparkline width");
        check(layout.footerY() + 20 == height - 9, "footer alignment");
        check(layout.orderFieldX() == 12 + 52 + 4, "refresh clearance");
        check(
                StockNavigation.previousX(width) >= 124 + 60
                        && StockNavigation.previousX(width) + 52 * 2 + 4 == width - 12,
                "pager and counter");
        check(layout.orderW() >= 35 && layout.tabW() >= 36, "compact labels");
        right = layout.orderFieldX() + Layout.FIELD_W;
        for (int i = 0; i < 5; i++) {
            check(layout.orderX(i) >= right + 4, "order gap");
            right = layout.orderX(i) + layout.orderW();
        }
        check(right <= width - 12, "order margin");
        right = 12 + 52;
        for (int i = 0; i < 6; i++) {
            check(
                    layout.tabX(i) >= right + 4 && layout.tabX(i) + layout.tabW() <= width - 12,
                    "range tab inside footer");
            right = layout.tabX(i) + layout.tabW();
        }
        check(
                64 + layout.plotH() + 16 <= layout.detailBottom(),
                "chart and day axis above trade bar");
        check(layout.detailControlsX() + 252 <= width - 12, "trade controls width");
        check(layout.footerY() - 24 >= layout.detailBottom() + 31, "room for estimate");
    }

    private static void checkPlot() {
        var discontinuous =
                new Plot(
                        List.of(new PricePoint(2, 0), new PricePoint(4, 0)),
                        1,
                        5,
                        80,
                        24,
                        -1,
                        1,
                        true);
        check(
                discontinuous.strokes.length == 2
                        && discontinuous.strokes[0].right() < discontinuous.strokes[1].left(),
                "missing comparison dates must not be connected");
        var empty = new Plot(List.of(), 0, 0, 120, 44);
        check(empty.nearest(0) == -1 && empty.strokes.length == 0, "no fabricated quotes");
        var flat = new Plot(List.of(new PricePoint(29, 22), new PricePoint(30, 22)), 1, 30, 59, 32);
        check(flat.xs[0] == 56 && flat.xs[1] == 58 && flat.ys[0] == 16, "new stock stays on right");
        check(flat.strokes.length == 1, "flat run coalesces");
        var points =
                List.of(
                        new PricePoint(1, 10),
                        new PricePoint(2, 81),
                        new PricePoint(3, 11),
                        new PricePoint(4, 30),
                        new PricePoint(41, 15),
                        new PricePoint(900, 22));
        var plot = new Plot(points, 1, 900, 250, 61);
        check(
                plot.nearest(0) == 1 && plot.nearest(249) == 5,
                "nearest quote at duplicate and last day");
        check(plot.nearest(plot.xs[4] + 1) == 4, "hover locates sampled day");
        var expected = new BitSet();
        for (int i = 1; i < points.size(); i++) {
            StockLineRaster.traceConnected(
                    plot.xs[i - 1],
                    plot.ys[i - 1],
                    plot.xs[i],
                    plot.ys[i],
                    (x, y) -> expected.set(y * plot.width + x));
        }
        var actual = new BitSet();
        for (var stroke : plot.strokes) {
            check(
                    stroke.left() >= 0
                            && stroke.top() >= 0
                            && stroke.right() <= plot.width
                            && stroke.bottom() <= plot.height,
                    "path inside chart");
            check(
                    stroke.right() - stroke.left() == 1 || stroke.bottom() - stroke.top() == 1,
                    "thin stroke");
            for (int y = stroke.top(); y < stroke.bottom(); y++)
                actual.set(y * plot.width + stroke.left(), y * plot.width + stroke.right());
        }
        check(expected.equals(actual), "pixel coverage retained across compressed reversals");
    }

    private static void check(boolean passed, String label) {
        if (!passed) throw new AssertionError(label);
    }
}
