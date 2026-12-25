package cn.contribution.stock;

/** Read-only limits at quote time. The locked trade still checks every condition independently. */
public record StockOrder(
        long day,
        int balance,
        long remainingBuy,
        long totalValue,
        long industryValue,
        int boughtToday,
        int maxBuy,
        int maxSell,
        String buyReason,
        String sellReason,
        Long eligibleTotal) {

    /** Older JSON snapshots and callers omit the denominator. Missing is not a zero-share week. */
    public StockOrder(
            long day,
            int balance,
            long remainingBuy,
            long totalValue,
            long industryValue,
            int boughtToday,
            int maxBuy,
            int maxSell,
            String buyReason,
            String sellReason) {
        this(
                day,
                balance,
                remainingBuy,
                totalValue,
                industryValue,
                boughtToday,
                maxBuy,
                maxSell,
                buyReason,
                sellReason,
                null);
    }

    /** Shared by all symbols in a snapshot. Null balance distinguishes a missing account. */
    record Window(
            long day,
            long clockDay,
            int time,
            boolean fresh,
            Integer balance,
            long remainingBuy,
            long totalValue) {
        StockOrder quote(
                StockView.Listing listing,
                long industryValue,
                int boughtToday,
                boolean bought,
                boolean sold) {
            return quote(listing, industryValue, boughtToday, bought, sold, null);
        }

        StockOrder quote(
                StockView.Listing listing,
                long industryValue,
                int boughtToday,
                boolean bought,
                boolean sold,
                Long eligibleTotal) {
            boolean company = listing.report() != null;
            String blocked = "";
            if (!fresh) blocked = "市场时钟不可用";
            else if (!company && day != (time < 2000 ? clockDay - 1 : clockDay)) blocked = "等待股价核算";
            else if (!company && day < 2) blocked = "第 3 日开放";
            else if (balance == null) blocked = "账户不可用";
            else if ("DELISTED".equals(listing.status())) blocked = "已退市";
            String buy = blocked;
            String sell = blocked;
            int maxBuy = 0;
            int maxSell = 0;
            if (blocked.isEmpty()) {
                int price = listing.price();
                boolean open = StockTrading.canTrade(listing, time);
                int shares = StockTrading.MAX_SHARES - listing.owned();
                long room = StockTrading.MAX_PORTFOLIO - totalValue;
                long sector = StockTrading.MAX_INDUSTRY - industryValue;
                if (!"ACTIVE".equals(listing.status())) buy = "待退市仅可卖出";
                else if (!open) buy = "交易时段已过";
                else if (bought) buy = company ? "本小时已买入" : "今日已买入";
                else if (shares <= 0) buy = "持股已达上限";
                else if (balance < price) buy = "余额不足";
                else if (remainingBuy < price) buy = "24h 买入额度不足";
                else if (room < listing.markIncrease(1)) buy = "总持仓额度不足";
                else if (sector < listing.markIncrease(1)) buy = "行业持仓额度不足";
                else {
                    long budget = Math.min(Math.min(balance, remainingBuy), Math.min(room, sector));
                    maxBuy = (int) Math.min(shares, budget / price);
                    if (company) {
                        while (maxBuy > 0
                                && (listing.markIncrease(maxBuy) > Math.min(room, sector)
                                        || listing.gross(true, maxBuy)
                                                > Math.min(balance, remainingBuy))) maxBuy--;
                    }
                }

                if (!open) sell = "退市日 14:00 前可卖";
                else if (sold) sell = company ? "本小时已卖出" : "今日已卖出";
                else if (listing.owned() == 0) sell = "暂无持仓";
                else if (listing.owned() <= boughtToday)
                    sell = company ? "本小时买入，下小时可卖" : "当日买入次日可卖";
                else {
                    maxSell = sellLimit(listing, listing.owned() - boughtToday, balance);
                    if (maxSell == 0) sell = "卖出将超余额上限";
                }
            }
            return new StockOrder(
                    company ? listing.report().hour() : day,
                    balance == null ? 0 : balance,
                    remainingBuy,
                    totalValue,
                    industryValue,
                    boughtToday,
                    maxBuy,
                    maxSell,
                    buy,
                    sell,
                    eligibleTotal);
        }
    }

    // Net proceeds are monotone, including the minimum fee and a one-point zero-net sale.
    private static int sellLimit(StockView.Listing listing, int available, int balance) {
        long room = Math.min(Integer.MAX_VALUE, Integer.MAX_VALUE - (long) balance);
        int hi = Math.min(StockTrading.MAX_SHARES, available);
        long gross = listing.gross(false, hi);
        if (gross - StockTrading.fee(false, gross) <= room) return hi;
        int lo = 0;
        while (lo + 1 < hi) {
            int mid = (lo + hi) >>> 1;
            gross = listing.gross(false, mid);
            if (gross - StockTrading.fee(false, gross) <= room) lo = mid;
            else hi = mid;
        }
        return lo;
    }
}
