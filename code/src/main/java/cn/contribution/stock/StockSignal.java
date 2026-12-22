package cn.contribution.stock;

import cn.contribution.industry.BuiltInIndustry;
import cn.contribution.industry.SectorActivity;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;

/** Personal work, after hourly discounts and per-player limits, at the last sealed boundary. */
final class StockSignal {
    private StockSignal() {}

    static Map<String, StockView.Sector> board(Connection c, long day) throws SQLException {
        Map<String, StockView.Sector> board = new LinkedHashMap<>();
        SectorActivity.window(c, day)
                .forEach(
                        (industry, summary) ->
                                board.put(
                                        industry.displayName(),
                                        new StockView.Sector(
                                                summary.day(),
                                                summary.points(),
                                                summary.builders(),
                                                summary.average(),
                                                summary.cold(),
                                                summary.samples())));
        return board;
    }

    /** Empty means no active day. An active day's first observation is its own neutral baseline. */
    static Map<BuiltInIndustry, Double> read(Connection c, long sealed) throws SQLException {
        var recent = SectorActivity.window(c, sealed + 1);
        if (recent.isEmpty() || recent.values().iterator().next().day() != sealed) return Map.of();
        var history = SectorActivity.window(c, sealed);
        var result = new EnumMap<BuiltInIndustry, Double>(BuiltInIndustry.class);
        recent.forEach(
                (industry, summary) -> {
                    double today = summary.units() / 20.0;
                    double mean = history.isEmpty() ? today : history.get(industry).meanPoints();
                    result.put(industry, change(today, mean));
                });
        return result;
    }

    static double change(double today, double mean) {
        return (today - mean) / (today + mean + 400);
    }
}
