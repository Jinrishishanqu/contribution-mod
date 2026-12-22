package cn.contribution.stock;

import java.util.List;
import java.util.Map;

public final class StockView {
    private StockView() {}

    public record Listing(
            long id,
            String itemId,
            String name,
            String industry,
            int price,
            int initialPrice,
            String status,
            int owned,
            long listedDay) {}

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
            boolean replay) {}
}
