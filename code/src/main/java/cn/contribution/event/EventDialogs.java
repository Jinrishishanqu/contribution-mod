package cn.contribution.event;

import static cn.contribution.event.EventModel.*;

import cn.contribution.ui.DialogLinks;
import cn.contribution.ui.DialogStyle;

import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;

import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.*;
import net.minecraft.server.dialog.action.*;
import net.minecraft.server.dialog.body.DialogBody;
import net.minecraft.server.dialog.input.TextInput;

import java.time.Instant;
import java.util.*;

final class EventDialogs {
    private EventDialogs() {}

    private static ActionButton button(String label, String command) {
        return new ActionButton(
                DialogStyle.action(label),
                Optional.of(new StaticAction(new ClickEvent.RunCommand("/" + command))));
    }

    private static ActionButton submit(String label, String command) {
        var parsed =
                ParsedTemplate.CODEC
                        .parse(JsonOps.INSTANCE, new JsonPrimitive(command))
                        .getOrThrow();
        return new ActionButton(
                DialogStyle.action(label, DialogStyle.WIDTH),
                Optional.of(new CommandTemplate(parsed)));
    }

    private static Input field(String key, String caption, String value, int limit) {
        return new Input(
                key,
                new TextInput(
                        DialogStyle.WIDTH,
                        Component.literal(caption).withColor(DialogStyle.JADE),
                        true,
                        value,
                        limit,
                        Optional.empty()));
    }

    private static Dialog page(
            String title,
            List<String> lines,
            List<Input> fields,
            List<ActionButton> actions,
            ActionButton back,
            int columns) {
        List<DialogBody> body = new ArrayList<>();
        for (String text : lines) body.add(DialogStyle.body(text));
        return DialogStyle.page("event", title, body, fields, actions, back, columns);
    }

    private static String duration(Plan p) {
        var start = date(p.start());
        var end = date(p.end());
        return start
                + " 至 "
                + (start.substring(0, 10).equals(end.substring(0, 10)) ? end.substring(11) : end);
    }

    static Dialog list(Page p, boolean admin) {
        var actions = new ArrayList<ActionButton>();
        var lines = new ArrayList<String>();
        lines.add("北京时间 · 报名名单公开 · 到场签到可获纪念票");
        if (p.cards().isEmpty())
            lines.add(
                    switch (p.kind()) {
                        case MINE -> "还没有报名记录。";
                        case UPCOMING -> "近期暂无活动。新活动发布时会寄到邮局。";
                        case HISTORY -> "本页暂无活动记录。";
                    });
        for (var card : p.cards()) {
            var e = card.event();
            var plan = e.plan();
            String label =
                    !e.active(p.now())
                            ? e.status(p.now())
                            : card.mine()
                                    ? "已报名"
                                    : card.joined() >= plan.capacity() ? "已满员" : e.status(p.now());
            int tone =
                    e.cancelled()
                            ? DialogStyle.RED
                            : !e.active(p.now())
                                    ? DialogStyle.MUTED
                                    : card.mine() ? DialogStyle.JADE : DialogStyle.GOLD;
            var text =
                    Component.literal(date(plan.start()).substring(5) + "  ")
                            .withColor(DialogStyle.JADE)
                            .append(
                                    Component.literal(DialogStyle.cut(plan.title(), 14))
                                            .withColor(DialogStyle.TEXT))
                            .append(Component.literal("  " + label).withColor(tone));
            var hint =
                    Component.literal(
                            plan.title()
                                    + " · "
                                    + e.status(p.now())
                                    + "\n"
                                    + duration(plan)
                                    + "\n"
                                    + card.joined()
                                    + " / "
                                    + plan.capacity()
                                    + " 人 · "
                                    + plan.place().display());
            var common = new CommonButtonData(text, Optional.of(hint), DialogStyle.WIDTH);
            actions.add(
                    new ActionButton(
                            common,
                            Optional.of(
                                    new StaticAction(
                                            new ClickEvent.RunCommand("/event view " + e.id())))));
        }
        String cmd = "event " + p.kind().name().toLowerCase(Locale.ROOT) + " ";
        if (p.page() > 1) actions.add(button("上一页", cmd + (p.page() - 1)));
        if (p.more()) actions.add(button("下一页", cmd + (p.page() + 1)));
        if (p.kind() != ListKind.UPCOMING) actions.add(button("近期活动", "event"));
        if (p.kind() != ListKind.MINE) actions.add(button("我的活动", "event mine"));
        if (p.kind() != ListKind.HISTORY) actions.add(button("往期与取消", "event history"));
        actions.add(button("我的纪念票", "chronicle tickets"));
        if (admin) actions.add(button("发布活动", "event admin new"));
        String heading =
                switch (p.kind()) {
                    case MINE -> "我的活动";
                    case UPCOMING -> "活动中心";
                    case HISTORY -> "活动历史";
                };
        return page(
                heading + " · 第 " + p.page() + " 页",
                lines,
                List.of(),
                actions,
                button("返回社区", "contribution ui community"),
                1);
    }

    static Dialog detail(Detail d, Actor user) {
        var e = d.event();
        var plan = e.plan();
        var guest = d.participant(user.id());
        String progress = guest == null ? "未报名" : guest.arrived() ? "已签到" : "已报名";
        var lines = new ArrayList<DialogBody>();
        lines.add(DialogStyle.line(plan.title(), DialogStyle.GOLD));
        lines.add(
                DialogStyle.line(
                        e.status(d.now()) + " · " + e.creator() + " 发布 · " + progress,
                        e.cancelled() ? DialogStyle.RED : DialogStyle.JADE));
        lines.add(DialogStyle.line("北京时间  " + duration(plan), DialogStyle.TEXT));
        lines.add(DialogStyle.line("集合  " + plan.place().display(), DialogStyle.TEXT));
        lines.add(
                DialogStyle.line(
                        "报名 "
                                + d.guests().size()
                                + " / "
                                + plan.capacity()
                                + " 人  ·  已签到 "
                                + d.attended()
                                + " 人",
                        DialogStyle.JADE));
        if (!plan.description().isEmpty())
            lines.add(DialogStyle.line(plan.description(), DialogStyle.TEXT));
        var actions = new ArrayList<ActionButton>();
        if (e.active(d.now())) {
            String args = " " + e.id() + " " + e.revision();
            if (guest == null) {
                if (d.guests().size() < plan.capacity())
                    actions.add(button("报名参加", "event join" + args));
                else lines.add(DialogStyle.line("名额已满，有玩家退出后可再次报名。", DialogStyle.GOLD));
            } else if (!guest.arrived()) {
                if (d.now() >= plan.start()) actions.add(button("现场签到", "event arrive" + args));
                actions.add(button("退出活动", "event leave" + args));
            }
            lines.add(DialogStyle.line("名单公开。开场后在集合点 32 格内签到，结束后获纪念票。", DialogStyle.MUTED));
            if (guest != null
                    && !guest.arrived()
                    && d.now() >= plan.start()
                    && !plan.place().near(user.here()))
                lines.add(DialogStyle.line("还没到集合点。请核对服务器、维度和坐标。", DialogStyle.GOLD));
        } else if (e.cancelled())
            lines.add(DialogStyle.line("活动已取消，保留报名和签到记录，不发放纪念票。", DialogStyle.MUTED));
        else if (guest != null && guest.arrived()) {
            if (e.recorded()) actions.add(button("查看纪念票", "chronicle tickets"));
            else lines.add(DialogStyle.line("签到已记录，纪念票正在结算。", DialogStyle.MUTED));
        }
        actions.add(button("参与名单", "event guests " + e.id()));
        if (plan.facility() > 0)
            actions.add(button("关联设施 #" + plan.facility(), "facility view " + plan.facility()));
        if (user.admin() && e.active(d.now())) {
            if (d.now() < plan.start()) actions.add(button("修改活动", "event admin edit " + e.id()));
            actions.add(button("取消活动", "event admin cancel " + e.id()));
        }
        actions.add(button("刷新", "event view " + e.id()));
        return DialogLinks.origin(
                "event view " + e.id(),
                DialogStyle.page(
                        "event",
                        "活动 #" + e.id(),
                        lines,
                        List.of(),
                        actions,
                        button("返回活动中心", "event"),
                        2));
    }

    static Dialog guests(Detail d, int index) {
        var lines = new ArrayList<String>();
        long id = d.event().id();
        lines.add(d.event().plan().title() + " · " + d.guests().size() + " 人");
        int start = (index - 1) * 8;
        if (d.guests().size() <= start) lines.add("本页暂无参与者");
        for (int i = start; i < Math.min(start + 8, d.guests().size()); i++) {
            var g = d.guests().get(i);
            lines.add((g.arrived() ? "已签到" : "已报名") + " · " + g.name());
        }
        var actions = new ArrayList<ActionButton>();
        if (index > 1) actions.add(button("上一页", "event guests " + id + " " + (index - 1)));
        if (d.guests().size() > start + 8)
            actions.add(button("下一页", "event guests " + id + " " + (index + 1)));
        var back = button("返回活动", "event view " + id);
        actions.add(button("刷新名单", "event guests " + id + " " + index));
        return page("参与名单 · 第 " + index + " 页", lines, List.of(), actions, back, 2);
    }

    static Dialog message(Receipt r) {
        var back = button("活动中心", "event");
        var actions = new ArrayList<ActionButton>();
        if (r.id() > 0) actions.add(button("查看活动", "event view " + r.id()));
        actions.add(button("我的活动", "event mine"));
        return DialogStyle.page(
                "event",
                r.ok() ? "操作完成" : "无法操作",
                List.of(DialogStyle.line(r.message(), r.ok() ? DialogStyle.JADE : DialogStyle.RED)),
                List.of(),
                actions,
                back,
                2);
    }

    static Dialog cancel(UUID token, Detail d) {
        return page(
                "确认取消活动",
                List.of(
                        d.event().plan().title(),
                        duration(d.event().plan()),
                        "已有 "
                                + d.guests().size()
                                + " 人报名，"
                                + d.attended()
                                + " 人签到。取消后全服将收到通知，不再发放纪念票。该操作不可撤销。"),
                List.of(),
                List.of(button("确认取消活动", "event admin submit " + token + " confirm")),
                button("保留活动", "event view " + d.event().id()),
                1);
    }

    static String[] retryFields(String text) {
        String[] raw = text.split("\\|", -1);
        if (raw.length != 7 || !raw[6].equals(".")) return null;
        int[] limits = {32, 16, 5, 2, 30, 96};
        try {
            for (int i = 0; i < limits.length; i++) raw[i] = clean(raw[i], limits[i]);
        } catch (IllegalArgumentException unsafe) {
            return null;
        }
        return raw;
    }

    static Dialog form(UUID token, Event e, Place here, String[] previous, String message) {
        var p = e == null ? null : e.plan();
        String[] f =
                previous != null
                        ? previous
                        : new String[] {
                            p == null ? "" : p.title(),
                            p == null
                                    ? date((Instant.now().getEpochSecond() / 1800 + 2) * 1800)
                                    : date(p.start()),
                            p == null ? "60" : Long.toString((p.end() - p.start()) / 60),
                            p == null ? "16" : Integer.toString(p.capacity()),
                            p == null ? here.coords() : p.venue(),
                            p == null ? "" : p.description()
                        };
        var fields =
                List.of(
                        field("title", "标题", f[0], 32),
                        field("when", "北京时间  年-月-日 时:分", f[1], 16),
                        field("minutes", "时长（1 至 10080 分钟）", f[2], 5),
                        field("seats", "名额（1 至 64 人）", f[3], 2),
                        field("place", "集合点 XYZ、#设施编号 或「这里」", f[4], 30),
                        field("note", "活动说明（单行，可留空）", f[5], 96));
        var lines = new ArrayList<String>();
        if (!message.isEmpty()) lines.add(message);
        lines.add("坐标所属  " + here.realm());
        lines.add("输入「这里」使用提交时所在位置。关联设施会保存该设施当前的坐标。");
        lines.add("保存后全服收到邮件，集合点公开。请勿输入竖线。");
        return page(
                e == null ? "发布活动" : "编辑活动",
                lines,
                fields,
                List.of(
                        submit(
                                e == null ? "发布并通知全服" : "保存并通知全服",
                                "event admin submit "
                                        + token
                                        + " $(title)|$(when)|$(minutes)|$(seats)|$(place)|$(note)|.")),
                button(e == null ? "取消发布" : "放弃修改", e == null ? "event" : "event view " + e.id()),
                1);
    }
}
