package cn.contribution.stock;

import java.util.List;
import java.util.stream.Stream;

/** Stable names only. Never guess the server's current project issues or listing numbers. */
public final class StockCommandSymbols {
    private static final List<String> PERMANENT =
            CompanyLedger.DEFINITIONS.stream()
                    .flatMap(
                            company ->
                                    Stream.of(
                                            company.name(),
                                            company.icon(),
                                            "minecraft:" + company.icon()))
                    .distinct()
                    .toList();

    private StockCommandSymbols() {}

    public static List<String> permanent() {
        return PERMANENT;
    }
}
