package cn.contribution.industry.activity;

/** Hourly allowance and the number of twentieths retained per point above the allowance. */
public enum ActivityGroup {
    INTERACTION(1_000, 2, 1_500, 3_000),
    BULK(6_000, 4, 9_000, 18_000),
    ENGINEERING(12_000, 5, 16_000, 40_000),
    EXPLORATION(6_000, 5, 8_000, 20_000);

    private final int limit;
    private final int twentieths;

    private final int hourlyCap;
    private final int dailyCap;

    ActivityGroup(int limit, int twentieths, int hourlyCap, int dailyCap) {
        this.hourlyCap = hourlyCap;
        this.dailyCap = dailyCap;
        this.limit = limit;
        this.twentieths = twentieths;
    }

    public int hourlyCap() {
        return hourlyCap;
    }

    public int dailyCap() {
        return dailyCap;
    }

    public int limit() {
        return limit;
    }

    public int twentieths() {
        return twentieths;
    }
}
