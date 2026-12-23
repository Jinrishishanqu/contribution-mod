package cn.contribution.stock;

/** Integer pricing shared by previews, trades and hourly company settlement. */
public final class CompanyPricing {
    private CompanyPricing() {}

    /** The two windows saturate independently. Expiring work alone can never raise the price. */
    public static int value(int base, int day, int week) {
        if (base <= 0 || day < 0 || week < day)
            throw new IllegalArgumentException("Invalid company activity");
        return Math.addExact(base, (int) (7L * day / (day + 7000L) + 9L * week / (week + 18000L)));
    }

    public static int premium(int supply) {
        if (supply < 0) throw new IllegalArgumentException("Negative company supply");
        return Math.min(8, supply / 4);
    }

    /** Sum of premiums on shares [0, supply), including the flat part beyond share 32. */
    private static long curve(int supply) {
        int steps = premium(supply);
        return (long) steps * (supply - 2 * (steps + 1));
    }

    /** A sale walks the purchase curve backwards, charging each marginal step exactly once. */
    public static long gross(int fair, int supply, boolean buy, int qty) {
        if (fair <= 0 || supply < 0 || qty < 0 || (!buy && qty > supply)) {
            throw new IllegalArgumentException("Invalid company order");
        }
        int lower = buy ? supply : supply - qty;
        int upper = buy ? Math.addExact(supply, qty) : supply;
        return (long) fair * qty + curve(upper) - curve(lower);
    }
}
