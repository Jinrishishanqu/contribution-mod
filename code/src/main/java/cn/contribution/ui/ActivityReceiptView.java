package cn.contribution.ui;

import cn.contribution.industry.ActivityReceipt;
import cn.contribution.industry.BuiltInIndustry;
import cn.contribution.ui.ContributionUiNetwork.Action;
import cn.contribution.ui.ContributionUiNetwork.Snapshot;

import net.minecraft.server.dialog.Dialog;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Both presentations use the same committed values and the same navigation commands. */
final class ActivityReceiptView {
    private static final DateTimeFormatter HOUR =
            DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.ROOT).withZone(ZoneOffset.ofHours(8));

    private ActivityReceiptView() {}

    private static String number(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    private static String points(long units) {
        return number(BigDecimal.valueOf(units).divide(BigDecimal.valueOf(20)));
    }

    private static String credits(long units) {
        return number(BigDecimal.valueOf(units).divide(BigDecimal.valueOf(20_000)));
    }

    private static String allowance(ActivityReceipt.Allowance a) {
        String name =
                switch (a.group()) {
                    case INTERACTION -> "交互";
                    case BULK -> "批量";
                    case ENGINEERING -> "工程";
                    case EXPLORATION -> "探索";
                };
        long hourly = Math.max(0, a.group().hourlyCap() * 20L - a.hourUnits());
        long daily = Math.max(0, a.group().dailyCap() * 20L - a.dayUnits());
        String rate =
                a.dayCapped()
                        ? "今日封顶"
                        : a.hourCapped()
                                ? "本小时封顶"
                                : a.fullUnitsLeft() > 0
                                        ? "全额余 " + points(a.fullUnitsLeft())
                                        : "递减至 " + a.discountedPercent() + "%";
        return name
                + "  "
                + rate
                + " · 时余 "
                + points(Math.min(hourly, daily))
                + " · 日余 "
                + points(daily);
    }

    private static String prospect(String name, ActivityReceipt.Prospect p) {
        String status;
        if (p.capped()) status = "本小时配对已满";
        else if (p.awaitingExcavation() > 0)
            status = "待配 " + p.awaitingExcavation() + " 分，尚需亲挖 " + p.blocksNeeded() + " 块";
        else if (p.availableForOre() > 0) status = "掘进余 " + p.availableForOre() + " 分，待采矿";
        else if (p.blocks() % p.blocksPerPoint() != 0) status = "再挖 1 块可积 1 分掘进量";
        else status = p.matched() > 0 ? "已配对 " + p.matched() + " 分" : "暂无配对";
        return name + "  " + status;
    }

    static Snapshot page(ActivityReceipt r, boolean raw) {
        var lines = new ArrayList<String>();
        if (raw) {
            for (var industry : BuiltInIndustry.values())
                lines.add(
                        industry.displayName()
                                + "    "
                                + r.raw().getOrDefault(industry, 0L)
                                + " 分");
        } else {
            lines.add(
                    "本小时 +" + credits(r.hourUnits()) + " 点 · 今日 +" + credits(r.dayUnits()) + " 点");
            var missing = r.pointsToNext();
            lines.add(missing.signum() == 0 ? "累计计数已达上限" : "距下一点还差 " + number(missing) + " 折后分");
            lines.add("已发 " + r.paidCredits() + " 点 · 待发 " + r.pendingCredits() + " 点（含旧建设度）");
            lines.add(
                    "行为累计 "
                            + credits(r.earnedUnits())
                            + " 点，其中扶持 "
                            + credits(r.supportUnits())
                            + " 点");
            lines.add("分组剩余额度 · 1,000 折后分积 1 点");
            for (var a : r.allowances()) lines.add(allowance(a));
            lines.add(
                    "勘探配对 · "
                            + HOUR.format(Instant.ofEpochSecond((r.utcHour() + 1) * 3600))
                            + " 到期（北京时间）");
            lines.add(prospect("普通石层", r.stone()));
            lines.add(prospect("下界岩层", r.nether()));
            lines.add("附加分按探索额度折算，炸药清除不计掘进。");
            lines.add("小时与今日均不含扶持，日额度北京时间 08:00 刷新。");
            lines.add("距下一点含历史余量，待发受结算周期和账户上限影响。");
        }
        String view = raw ? "activity_raw" : "activity";
        var actions =
                List.of(
                        new Action("刷新", "contribution ui " + view),
                        raw
                                ? new Action("贡献回执", "contribution ui activity")
                                : new Action("行业原始分", "contribution ui activity_raw"),
                        new Action("入账流水", "contribution ui history self - type=DEVELOP"));
        return new Snapshot(
                raw ? "行业原始分" : "个人贡献回执",
                view,
                List.of(),
                lines.stream().map(List::of).toList(),
                actions,
                raw ? "折算前累计 · 包含超出额度的原始分" : "仅显示已提交进度 · 实际到账请查入账流水");
    }

    static Dialog dialog(Snapshot page) {
        var lines = new ArrayList<String>();
        lines.add(page.note());
        for (var row : page.rows()) lines.add(row.getFirst());
        var controls =
                page.actions().stream()
                        .map(
                                a ->
                                        ContributionDialogs.button(
                                                a.label(),
                                                a.command().substring("contribution ui ".length())))
                        .toList();
        return ContributionDialogs.create(page.title(), lines, List.of(), controls, true);
    }
}
