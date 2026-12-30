package cn.contribution.client;

import cn.contribution.stock.StockLineRaster;
import cn.contribution.stock.StockView;

import java.util.ArrayList;
import java.util.List;

/** Read-only scrollbar geometry for row lists and the pixel-scrolled detail page. */
final class StockScrollbar {
    private static final int MIN_THUMB = 12;

    private final int top;
    private final int bottom;
    private final int scroll;
    private final int maximum;
    private final int viewport;

    StockScrollbar(int top, int bottom, int scroll, int maximum, int viewport) {
        this.top = top;
        this.bottom = bottom;
        this.maximum = Math.max(0, maximum);
        this.scroll = Math.clamp(scroll, 0, this.maximum);
        this.viewport = Math.max(1, viewport);
    }

    boolean scrollable() {
        return maximum > 0 && bottom > top;
    }

    int top() {
        return top;
    }

    int bottom() {
        return bottom;
    }

    int thumbHeight() {
        int track = Math.max(1, bottom - top);
        return scrollable()
                ? Math.clamp(
                        (int) Math.round(track * (double) viewport / (viewport + maximum)),
                        Math.min(MIN_THUMB, track),
                        track)
                : track;
    }

    int thumbTop() {
        int travel = bottom - top - thumbHeight();
        return top + (maximum == 0 ? 0 : (int) Math.round(travel * (double) scroll / maximum));
    }

    int valueAt(double y, int grabOffset) {
        int travel = bottom - top - thumbHeight();
        if (!scrollable() || travel <= 0) return 0;
        return (int) Math.round(Math.clamp((y - top - grabOffset) / travel, 0.0, 1.0) * maximum);
    }

    /** All coordinates are logical GUI pixels. The same bounds drive input and extraction. */
    record Layout(int width, int height) {
        static final int FILTER_Y = 31;
        static final int MARKET_TOP = 72;
        static final int PROFILE_TOP = 110;
        static final int DETAIL_TOP = 29;
        static final int MENU_Y = 52;
        static final int MENU_ITEM = 19;
        static final int FIELD_W = 42;

        boolean compact() {
            return width < 440;
        }

        // List and portfolio keep the same right-hand controls. Leave room for the clock
        // between the title and the notices button, even at 320 logical pixels.
        int noticeWidth() {
            return compact() ? 34 : 58;
        }

        int noticeX() {
            return width - 146 - noticeWidth();
        }

        int clockEnd() {
            return noticeX() - 6;
        }

        // Keep an entire non-compact table beside the inspector, or show a single column.
        int tableWidth() {
            return width >= 612 && height >= 280 ? width - Math.clamp(width / 4, 172, 238) : width;
        }

        boolean orderRail() {
            return width >= 520 && height >= 282;
        }

        int detailWidth() {
            return orderRail() ? width - Math.clamp(width / 3, 184, 228) : width;
        }

        int chartBottom() {
            return orderRail() ? footerY() - 5 : detailBottom();
        }

        int railInputY() {
            return Math.clamp((chartBottom() - 210) / 3, 0, 32) + 126;
        }

        int optionW() {
            return Math.min(112, (width - 40 - Math.clamp(width / 4, 74, 206)) / 4);
        }

        int searchW() {
            return width - 40 - 4 * optionW();
        }

        int optionX(int index) {
            return 16 + searchW() + index * (optionW() + 4);
        }

        int menuX() {
            return Math.min(optionX(0), width - 12 - menuW());
        }

        int menuW() {
            return compact() ? 176 : 218;
        }

        int menuH(int count) {
            return ((count + 1) / 2) * MENU_ITEM + 8;
        }

        int listTop(boolean profile) {
            return profile ? PROFILE_TOP : MARKET_TOP;
        }

        int listBottom() {
            return height - 50;
        }

        int rowCount(boolean profile) {
            int minHeight = profile ? 39 : (height >= 400 ? 37 : 29);
            return Math.max(1, (listBottom() - listTop(profile)) / minHeight);
        }

        int rowHeight(boolean profile) {
            return Math.min(
                    profile ? 64 : 46, (listBottom() - listTop(profile)) / rowCount(profile));
        }

        int rowsEnd(boolean profile) {
            return listTop(profile) + rowCount(profile) * rowHeight(profile);
        }

        int priceX() {
            return compact() ? width * 36 / 100 : width * 31 / 100;
        }

        int changeX() {
            return compact() ? width * 49 / 100 : width * 43 / 100;
        }

        int riskX() {
            return compact() ? width * 64 / 100 : width * 56 / 100;
        }

        int ownedX() {
            return compact() ? chartX() : width * 69 / 100;
        }

        int chartX() {
            return width * 79 / 100;
        }

        int chartW() {
            return width - chartX() - 16;
        }

        int footerY() {
            return StockNavigation.bottom(height);
        }

        int orderFieldX() {
            return StockNavigation.LEFT + StockNavigation.WIDTH + StockNavigation.GAP;
        }

        int orderW() {
            return Math.min(78, (width - orderFieldX() - FIELD_W - 12 - 5 * 4) / 5);
        }

        int orderX(int index) {
            return index < 2
                    ? orderFieldX() + FIELD_W + 4 + index * (orderW() + 4)
                    : width - 12 - orderW() - (4 - index) * (orderW() + 4);
        }

        int tabW() {
            return Math.min(90, (width - orderFieldX() - 12 - 5 * 4) / 6);
        }

        int tabX(int index) {
            return orderFieldX() + index * (tabW() + 4);
        }

        int detailBottom() {
            return height - 86;
        }

        int plotH() {
            return Math.clamp(detailBottom() - 86, 66, 218);
        }

        int detailControlsX() {
            return (width - 252) / 2;
        }
    }

    /** One cached path per visible instrument and chart size. Coalesces only straight 1px runs. */
    static final class Plot {
        record Stroke(int left, int top, int right, int bottom) {}

        final int low;
        final int high;
        final int width;
        final int height;
        final Stroke[] strokes;
        final int[] xs;
        final int[] ys;

        Plot(
                List<StockView.PricePoint> points,
                long firstDay,
                long lastDay,
                int width,
                int height) {
            this(points, firstDay, lastDay, width, height, 0, 0, false);
        }

        Plot(
                List<StockView.PricePoint> points,
                long firstDay,
                long lastDay,
                int width,
                int height,
                int sharedLow,
                int sharedHigh,
                boolean paired) {
            this.width = width;
            this.height = height;
            int size = points.size();
            xs = new int[size];
            ys = new int[size];
            int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
            for (var point : points) {
                min = Math.min(min, point.price());
                max = Math.max(max, point.price());
            }
            low = paired ? sharedLow : size == 0 ? 0 : min;
            high = paired ? sharedHigh : size == 0 ? 0 : max;
            Pen pen = new Pen();
            for (int i = 0; i < size; i++) {
                var point = points.get(i);
                xs[i] = StockLineRaster.dayX(point.day(), firstDay, lastDay, 0, width);
                ys[i] = y(point.price());
                if (i == 0 || paired && point.day() != points.get(i - 1).day() + 1) {
                    pen.flush();
                    pen.draw(xs[i], ys[i]);
                } else StockLineRaster.traceConnected(xs[i - 1], ys[i - 1], xs[i], ys[i], pen);
            }
            pen.flush();
            strokes = pen.runs.toArray(Stroke[]::new);
        }

        int y(int price) {
            return high == low
                    ? height / 2
                    : (int) Math.round((high - price) * (height - 1.0) / (high - low));
        }

        int nearest(int x) {
            int start = 0, end = xs.length;
            while (start < end) {
                int mid = (start + end) >>> 1;
                if (xs[mid] <= x) start = mid + 1;
                else end = mid;
            }
            if (start == xs.length) return start - 1;
            return start == 0 || xs[start] - x < x - xs[start - 1] ? start : start - 1;
        }

        private static final class Pen implements StockLineRaster.PixelSink {
            final List<Stroke> runs = new ArrayList<>();
            private int x0 = -1, y0, x1, y1;

            @Override
            public void draw(int x, int y) {
                if (x0 != -1 && x == x1 && y == y1) return;
                boolean vertical = x0 == x1 && x1 == x && (y1 - y0) * (y - y1) >= 0;
                boolean horizontal = y0 == y1 && y1 == y && (x1 - x0) * (x - x1) >= 0;
                if (x0 == -1 || !(vertical || horizontal)) {
                    flush();
                    x0 = x;
                    y0 = y;
                }
                x1 = x;
                y1 = y;
            }

            void flush() {
                if (x0 != -1)
                    runs.add(
                            new Stroke(
                                    Math.min(x0, x1),
                                    Math.min(y0, y1),
                                    Math.max(x0, x1) + 1,
                                    Math.max(y0, y1) + 1));
                x0 = -1;
            }
        }
    }
}
