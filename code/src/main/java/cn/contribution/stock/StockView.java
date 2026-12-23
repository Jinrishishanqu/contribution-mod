package cn.contribution.stock;

import java.util.List;
import java.util.Map;

public final class StockView {
    private StockView() {}

    public record Company(
            int fair,
            int supply,
            int points24,
            int points168,
            int budget,
            int eligible,
            String business,
            long hour) {
        // Preserve the existing optional-client wire shape. Only server-authored descriptions carry
        // this prefix.
        public boolean project() {
            return business != null
                    && (business.startsWith("@P:") || business.startsWith("@R:"))
                    && business.indexOf(':', 3) > 3;
        }

        public boolean closing() {
            return project() && business.startsWith("@R:");
        }

        public long endHour() {
            if (!project()) return -1;
            try {
                return Long.parseLong(business.substring(3, business.indexOf(':', 3)));
            } catch (NumberFormatException ignored) {
                return -1;
            }
        }

        public int hoursLeft() {
            return (int) Math.clamp(endHour() - hour, 0, Integer.MAX_VALUE);
        }

        public String description() {
            return project() ? business.substring(business.indexOf(':', 3) + 1) : business;
        }
    }

    public record Listing(
            long id,
            String itemId,
            String name,
            String industry,
            int price,
            int initialPrice,
            String status,
            int owned,
            long listedDay,
            Company report) {
        public Listing(
                long id,
                String itemId,
                String name,
                String industry,
                int price,
                int initialPrice,
                String status,
                int owned,
                long listedDay) {
            this(id, itemId, name, industry, price, initialPrice, status, owned, listedDay, null);
        }

        public long gross(boolean buy, int quantity) {
            if (report == null
                    || quantity <= 0
                    || quantity > StockTrading.MAX_SHARES
                    || !buy && quantity > report.supply()) return (long) price * quantity;
            return CompanyPricing.gross(report.fair(), report.supply(), buy, quantity);
        }

        /** Revalue existing shares at the marginal quote after this purchase. */
        public long markIncrease(int quantity) {
            if (report == null) return (long) price * quantity;
            int next =
                    report.fair()
                            + CompanyPricing.premium(Math.addExact(report.supply(), quantity));
            return (long) next * (owned + quantity) - (long) price * owned;
        }
    }

    public record PricePoint(long day, int price) {}

    public record Market(
            long day,
            int time,
            List<Listing> listings,
            long clockDay,
            int clockTime,
            boolean clockFresh,
            long remainingBuy,
            Map<String, Sector> sectors) {
        public Market(
                long day,
                int time,
                List<Listing> listings,
                long clockDay,
                int clockTime,
                boolean clockFresh) {
            this(day, time, listings, clockDay, clockTime, clockFresh, 0, Map.of());
        }

        public Market {
            sectors = sectors == null ? Map.of() : Map.copyOf(sectors);
        }
    }

    public record Sector(
            long day, int points, int builders, int average, boolean cold, int samples) {}

    public record Detail(
            Listing listing,
            List<PricePoint> prices,
            int requestedDays,
            PriceRange range,
            PositionInfo position,
            Map<Integer, PriceTrend> trends,
            int lastDirection,
            int previousPrice,
            StockOrder order) {
        public Detail(
                Listing listing,
                List<PricePoint> prices,
                int requestedDays,
                PriceRange range,
                PositionInfo position,
                Map<Integer, PriceTrend> trends,
                int lastDirection,
                int previousPrice) {
            this(
                    listing,
                    prices,
                    requestedDays,
                    range,
                    position,
                    trends,
                    lastDirection,
                    previousPrice,
                    null);
        }
    }

    public record PriceRange(int high, int low) {}

    public record PriceTrend(int days, int change, double percent) {}

    public record PositionInfo(
            int quantity,
            long costBasis,
            long firstBuyDay,
            long lastBuyDay,
            int lastBuyPrice,
            long realizedProfit) {}

    public record Portfolio(
            int balance,
            long marketValue,
            long costBasis,
            long unrealizedProfit,
            long realizedProfit,
            Map<Long, PositionInfo> positions) {}

    public record Dashboard(
            Market market,
            Map<Long, List<PricePoint>> curves,
            Map<Long, PriceRange> ranges,
            Portfolio portfolio,
            Map<Long, Integer> lastDirections,
            List<News> news,
            Map<Long, StockOrder> orders) {
        public Dashboard(
                Market market,
                Map<Long, List<PricePoint>> curves,
                Map<Long, PriceRange> ranges,
                Portfolio portfolio,
                Map<Long, Integer> lastDirections,
                List<News> news) {
            this(market, curves, ranges, portfolio, lastDirections, news, Map.of());
        }

        public Dashboard {
            orders = orders == null ? Map.of() : Map.copyOf(orders);
        }
    }

    public record News(String text, long untilClock, boolean good) {}

    public record TradeResult(
            boolean success,
            String message,
            long stockId,
            int quantity,
            int price,
            long fee,
            int balance,
            boolean replay,
            long gross) {
        public TradeResult(
                boolean success,
                String message,
                long stockId,
                int quantity,
                int price,
                long fee,
                int balance,
                boolean replay) {
            this(
                    success,
                    message,
                    stockId,
                    quantity,
                    price,
                    fee,
                    balance,
                    replay,
                    (long) quantity * price);
        }
    }
}
