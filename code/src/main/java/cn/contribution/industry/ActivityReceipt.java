package cn.contribution.industry;

import cn.contribution.industry.activity.ActivityGroup;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;

/**
 * A read-only view of one player's committed counters. Points are in twentieths, except for the
 * mining pairs which are counted before the exploration discount.
 */
public record ActivityReceipt(
        long utcHour,
        long earnedUnits,
        long supportUnits,
        BigDecimal totalCredits,
        long paidCredits,
        List<Allowance> allowances,
        Prospect stone,
        Prospect nether,
        Map<BuiltInIndustry, Long> raw) {
    public ActivityReceipt {
        allowances = List.copyOf(allowances);
        raw = Map.copyOf(raw);
    }

    /** Does not imply an immediate payout. Balance and income may have reached their limits. */
    public long pendingCredits() {
        return Math.max(0L, wholeCredits().longValueExact() - paidCredits);
    }

    private BigDecimal wholeCredits() {
        return totalCredits.setScale(0, RoundingMode.FLOOR).min(BigDecimal.valueOf(Long.MAX_VALUE));
    }

    /** Zero means the counter cannot increase further, never a free point on an exact boundary. */
    public BigDecimal pointsToNext() {
        BigDecimal target = wholeCredits().max(BigDecimal.valueOf(paidCredits));
        if (target.compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) >= 0
                || earnedUnits == Long.MAX_VALUE) return BigDecimal.ZERO;
        return target.add(BigDecimal.ONE).subtract(totalCredits).movePointRight(3);
    }

    public long hourUnits() {
        return allowances.stream().mapToLong(Allowance::hourUnits).sum();
    }

    public long dayUnits() {
        return allowances.stream().mapToLong(Allowance::dayUnits).sum();
    }

    public record Allowance(ActivityGroup group, long hourUnits, long dayUnits) {
        public boolean dayCapped() {
            return dayUnits >= group.dailyCap() * 20L;
        }

        public boolean hourCapped() {
            return hourUnits >= group.hourlyCap() * 20L;
        }

        public long fullUnitsLeft() {
            return Math.max(
                    0,
                    Math.min(group.limit() * 20L - hourUnits, group.dailyCap() * 20L - dayUnits));
        }

        public int discountedPercent() {
            return group.twentieths() * 5;
        }
    }

    public record Prospect(int blocksPerPoint, long blocks, long potential) {
        public long matched() {
            return Math.min(blocks / blocksPerPoint, potential);
        }

        public long availableForOre() {
            return blocks / blocksPerPoint - matched();
        }

        public long awaitingExcavation() {
            return potential - matched();
        }

        public long blocksNeeded() {
            return Math.max(0, potential * blocksPerPoint - blocks);
        }

        public boolean capped() {
            return matched() >= ActivityLedger.PROSPECT_LIMIT;
        }
    }
}
