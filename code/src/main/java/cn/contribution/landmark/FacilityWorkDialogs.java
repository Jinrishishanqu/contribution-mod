package cn.contribution.landmark;

import static cn.contribution.landmark.FacilityWorkService.*;
import static cn.contribution.landmark.Landmark.*;
import static cn.contribution.landmark.LandmarkDialogs.*;

import cn.contribution.ui.DialogStyle;

import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.*;
import net.minecraft.server.dialog.action.StaticAction;

import java.util.*;

final class FacilityWorkDialogs {
    private FacilityWorkDialogs() {}

    private static ActionButton row(
            String label, int color, String summary, String hover, String command) {
        var title =
                Component.literal(label + "  ")
                        .withColor(color)
                        .append(Component.literal(shortName(summary)).withColor(DialogStyle.TEXT));
        var common =
                new CommonButtonData(
                        title, Optional.of(Component.literal(hover)), DialogStyle.WIDTH);
        return new ActionButton(
                common,
                Optional.of(new StaticAction(new ClickEvent.RunCommand("/facility " + command))));
    }

    private static void navigation(List<ActionButton> buttons, String prefix, int p, boolean next) {
        if (p > 1) buttons.add(button("上一页", prefix + " " + (p - 1)));
        if (next) buttons.add(button("下一页", prefix + " " + (p + 1)));
    }

    private static Dialog show(
            String title,
            List<String> lines,
            List<ActionButton> buttons,
            ActionButton back,
            int columns) {
        if (buttons.isEmpty()) buttons.add(button("设施管理", ""));
        return page(title, lines, List.of(), buttons, back, columns);
    }

    private static String category(Bulletin b) {
        return switch (b.kind()) {
            case "OPEN" -> "报修";
            case "DONE" -> "修复";
            default -> "公告";
        };
    }

    private static String heading(Bulletin b) {
        return b.repair() == 0 ? b.text() : b.facility() + " · " + b.text();
    }

    static Dialog announcements(Sheet<Bulletin> sheet, int p) {
        var buttons = new ArrayList<ActionButton>();
        for (var b : sheet.rows()) {
            int tint =
                    switch (b.kind()) {
                        case "OPEN" -> DialogStyle.RED;
                        case "DONE" -> DialogStyle.JADE;
                        default -> DialogStyle.GOLD;
                    };
            buttons.add(
                    row(
                            category(b) + " · " + date(b.posted()).substring(5, 10),
                            tint,
                            heading(b),
                            date(b.posted()) + "   " + b.name() + "\n" + heading(b),
                            "bulletin " + b.number()));
        }
        navigation(buttons, "board", p, sheet.next());
        buttons.add(button("发布公告", "announce"));
        buttons.add(button("我的待办", "todo"));
        return show(
                "设施公告栏 · 第 " + p + " 页",
                List.of(sheet.rows().isEmpty() ? "暂无公告。" : "点击查看全文。报修与修复自动发布。"),
                buttons,
                button("返回设施管理", ""),
                1);
    }

    static Dialog announcement(Bulletin b, UUID withdraw) {
        if (b == null) return result("公告已撤下或所关联的设施不再开放。", "board");
        var lines = new ArrayList<String>();
        lines.add(b.name() + " · " + date(b.posted()));
        if (b.repair() != 0) lines.add(b.facility() + " · 报修单 #" + b.repair());
        lines.add(b.text());
        var buttons = new ArrayList<ActionButton>();
        if (b.repair() != 0) buttons.add(button("查看报修单", "ticket " + b.repair()));
        if (withdraw != null) buttons.add(button("确认撤下公告", "worksend " + withdraw + " confirm"));
        return show(category(b) + " · #" + b.number(), lines, buttons, button("返回公告栏", "board"), 2);
    }

    static Dialog compose(UUID token) {
        var back = button("取消", "board");
        return page(
                "发布设施公告",
                List.of("公开给全服玩家。单行最多 120 字，不可使用竖线。每分钟可发一次。"),
                List.of(textInput("message", "公告正文", "", LENGTH)),
                List.of(submit("发布公告", "worksend " + token + " $(message)|.")),
                back,
                2);
    }

    static Dialog request(Landmark item, UUID token) {
        var back = button("取消", "repairs " + item.id());
        return page(
                "报修 · " + shortName(item.data().name()),
                List.of("填写维修人的完整游戏名，可加 @。离线玩家上线后也会收到待办。", "报修内容会发布在全服公告栏，请勿填写私密信息。"),
                List.of(
                        textInput("technician", "维修人", "", 17),
                        textInput("issue", "故障描述 · 最多 120 字，不含竖线", "", LENGTH)),
                List.of(submit("提交报修", "worksend " + token + " $(technician)|$(issue)|.")),
                back,
                2);
    }

    private static String status(Ticket ticket) {
        if (ticket.closed() > 0) return "已修复";
        return ticket.active() ? "待维修" : "已归档";
    }

    static Dialog repairs(Sheet<Ticket> sheet, ListKind kind, int p) {
        if (sheet == null) return result("设施不存在或已封存。", "");
        Landmark facility = sheet.facility();
        String title =
                switch (kind) {
                    case TODO -> "我的维修待办";
                    case REPORTED -> "我的报修";
                    case REPAIRS -> shortName(facility.data().name()) + " · 维修";
                };
        String prefix =
                switch (kind) {
                    case TODO -> "todo";
                    case REPORTED -> "reported";
                    case REPAIRS -> "repairs " + facility.id();
                };
        boolean archived = facility != null && facility.archived() != 0;
        var buttons = new ArrayList<ActionButton>();
        for (var t : sheet.rows()) {
            String summary = (facility == null ? t.name() + " · " : "") + t.issue();
            int color =
                    t.closed() > 0
                            ? DialogStyle.JADE
                            : t.active() ? DialogStyle.GOLD : DialogStyle.MUTED;
            buttons.add(
                    row(
                            "#" + t.number() + " " + status(t),
                            color,
                            summary,
                            date(t.opened())
                                    + "   "
                                    + t.reporter()
                                    + " → @"
                                    + t.technician()
                                    + "\n"
                                    + t.issue(),
                            "ticket " + t.number()));
        }
        navigation(buttons, prefix, p, sheet.next());
        if (facility != null && !archived)
            buttons.add(button("报修并 @ 玩家", "repair " + facility.id()));
        if (kind != ListKind.TODO) buttons.add(button("我的待办", "todo"));
        if (kind != ListKind.REPORTED) buttons.add(button("我的报修", "reported"));
        buttons.add(button("设施公告栏", "board"));
        var back =
                facility == null ? button("返回设施管理", "") : button("返回设施", "view " + facility.id());
        String intro =
                archived
                        ? "历史记录只读，待办暂停。"
                        : sheet.rows().isEmpty() ? "暂无相关记录。" : "点击查看详情。维修人或申报人可确认恢复。";
        return show(title + " · 第 " + p + " 页", List.of(intro), buttons, back, 1);
    }

    static Dialog detail(Ticket t, UUID finish) {
        if (t == null) return result("报修单不存在或已封存。", "todo");
        var lines = new ArrayList<String>();
        lines.add(t.name() + " · " + status(t));
        lines.add(t.reporter() + " 申报于 " + date(t.opened()));
        lines.add("维修人 @" + t.technician());
        lines.add(t.issue());
        if (t.closed() > 0)
            lines.add((t.reporterClosed() ? "申报人确认恢复 " : "维修人完成 ") + date(t.closed()));
        if (!t.active()) lines.add("历史记录只读。");
        var buttons = new ArrayList<ActionButton>();
        if (finish != null) buttons.add(button("已恢复 · 结束报修", "worksend " + finish + " confirm"));
        buttons.add(button("查看设施", "view " + t.facility()));
        buttons.add(button("我的待办", "todo"));
        buttons.add(button("我的报修", "reported"));
        buttons.add(button("设施公告栏", "board"));
        return show(
                "报修单 #" + t.number(),
                lines,
                buttons,
                button("设施维修记录", "repairs " + t.facility()),
                2);
    }

    static Dialog result(String message, String command) {
        var next =
                button(
                        command.startsWith("ticket ")
                                ? "查看报修单"
                                : command.startsWith("board")
                                        ? "查看公告栏"
                                        : command.equals("todo") ? "我的待办" : "继续",
                        command);
        return page("设施管理", List.of(message), List.of(), List.of(next), button("返回设施管理", ""), 1);
    }
}
