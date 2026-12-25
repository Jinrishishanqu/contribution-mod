package cn.contribution.ui;

import cn.contribution.stock.StockAnalysis;

import java.util.*;

/** Each UTC slot owns its dots. A legacy close never generates a body, wick or synthetic bar. */
final class StockCandleText {
    private StockCandleText() {}

    private static final int[] DOTS = {1, 2, 4, 64, 8, 16, 32, 128};
    private static final int ROWS = 6;

    static List<String> plot(StockAnalysis.Chart data) {
        if (data.bars().isEmpty()) return List.of();
        double low = Double.MAX_VALUE, high = 0;
        if (data.cost() > 0) low = high = data.cost();
        for (var b : data.bars()) {
            low = Math.min(low, b.complete() ? b.low() : b.close());
            high = Math.max(high, b.complete() ? b.high() : b.close());
            if (b.fair() > 0) {
                low = Math.min(low, b.fair());
                high = Math.max(high, b.fair());
            }
        }
        int width = Math.ceilDiv((int) (data.last() - data.first() + 1) * 3, 2);
        var dots = new int[ROWS][width];
        for (var b : data.bars()) {
            int x = (int) (b.day() - data.first()) * 3 + 1;
            int close = y(b.close(), low, high);
            if (!b.complete()) {
                dot(dots, x, close);
                continue;
            }
            int open = y(b.open(), low, high);
            int a = Math.min(open, close), z = Math.max(open, close);
            for (int i = y(b.high(), low, high); i <= y(b.low(), low, high); i++) {
                if (i < a || i > z || i == a || i == z || b.close() < b.open()) dot(dots, x, i);
                if (i >= a && i <= z) {
                    dot(dots, x - 1, i);
                    dot(dots, x + 1, i);
                }
            }
        }
        var result = new ArrayList<String>();
        result.add("纵轴 " + String.format(Locale.ROOT, "%.2f 至 %.2f", low, high));
        encode(result, dots);
        boolean hasFair = data.bars().stream().anyMatch(b -> b.fair() > 0);
        if (hasFair || data.cost() > 0) {
            result.add("基本价值 · 各日实测点，虚线为当前持仓均价");
            var fair = new int[ROWS][width];
            if (data.cost() > 0)
                for (int x = 0; x < width * 2; x += 3) dot(fair, x, y(data.cost(), low, high));
            for (var b : data.bars())
                if (b.fair() > 0) {
                    int x = (int) (b.day() - data.first()) * 3 + 1;
                    int value = y(b.fair(), low, high);
                    dot(fair, x, value);
                    dot(fair, x + 1, value);
                }
            encode(result, fair);
        }
        return result;
    }

    private static int y(double price, double low, double high) {
        return low == high
                ? ROWS * 2
                : (int) Math.round((high - price) * (ROWS * 4 - 1) / (high - low));
    }

    private static void dot(int[][] cells, int x, int y) {
        cells[y / 4][x / 2] |= DOTS[(x % 2) * 4 + y % 4];
    }

    private static void encode(List<String> result, int[][] cells) {
        for (var row : cells) {
            StringBuilder line = new StringBuilder(row.length);
            for (int n : row) line.append((char) (0x2800 + n));
            result.add(line.toString());
        }
    }

    /** At most sixteen endpoint samples. Empty buckets retain an explicit gap. */
    static String trend(List<Integer> prices) {
        int low = Integer.MAX_VALUE, high = 0;
        for (int price : prices)
            if (price > 0) {
                low = Math.min(low, price);
                high = Math.max(high, price);
            }
        int bins = Math.min(16, prices.size());
        var line = new StringBuilder(bins);
        for (int i = 1; i <= bins; i++) {
            int price = prices.get(i * prices.size() / bins - 1);
            line.append(
                    price == 0
                            ? '·'
                            : "▁▂▃▄▅▆▇█"
                                    .charAt(
                                            low == high
                                                    ? 3
                                                    : (int)
                                                            Math.round(
                                                                    (price - low)
                                                                            * 7.0
                                                                            / (high - low))));
        }
        return line.toString();
    }
}
