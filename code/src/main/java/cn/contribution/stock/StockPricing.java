package cn.contribution.stock;

/** Shared integer price rules for server settlement and both stock interfaces. */
public final class StockPricing {
    private StockPricing() {}

    public static String style(int initialPrice) {
        return initialPrice > 40 ? "旧版股" : initialPrice < 30 ? "稳健型" : "成长型";
    }

    /** Log-price reversion is intentionally weak. Noise is independent across listings. */
    static double dailyReturn(int current, int initial, double signal, double gaussian) {
        boolean defensive = initial < 30;
        double correction = Math.clamp(.025 * Math.log((double) initial / current), -.01, .01);
        double sector = (defensive ? .025 : .04) * Math.clamp(signal, -1, 1);
        double risk = defensive ? .018 : .032;
        double limit = defensive ? .05 : .08;
        return Math.clamp(sector + correction + risk * gaussian, -limit, limit);
    }

    static int ordinaryPrice(int current, int initial, double signal, double gaussian) {
        double change = dailyReturn(current, initial, signal, gaussian);
        // Always allow a one-point tick, including sub-20 prices. Round ties symmetrically.
        int limit = Math.max(1, current * (initial < 30 ? 5 : 8) / 100);
        long move = (change < 0 ? -1 : 1) * Math.min(Math.round(Math.abs(current * change)), limit);
        return (int) Math.clamp(current + move, 1L, (long) priceCap(initial));
    }

    /** The comparison price is floored because stock prices are whole contribution points. */
    public static int retirementThreshold(int initialPrice, int historicalHigh) {
        if (initialPrice <= 0 || historicalHigh <= 0)
            throw new IllegalArgumentException("Stock prices must be positive");
        return Math.max(initialPrice / 2, historicalHigh / 4);
    }

    public static int priceCap(int initialPrice) {
        if (initialPrice <= 0 || initialPrice > Integer.MAX_VALUE / 10)
            throw new IllegalArgumentException("Invalid initial stock price");
        return initialPrice * 10;
    }

    /** One-time swan correction replaces, rather than adds to, the ordinary daily price change. */
    public static int swanPrice(int currentPrice, int initialPrice, boolean good) {
        if (currentPrice <= 0) throw new IllegalArgumentException("Stock prices must be positive");
        return swanPrice(currentPrice, initialPrice, good, 2);
    }

    /** In-flight events retain the rule version captured when they began. */
    static int swanPrice(int currentPrice, int initialPrice, boolean good, int ruleVersion) {
        if (currentPrice <= 0) throw new IllegalArgumentException("Stock prices must be positive");
        int percent = good ? 140 : ruleVersion < 2 ? 60 : 75;
        long adjusted = ((long) currentPrice * percent + 50) / 100;
        return (int) Math.max(1, Math.min(priceCap(initialPrice), adjusted));
    }
}
