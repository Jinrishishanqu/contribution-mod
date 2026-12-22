package cn.contribution.industry.activity;

/** Hourly allowance and the number of twentieths retained per point above the allowance. */
public enum ActivityGroup {
    INTERACTION(1_000, 2),
    BULK(6_000, 4),
    ENGINEERING(12_000, 5),
    EXPLORATION(6_000, 5);

    private final int limit;
    private final int twentieths;

    ActivityGroup(int limit, int twentieths) {
        this.limit = limit;
        this.twentieths = twentieths;
    }

    public int limit() {
        return limit;
    }

    public int twentieths() {
        return twentieths;
    }
}
