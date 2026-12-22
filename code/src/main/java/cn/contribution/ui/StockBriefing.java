package cn.contribution.ui;

import cn.contribution.industry.BuiltInIndustry;
import cn.contribution.stock.StockPricing;
import cn.contribution.stock.StockTrading;
import cn.contribution.stock.StockView;

import java.util.ArrayList;
import java.util.List;

/** Shared display-only labels. Trades are always rechecked against the current database state. */
public final class StockBriefing {
    public static final String RULES = "08:00 日结后全天交易 · 买入免费 · 卖出 2% 四舍五入，至少 1 点";
    public static final String HOLDING = "每只股票每天最多买入、卖出各一次，当日买入次日可卖。待退市只能在当天 14:00 前卖出，自动退市免手续费。";
    public static final String CAPS =
            "买入后持仓市值合计上限 "
                    + StockTrading.MAX_PORTFOLIO
                    + "，单行业上限 "
                    + StockTrading.MAX_INDUSTRY
                    + "。卖出不返还近 24 小时额度。";

    private StockBriefing() {}

    public static String quota(StockView.Market market) {
        return "24h 买入剩余 " + market.remainingBuy() + "/" + StockTrading.MAX_24H_BUY;
    }

    public static String marketState(long marketDay, long clockDay, int time) {
        if (clockDay < 0 || time < 0) return "时钟暂不可用";
        if (marketDay != (time < 2000 ? clockDay - 1 : clockDay)) return "等待日结";
        return marketDay < 2 ? "第 3 天开放" : "全天交易";
    }

    public static String summary(StockView.Sector sector) {
        if (sector == null) return "暂无样本";
        String data =
                sector.samples() <= 0
                        ? "暂无活跃日"
                        : "核算日 "
                                + sector.day()
                                + " · "
                                + sector.points()
                                + " 分 · "
                                + sector.builders()
                                + " 人 · 近 "
                                + sector.samples()
                                + " 日均 "
                                + sector.average()
                                + " 分";
        return data + (sector.cold() ? " · 扶持" : "");
    }

    public static List<String> sectors(StockView.Market market) {
        List<String> lines = new ArrayList<>();
        lines.add("核算日 " + market.day() + " · " + quota(market));
        var latest =
                market.sectors().values().stream()
                        .filter(v -> v.samples() > 0)
                        .findFirst()
                        .orElse(null);
        lines.add(
                latest == null
                        ? "近期尚无活跃日"
                        : "最近活跃日 " + latest.day() + " · 已记录 " + latest.samples() + "/6 日");
        for (var industry : BuiltInIndustry.values()) {
            String name = industry.displayName();
            var sector = market.sectors().get(name);
            lines.add(
                    name
                            + "   "
                            + (sector == null || sector.samples() == 0
                                    ? "暂无样本"
                                    : sector.points()
                                            + " 分 · "
                                            + sector.builders()
                                            + " 人 · 日均 "
                                            + sector.average()
                                            + (sector.cold() ? " · 扶持" : "")));
        }
        lines.add("");
        lines.add("任一行业满 100 分，当天计为活跃日。");
        lines.add("每人每行业每天最多 1000 分计入股市。");
        lines.add("近 6 个活跃日合计低于 100 分可获扶持。");
        lines.add("达标日该行业前 400 分额外奖励 25%，无需持股。");
        return List.copyOf(lines);
    }

    public static String type(StockView.Listing listing) {
        return StockPricing.style(listing.initialPrice());
    }

    public static String quote(int price, int quantity, boolean sellOnly) {
        if (quantity < 1 || quantity > StockTrading.MAX_SHARES)
            return "股数应为 1–" + StockTrading.MAX_SHARES;
        long gross = (long) price * quantity;
        long fee = StockTrading.fee(false, gross);
        return (sellOnly ? "" : "买付 " + (gross + StockTrading.fee(true, gross)) + " · ")
                + "卖得 "
                + (gross - fee)
                + " · 费 "
                + fee;
    }
}
