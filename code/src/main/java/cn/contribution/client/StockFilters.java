package cn.contribution.client;

import cn.contribution.stock.StockView;
import cn.contribution.ui.StockBriefing;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class StockFilters {
    private StockFilters() {}

    static boolean matches(StockView.Listing stock, String normalized) {
        if (normalized.isEmpty()) return true;
        String id = Long.toString(stock.id());
        if (normalized.startsWith("#")) return id.equals(normalized.substring(1));
        if (normalized.chars().allMatch(c -> c >= '0' && c <= '9')) return id.equals(normalized);
        return stock.name().toLowerCase(Locale.ROOT).contains(normalized)
                || stock.itemId().toLowerCase(Locale.ROOT).contains(normalized)
                || stock.industry().toLowerCase(Locale.ROOT).contains(normalized)
                || StockBriefing.matchesCompany(stock, normalized);
    }

    static void retainVisible(Set<Long> selected, List<StockView.Listing> rows) {
        if (selected.isEmpty()) return;
        // Only remember IDs at risk of disappearing, not every listing in the server response.
        var hidden = new HashSet<>(selected);
        for (var row : rows) {
            if (hidden.remove(row.id()) && hidden.isEmpty()) return;
        }
        selected.removeAll(hidden);
    }

    static List<StockView.Listing> selected(List<StockView.Listing> rows, Set<Long> selected) {
        return rows.stream()
                .filter(row -> selected.contains(row.id()))
                .sorted(Comparator.comparingLong(StockView.Listing::id))
                .toList();
    }
}
