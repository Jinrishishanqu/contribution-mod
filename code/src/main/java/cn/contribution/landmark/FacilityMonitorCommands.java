package cn.contribution.landmark;

import static cn.contribution.landmark.FacilityWatchStore.*;
import static cn.contribution.landmark.Landmark.*;
import static cn.contribution.landmark.LandmarkDialogs.*;

import static com.mojang.brigadier.arguments.LongArgumentType.getLong;

import static net.minecraft.commands.Commands.*;

import cn.contribution.runtime.ContributionRuntime;
import cn.contribution.ui.CommunityDialogs;
import cn.contribution.ui.DialogStyle;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.*;
import net.minecraft.server.dialog.action.StaticAction;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

final class FacilityMonitorCommands {
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss.SSS").withZone(ZoneOffset.ofHours(8));
    private static final List<String> KINDS = List.of("all", "player", "auto", "area");
    private static final List<String> LABELS = List.of("全部", "玩家", "自动", "区域");

    static void attach(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(
                literal("monitor")
                        .then(
                                argument("id", LongArgumentType.longArg(1))
                                        .executes(x -> open(x, "all", 1, 0, false))
                                        .then(
                                                argument("filter", StringArgumentType.word())
                                                        .suggests(
                                                                (x, b) ->
                                                                        net.minecraft.commands
                                                                                .SharedSuggestionProvider
                                                                                .suggest(KINDS, b))
                                                        .then(
                                                                argument(
                                                                                "page",
                                                                                IntegerArgumentType
                                                                                        .integer(
                                                                                                1,
                                                                                                100000))
                                                                        .executes(
                                                                                x ->
                                                                                        open(
                                                                                                x,
                                                                                                kind(
                                                                                                        x),
                                                                                                number(
                                                                                                        x),
                                                                                                0,
                                                                                                false))
                                                                        .then(
                                                                                argument(
                                                                                                "entry",
                                                                                                LongArgumentType
                                                                                                        .longArg(
                                                                                                                1))
                                                                                        .executes(
                                                                                                x ->
                                                                                                        open(
                                                                                                                x,
                                                                                                                kind(
                                                                                                                        x),
                                                                                                                number(
                                                                                                                        x),
                                                                                                                getLong(
                                                                                                                        x,
                                                                                                                        "entry"),
                                                                                                                false)))))));
        root.then(
                literal("area")
                        .then(
                                argument("id", LongArgumentType.longArg(1))
                                        .executes(x -> open(x, "all", 1, 0, true))));
        root.then(
                literal("watcharea")
                        .then(
                                argument("id", LongArgumentType.longArg(1))
                                        .then(
                                                argument("base", LongArgumentType.longArg(1))
                                                        .then(
                                                                argument(
                                                                                "revision",
                                                                                LongArgumentType
                                                                                        .longArg(0))
                                                                        .then(
                                                                                argument(
                                                                                                "corners",
                                                                                                StringArgumentType
                                                                                                        .greedyString())
                                                                                        .executes(
                                                                                                FacilityMonitorCommands
                                                                                                        ::set))))));
    }

    private static String kind(CommandContext<CommandSourceStack> x) {
        return StringArgumentType.getString(x, "filter");
    }

    private static int number(CommandContext<CommandSourceStack> x) {
        return IntegerArgumentType.getInteger(x, "page");
    }

    private static Player actor(CommandSourceStack src) {
        return new Player(
                src.getPlayer().getUUID(), Commands.hasPermission(Commands.LEVEL_ADMINS).test(src));
    }

    private static int set(CommandContext<CommandSourceStack> x) {
        var src = x.getSource();
        var coords = StringArgumentType.getString(x, "corners");
        long id = getLong(x, "id");
        return CommunityDialogs.run(
                src,
                () ->
                        ContributionRuntime.monitor()
                                .store
                                .change(
                                        actor(src),
                                        id,
                                        getLong(x, "base"),
                                        getLong(x, "revision"),
                                        coords.equals("off") ? null : coords)
                                .thenApply(
                                        r ->
                                                page(
                                                        "监控区域",
                                                        List.of(r.message()),
                                                        List.of(),
                                                        List.of(button("查看监控历史", "monitor " + id)),
                                                        button("设施详情", "view " + id),
                                                        1)));
    }

    private static int open(
            CommandContext<CommandSourceStack> x,
            String kind,
            int index,
            long detail,
            boolean edit) {
        var src = x.getSource();
        var id = getLong(x, "id");
        return CommunityDialogs.run(
                src,
                () -> {
                    var viewer = actor(src);
                    String filter = KINDS.contains(kind) ? kind : "all";
                    return ContributionRuntime.monitor()
                            .store
                            .view(viewer, id, filter, index, detail)
                            .thenApply(
                                    result -> dialog(result, viewer, filter, index, detail, edit));
                });
    }

    static Dialog dialog(View v, Player actor, String kind, int index, long detail, boolean edit) {
        if (v == null) return message("设施已删除或不可见", 0, 1);
        var l = v.item();
        var region = v.region();
        String base = "monitor " + l.id() + " ";
        String list = base + kind + " " + index;
        var back = button("设施详情", "view " + l.id());
        var actions = new ArrayList<ActionButton>();
        var lines = new ArrayList<String>();
        var point = l.data().point();
        if (edit && l.edit(actor)) {
            var box = region != null && region.enabled() ? region.box() : new Box(point, point);
            var head =
                    "watcharea "
                            + l.id()
                            + " "
                            + l.revision()
                            + " "
                            + (region == null ? 0 : region.revision())
                            + " ";
            actions.add(submit("保存范围", head + "$(start)|$(end)"));
            if (region != null && region.enabled()) actions.add(button("关闭并保留历史", head + "off"));
            return page(
                    "监控范围 · " + shortName(l.data().name()),
                    List.of(
                            point.realm() + " · 两个对角方块都计入范围",
                            "每边最多 16 格，共最多 256 格。单格只需填写两次相同的 XYZ。",
                            "位置、玩家名、交互和状态变化均向全服公开。"),
                    List.of(
                            textInput("start", "起点 XYZ", box.min().position(), 38),
                            textInput("end", "终点 XYZ", box.max().position(), 38)),
                    actions,
                    button("取消", list),
                    1);
        }
        if (detail > 0) {
            if (v.rows().isEmpty()) lines.add("记录已轮换或不存在");
            else {
                var row = v.rows().getFirst();
                lines.add(DATE.format(Instant.ofEpochMilli(row.ms())) + " · 北京时间");
                lines.add(row.name() + " · 区域版本 " + row.revision());
                lines.add(row.where());
                lines.add("变更前  " + row.before());
                lines.add("变更后  " + row.after());
            }
            return page(
                    "监控记录 #" + detail, lines, List.of(), List.of(back), button("返回监控列表", list), 1);
        }
        lines.add(
                l.archived() != 0
                        ? "已归档 · 暂停监控"
                        : region == null || !region.enabled()
                                ? "未启用监控"
                                : region.label() + " · " + region.box().volume() + " 格");
        lines.add("北京时间 · 约 2 秒入库，跨服设置约 5 秒同步。高频变化超限后汇总。");
        lines.add("玩家和自动记录各保留最近约 8192 条，区域修改长期保留。");
        if (v.rows().isEmpty()) lines.add("本页暂无记录");
        for (var row : v.rows()) {
            boolean area = row.kind().equals("area");
            String label = area ? DialogStyle.cut(row.where(), 17) : row.name();
            String at = DATE.format(Instant.ofEpochMilli(row.ms())).substring(5, 19);
            String where = row.where();
            int sep = where.lastIndexOf(" · ");
            if (sep >= 0 && !area) where = where.substring(sep + 3);
            var title =
                    Component.literal(at + " ")
                            .withColor(DialogStyle.JADE)
                            .append(Component.literal(label).withColor(DialogStyle.TEXT));
            String tooltip =
                    DATE.format(Instant.ofEpochMilli(row.ms()))
                            + "\n"
                            + row.name()
                            + " · "
                            + row.where()
                            + "\n"
                            + row.before()
                            + "\n→ "
                            + row.after();
            if (!area && where.length() + label.length() <= 25)
                title.append(Component.literal("  " + where).withColor(DialogStyle.GOLD));
            actions.add(
                    new ActionButton(
                            new CommonButtonData(
                                    title,
                                    Optional.of(Component.literal(tooltip)),
                                    DialogStyle.WIDTH),
                            Optional.of(
                                    new StaticAction(
                                            new ClickEvent.RunCommand(
                                                    "/facility " + list + " " + row.id())))));
        }
        if (index > 1) actions.add(button("上一页", base + kind + " " + (index - 1)));
        if (v.more()) actions.add(button("下一页", base + kind + " " + (index + 1)));
        for (int i = 0; i < KINDS.size(); i++)
            actions.add(
                    button(
                            (kind.equals(KINDS.get(i)) ? "◆ " : "") + LABELS.get(i),
                            base + KINDS.get(i) + " 1"));
        if (l.edit(actor)) actions.add(button("设置区域", "area " + l.id()));
        actions.add(button("刷新", list));
        return page(
                "监控 · " + shortName(l.data().name()) + " · 第 " + index + " 页",
                lines,
                List.of(),
                actions,
                back,
                1);
    }
}
