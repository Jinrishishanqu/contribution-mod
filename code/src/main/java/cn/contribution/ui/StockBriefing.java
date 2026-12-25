package cn.contribution.ui;

import cn.contribution.industry.BuiltInIndustry;
import cn.contribution.stock.StockOrder;
import cn.contribution.stock.StockPricing;
import cn.contribution.stock.StockTrading;
import cn.contribution.stock.StockView;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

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

    private static final DateTimeFormatter MONTH_DAY =
            DateTimeFormatter.ofPattern("MM-dd", Locale.ROOT);
    public static final String COMPANY_RULES = "每家公司每现实小时可买、卖各一次。本小时新买的股份，下个整点可卖。";
    public static final String CURVE =
            "基本价值随近 24 小时和 7 天业绩每小时更新。全服每持有 4 股加价 1 点，最多加 8 点。买入逐股计价，卖出反向计价。";
    public static final String DIVIDENDS = "常驻公司每周一 00:00 UTC 自动分红。须整周连续持股，首周无分红，每股最多 1 点。";

    public static final String BUDGET =
            "常驻公司本周累计有效分满 1000 分预算 1 点，满 4000 分预算 2 点，此后每 2000 分加 1 点，最多 12 点。";
    public static final String SENSITIVITY =
            "常驻定价时，精工制造每小时业绩按 8 倍、远征补给按 3 倍，放大到 1000 分为止。原分超过 1000 时保留原分。展示、分红与项目股均用原分。";
    public static final String PROJECTS =
            "10 家常驻公司外，最多同时有 2 家项目公司。项目提前 24 小时预告，上市 14–42 天，清算后冷却 28 天。";
    public static final String SOURCES = "项目股基价 32，无分红，占用主行业额度。近 24 小时和 7 天业绩分别取两家来源公司原始分数的几何平均。";
    public static final String EXIT =
            "每天 00:00 UTC 检查。上市满 11 天后，任一来源近 7 天低于 1000 分即进入退市期。最迟满 39 天进入退市期。";
    public static final String CLEARING =
            "退市期 72 小时，只可卖出。到期按全服持股反向阶梯计算总额，个人按持股比例分得的金额向下取整，再收 2% 手续费，四舍五入且至少 1 点。";
    private static final String FEES = "买入免费，卖出收取 2%，四舍五入，至少 1 点。";

    public static List<String> rules(boolean company) {
        return company
                ? List.of(
                        COMPANY_RULES,
                        FEES,
                        CURVE,
                        CAPS,
                        PROJECTS,
                        SOURCES,
                        EXIT,
                        CLEARING,
                        DIVIDENDS,
                        BUDGET,
                        SENSITIVITY)
                : List.of(RULES, HOLDING, CAPS);
    }

    public static List<String> rules(StockView.Listing row) {
        if (row.report() == null) return rules(false);
        if (project(row))
            return List.of(COMPANY_RULES, FEES, CURVE, CAPS, SOURCES, EXIT, CLEARING, PROJECTS);
        return List.of(COMPANY_RULES, FEES, CURVE, CAPS, DIVIDENDS, BUDGET, SENSITIVITY);
    }

    public static List<String> announcements(List<StockView.News> news) {
        if (news == null || news.isEmpty()) return List.of("暂无市场公告");
        return news.stream().map(item -> "【市场公告】" + item.text()).toList();
    }

    public static boolean project(StockView.Listing row) {
        return row.report() != null && row.report().project();
    }

    public static boolean closing(StockView.Listing row) {
        return project(row)
                && !"DELISTED".equals(row.status())
                && (row.report().closing() || "RETIRING".equals(row.status()));
    }

    public static boolean settled(StockView.Listing row) {
        return "DELISTED".equals(row.status()) && project(row);
    }

    public static String deadline(StockView.Listing row) {
        var report = row.report();
        if (settled(row)) return "已于 " + hour(report.endHour()) + " 清算";
        return closing(row)
                ? "只可卖出 · " + hour(report.endHour()) + " 清算 · 剩 " + report.hoursLeft() + " 小时"
                : "最迟 " + hour(report.endHour()) + " 清算 · 最多 " + report.hoursLeft() + " 小时";
    }

    public static String markedName(StockView.Listing row) {
        if (closing(row) || "RETIRING".equals(row.status())) return "退 · " + row.name();
        return project(row) ? "项目 · " + row.name() : row.name();
    }

    public static int budgetRank(StockView.Listing row) {
        return row.report() == null || project(row) ? -1 : row.report().budget();
    }

    public static boolean matchesCompany(StockView.Listing row, String term) {
        return row.report() != null
                && (type(row).contains(term)
                        || row.report().description().toLowerCase(Locale.ROOT).contains(term));
    }

    public static String metricsTitle(StockView.Listing row) {
        return project(row) ? "业绩与清算" : row.report() == null ? "风险与持仓" : "业绩与分红";
    }

    public static String benefits(StockView.Listing row) {
        var r = row.report();
        return project(row)
                ? "项目股无分红 · 主行业 " + row.industry()
                : "本周分红预算 " + r.budget() + "/12 · 我的合格持股 " + r.eligible() + " 股";
    }

    public static long companyHour(StockView.Market market) {
        for (var row : market.listings()) if (row.report() != null) return row.report().hour();
        return -1;
    }

    public static String hour(long epochHour) {
        return monthDay(Math.floorDiv(epochHour, 24))
                + " "
                + String.format(Locale.ROOT, "%02d:00 UTC", Math.floorMod(epochHour, 24));
    }

    public static String monthDay(long day) {
        return MONTH_DAY.format(LocalDate.ofEpochDay(day));
    }

    public static String date(StockView.Listing row, long day) {
        return row.report() == null ? "第 " + day + " 日" : LocalDate.ofEpochDay(day).toString();
    }

    public static List<String> report(StockView.Listing row) {
        var r = row.report();
        if (r == null) return List.of();
        var lines = new ArrayList<String>();
        if (r.project()) lines.add(deadline(row));
        lines.add(r.description());
        lines.add(
                "基本价值 "
                        + r.fair()
                        + " · 溢价 +"
                        + (row.price() - r.fair())
                        + " · 全服持有 "
                        + r.supply()
                        + " 股");
        lines.add("业绩 24h " + r.points24() + " 分 · 近 7 天 " + r.points168() + " 分");
        lines.add(benefits(row));
        return List.copyOf(lines);
    }

    public static String orderAmount(StockView.Listing row, int amount, long gross) {
        return row.report() == null
                ? "单价 " + row.price() + " × " + amount + " 股 = " + gross
                : amount + " 股 · 分档成交额 " + gross;
    }

    public static int ticketPrice(StockView.Listing row, boolean buy, int amount) {
        return row.report() == null ? row.price() : Math.toIntExact(row.gross(buy, amount));
    }

    public static String quote(StockView.Listing row, int quantity) {
        return quote(row, null, quantity);
    }

    public static String quote(StockView.Listing row, StockOrder order, int quantity) {
        if (settled(row)) return "项目已清算，无法交易";
        if (row.report() == null)
            return quote(row.price(), quantity, !"ACTIVE".equals(row.status()));
        if (quantity < 1 || quantity > StockTrading.MAX_SHARES) return "请检查股数";
        String buy =
                closing(row)
                        ? "已停买"
                        : order != null && quantity > order.maxBuy()
                                ? "买入受限"
                                : "买付 " + row.gross(true, quantity);
        if (order != null && quantity > order.maxSell())
            return buy + " · 可卖 " + order.maxSell() + " 股";
        if (quantity > row.owned()) return buy + " · 可卖不足 " + quantity + " 股";
        long sell = row.gross(false, quantity);
        long fee = StockTrading.fee(false, sell);
        return buy + " · 卖得 " + (sell - fee) + " · 费 " + fee;
    }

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
        long hour = companyHour(market);
        if (hour >= 0) {
            lines.add(hour(hour) + " · " + quota(market));
            lines.add("公司 · 24h / 7 天业绩 · 分红预算或项目期限");
            for (var row : market.listings()) {
                var r = row.report();
                if (r != null)
                    lines.add(
                            markedName(row)
                                    + "   "
                                    + r.points24()
                                    + " / "
                                    + r.points168()
                                    + " 分 · "
                                    + (r.project()
                                            ? deadline(row)
                                            : r.budget() + " 点 / " + r.eligible() + " 股"));
            }
            lines.add(SOURCES);
            lines.add(CLEARING);
            lines.add(SENSITIVITY);
            lines.add(DIVIDENDS);
            lines.add(BUDGET);
            lines.add("行业扶持 · 按游戏日统计");
        } else lines.add(quota(market));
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
        lines.add("每家常驻公司每现实小时计入个人最多 1000 分，全服最多 2000 分。");
        lines.add("近 6 个活跃日合计低于 100 分可获扶持。");
        lines.add("达标日该行业前 400 分额外奖励 25%，无需持股。");
        return List.copyOf(lines);
    }

    public static String type(StockView.Listing listing) {
        if (settled(listing)) return "已清算项目";
        if (project(listing)) return closing(listing) ? "项目股退市中" : "项目股";
        return listing.report() == null ? StockPricing.style(listing.initialPrice()) : "常驻公司";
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
