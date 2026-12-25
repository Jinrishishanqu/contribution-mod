package cn.contribution.weekly;

import static cn.contribution.weekly.WeeklyService.*;

import static net.minecraft.commands.Commands.*;

import cn.contribution.runtime.ContributionRuntime;
import cn.contribution.ui.CommunityDialogs;
import cn.contribution.ui.DialogLinks;
import cn.contribution.ui.DialogStyle;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.*;
import net.minecraft.server.dialog.action.StaticAction;
import net.minecraft.server.dialog.body.*;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.*;

public final class WeeklyCommands {
    private static final String HOME = "contribution ui community";
    private static final DateTimeFormatter SHORT =
            DateTimeFormatter.ofPattern("MM.dd HH:mm").withZone(ZONE);

    private WeeklyCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                literal("weekly")
                        .executes(x -> open(x.getSource(), 0, false))
                        .then(literal("now").executes(x -> open(x.getSource(), -1, false)))
                        .then(
                                literal("view")
                                        .then(
                                                argument("week", LongArgumentType.longArg(1))
                                                        .executes(
                                                                x ->
                                                                        open(
                                                                                x.getSource(),
                                                                                LongArgumentType
                                                                                        .getLong(
                                                                                                x,
                                                                                                "week"),
                                                                                false))))
                        .then(
                                literal("highlights")
                                        .then(
                                                argument("week", LongArgumentType.longArg(0))
                                                        .executes(
                                                                x -> {
                                                                    long key =
                                                                            LongArgumentType
                                                                                    .getLong(
                                                                                            x,
                                                                                            "week");
                                                                    return open(
                                                                            x.getSource(),
                                                                            key == 0 ? -1 : key,
                                                                            true);
                                                                })))
                        .then(
                                literal("archive")
                                        .executes(x -> history(x.getSource(), 1))
                                        .then(
                                                argument(
                                                                "page",
                                                                IntegerArgumentType.integer(
                                                                        1, 100000))
                                                        .executes(
                                                                x ->
                                                                        history(
                                                                                x.getSource(),
                                                                                IntegerArgumentType
                                                                                        .getInteger(
                                                                                                x,
                                                                                                "page"))))));
    }

    private static int open(CommandSourceStack src, long key, boolean links) {
        return CommunityDialogs.run(
                src,
                () -> ContributionRuntime.weekly().edition(key).thenApply(e -> render(e, links)));
    }

    private static int history(CommandSourceStack src, int page) {
        return CommunityDialogs.run(
                src,
                () ->
                        ContributionRuntime.weekly()
                                .archive(page)
                                .thenApply(a -> archivePage(a, page)));
    }

    private static ActionButton link(String caption, String target) {
        return new ActionButton(
                DialogStyle.action(caption),
                Optional.of(new StaticAction(new ClickEvent.RunCommand("/" + target))));
    }

    private static Dialog page(
            String title,
            List<PlainMessage> lines,
            List<ActionButton> actions,
            ActionButton back,
            int columns) {
        return DialogStyle.page(
                "weekly", title, new ArrayList<>(lines), List.of(), actions, back, columns);
    }

    private static PlainMessage section(String icon, String text) {
        return new PlainMessage(
                Component.empty()
                        .append(DialogStyle.icon(icon))
                        .append(Component.literal("  " + text).withColor(DialogStyle.JADE)),
                DialogStyle.WIDTH);
    }

    private static String shortTime(long seconds) {
        return SHORT.format(Instant.ofEpochSecond(seconds));
    }

    static Dialog archivePage(Archive archive, int page) {
        List<ActionButton> actions = new ArrayList<>();
        for (long week : archive.starts())
            actions.add(link(date(week) + " 周报", "weekly view " + week));
        if (page > 1) actions.add(link("上一页", "weekly archive " + (page - 1)));
        if (archive.more()) actions.add(link("下一页", "weekly archive " + (page + 1)));
        actions.add(link("本周预览", "weekly now"));
        actions.add(link("最新一期", "weekly"));
        String text =
                archive.starts().isEmpty()
                        ? (page == 1 ? "首期将在本周结束后发布，可先看本周预览。" : "本页暂无周报。")
                        : "以周一的日期标记每期。北京时间周一 08:00 换周。";
        return page(
                "周报合订本 · 第 " + page + " 页",
                List.of(DialogStyle.body(text)),
                actions,
                link("返回社区", HOME),
                2);
    }

    static Dialog render(Edition e, boolean links) {
        if (e == null)
            return page(
                    "服务器周报",
                    List.of(DialogStyle.body("本期尚未发布，或编号无效。")),
                    List.of(link("往期周报", "weekly archive"), link("本周预览", "weekly now")),
                    link("返回社区", HOME),
                    2);
        var d = e.digest();
        var lines = new ArrayList<PlainMessage>();
        var actions = new ArrayList<ActionButton>();
        long id = e.preview() ? 0 : d.week();
        lines.add(
                DialogStyle.body(
                        "北京时间  "
                                + date(d.week())
                                + " 08:00 → "
                                + shortTime(e.preview() ? d.asOf() : d.week() + WEEK)));
        String title = e.preview() ? "服务器周报 · 本周预览" : "服务器周报 · " + date(d.week());
        if (links) {
            lines.add(
                    DialogStyle.body(
                            "精选条目按当前公开状态展示。预告为" + (e.preview() ? "未来七天" : "该期的下一周") + "。"));
            if (e.stories().isEmpty()) {
                lines.add(DialogStyle.body("本期暂无公开条目。"));
                actions.add(link("活动中心", "event"));
            }
            for (var s : e.stories()) actions.add(story(s));
            return DialogLinks.origin(
                    "weekly highlights " + id,
                    page(
                            "公共动态 · " + date(d.week()),
                            lines,
                            actions,
                            link("返回周报", e.preview() ? "weekly now" : "weekly view " + d.week()),
                            1));
        }
        var j = d.jobs();
        var c = d.challenge();
        var m = d.market();
        if (e.preview()) lines.add(DialogStyle.line("每分钟更新，周一 08:05 起归档上一期。", DialogStyle.MUTED));
        else
            lines.add(
                    DialogStyle.line(
                            "发布于 " + shortTime(d.asOf()) + " · 详见公共动态。", DialogStyle.MUTED));

        lines.add(section("challenge", c.title().isEmpty() ? "全服挑战" : "全服挑战 · " + c.title()));
        lines.add(
                DialogStyle.body(
                        switch (c.phase()) {
                            case "won" -> "三项目标全部完成，" + c.people() + " 人参与，" + c.medals() + " 人获章。";
                            case "lost" -> c.people() + " 人参与，未完成全部目标。";
                            case "open" ->
                                    c.people() + " 人参与，" + (e.preview() ? "本周仍可加入。" : "截稿时尚未结算。");
                            default -> "暂无当周挑战记录。";
                        }));
        lines.add(section("task", "任务与委托"));
        lines.add(
                DialogStyle.body(
                        "玩家发布 "
                                + j.posts()
                                + " 单。任务奖励到账 "
                                + j.count()
                                + " 笔，共 "
                                + j.amount()
                                + " 点。"));
        lines.add(section("stock", "常驻公司"));
        if (m.from() < 0 || m.from() >= m.until()) lines.add(DialogStyle.body("暂无已结算的市场时段。"));
        else {
            if (m.from() > d.week() / 3600 || m.until() < d.week() / 3600 + 168)
                lines.add(
                        DialogStyle.body(
                                "统计时段 "
                                        + shortTime(m.from() * 3600)
                                        + " → "
                                        + shortTime(m.until() * 3600)));
            if (m.leader() > 0)
                lines.add(DialogStyle.body("有效分领先  " + m.name() + " · " + m.points() + " 分"));
            else lines.add(DialogStyle.body("暂无公司累积满 1 个有效分。"));
            if (m.until() == d.week() / 3600 + 168)
                lines.add(DialogStyle.body("周末结算分红共 " + m.paid() + " 点。"));
        }
        if (!e.stories().isEmpty()) {
            var lead = e.stories().getFirst();
            lines.add(
                    section(
                            lead.command().startsWith("facility ")
                                    ? "facility"
                                    : lead.command().startsWith("event ") ? "event" : "chronicle",
                            lead.category() + " · " + lead.title()));
        }
        actions.add(link("公共动态与预告", "weekly highlights " + id));
        actions.add(link("往期周报", "weekly archive"));
        actions.add(link(e.preview() ? "刷新本周" : "本周预览", "weekly now"));
        actions.add(link("本周挑战", "task challenge"));
        actions.add(
                link(
                        m.leader() > 0 ? "查看领先公司" : "市场快讯",
                        m.leader() > 0 ? "stock report " + m.leader() : "stock news"));
        actions.add(link("活动中心", "event"));
        return DialogLinks.origin(
                e.preview() ? "weekly now" : "weekly view " + d.week(),
                page(title, lines, actions, link("返回社区", HOME), 2));
    }

    private static ActionButton story(Story story) {
        var text = DialogStyle.cut(story.title(), 14);
        var stamp = shortTime(story.time());
        var caption =
                Component.literal(story.category() + "  ")
                        .withColor(DialogStyle.GOLD)
                        .append(Component.literal(stamp + "  ").withColor(DialogStyle.MUTED))
                        .append(Component.literal(text).withColor(DialogStyle.TEXT));
        var data =
                new CommonButtonData(
                        caption, Optional.of(Component.literal(story.title())), DialogStyle.WIDTH);
        return new ActionButton(
                data,
                Optional.of(new StaticAction(new ClickEvent.RunCommand("/" + story.command()))));
    }
}
