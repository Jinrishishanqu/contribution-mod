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

    /** Current week's allocation before account balance limits, shared with settlement. */
    public static int dividend(int budget, int eligible, long allEligible) {
        if (budget < 0 || eligible < 0 || allEligible < eligible)
            throw new IllegalArgumentException("Invalid dividend allocation");
        if (eligible == 0) return 0;
        return (int) Math.min(eligible, (long) budget * eligible / allEligible);
    }

    /** Divide before multiplying, since the whole market's proceeds times shares may overflow. */
    static long redemptionShare(long pool, int supply, int shares) {
        if (pool < 0 || shares < 0 || supply < shares)
            throw new IllegalArgumentException("Invalid project allocation");
        if (shares == 0) return 0;
        return (pool / supply) * shares + (pool % supply) * shares / supply;
    }

    /** Hypothetical net proceeds if all holders redeemed now at the given fair value. */
    public static long redemptionNet(int fair, int supply, int shares) {
        long amount = redemptionShare(gross(fair, supply, false, supply), supply, shares);
        return amount - StockTrading.fee(false, amount);
    }
}
