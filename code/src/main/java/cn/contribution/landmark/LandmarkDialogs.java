package cn.contribution.landmark;

import static cn.contribution.landmark.Landmark.*;

import cn.contribution.ui.DialogStyle;

import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;

import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.*;
import net.minecraft.server.dialog.action.CommandTemplate;
import net.minecraft.server.dialog.action.ParsedTemplate;
import net.minecraft.server.dialog.action.StaticAction;
import net.minecraft.server.dialog.body.DialogBody;
import net.minecraft.server.dialog.body.PlainMessage;
import net.minecraft.server.dialog.input.SingleOptionInput;
import net.minecraft.server.dialog.input.TextInput;

import java.util.*;

final class LandmarkDialogs {
    private static final int WIDTH = DialogStyle.WIDTH;

    private LandmarkDialogs() {}

    static ActionButton button(String label, String command) {
        return new ActionButton(
                DialogStyle.action(label),
                Optional.of(
                        new StaticAction(
                                new ClickEvent.RunCommand(
                                        "/facility" + (command.isEmpty() ? "" : " " + command)))));
    }

    static ActionButton submit(String title, String command) {
        var parsed =
                ParsedTemplate.CODEC
                        .parse(JsonOps.INSTANCE, new JsonPrimitive("facility " + command))
                        .getOrThrow();
        return new ActionButton(
                DialogStyle.action(title), Optional.of(new CommandTemplate(parsed)));
    }

    static Input textInput(String key, String label, String value, int max) {
        return new Input(
                key,
                new TextInput(
                        WIDTH,
                        Component.literal(label).withColor(DialogStyle.JADE),
                        true,
                        value,
                        max,
                        Optional.empty()));
    }

    static Input choiceInput(
            String key, String label, List<String> options, String value, boolean all) {
        var list = new ArrayList<SingleOptionInput.Entry>();
        if (all)
            list.add(
                    new SingleOptionInput.Entry(
                            "全部", Optional.of(Component.literal("全部")), value.equals("全部")));
        for (String option : options)
            list.add(
                    new SingleOptionInput.Entry(
                            option, Optional.of(Component.literal(option)), option.equals(value)));
        return new Input(
                key,
                new SingleOptionInput(
                        WIDTH, list, Component.literal(label).withColor(DialogStyle.JADE), true));
    }

    static Dialog page(
            String title,
            List<String> lines,
            List<Input> inputs,
            List<ActionButton> actions,
            ActionButton back,
            int columns) {
        List<DialogBody> body = new ArrayList<>();
        for (String line : lines) {
            if (line.startsWith("永久删除本条")
                    || line.startsWith("确认后正文不可恢复")
                    || line.startsWith("设施已迁移")) body.add(DialogStyle.line(line, DialogStyle.RED));
            else if (line.startsWith("建设者　")
                    || line.startsWith("设计者　")
                    || line.startsWith("编辑人　")
                    || line.startsWith("变更前  ")
                    || line.startsWith("变更后  ")) {
                int column = line.offsetByCodePoints(0, 3);
                body.add(
                        new PlainMessage(
                                Component.literal(line.substring(0, column))
                                        .withColor(DialogStyle.JADE)
                                        .append(
                                                Component.literal(line.substring(column))
                                                        .withColor(DialogStyle.TEXT)),
                                WIDTH));
            } else if (line.startsWith("〔") && line.endsWith("〕"))
                body.add(DialogStyle.line(line, DialogStyle.JADE));
            else if (line.startsWith("已归档")
                    || line.startsWith("管理员已封存")
                    || line.startsWith("历史资料只供查阅")
                    || line.startsWith("历史记录只读")
                    || line.startsWith("未启用监控")) body.add(DialogStyle.line(line, DialogStyle.GOLD));
            else body.add(DialogStyle.body(line));
        }
        return DialogStyle.page("facility", title, body, inputs, actions, back, columns);
    }

    private static ActionButton directory(int page) {
        return button("返回目录", "page " + page);
    }

    private static String show(String value) {
        return value.isEmpty() ? "未填写" : value;
    }

    private static String credits(String creator, String others) {
        return creator + (others.isEmpty() ? "" : "、" + others.replace(",", "、"));
    }

    private static String location(Point point) {
        return point.realm() + " · XYZ " + point.position();
    }

    static String shortName(String name) {
        return DialogStyle.cut(name, 14);
    }

    static Dialog board(Page entries, Query filter, int page) {
        var lines = new ArrayList<String>();
        lines.add(
                "第 "
                        + page
                        + " 页 · "
                        + filter.scope()
                        + " · "
                        + (filter.server().isEmpty() ? "全服" : filter.server()));
        if (!filter.equals(Query.ALL))
            lines.add(
                    "类别 "
                            + filter.type()
                            + " · 参观 "
                            + filter.access()
                            + (filter.keyword().isEmpty() ? "" : " · " + filter.keyword()));

        boolean history = filter.scope().equals("已归档");
        if (history) lines.add("历史设施仅供查阅。封存记录仅向创建者与管理员显示。");
        if (entries.cards().isEmpty())
            lines.add(history ? "暂无符合筛选条件的历史设施。" : "暂无符合条件的设施，可调整筛选或新增一处。");
        var buttons = new ArrayList<ActionButton>();
        for (var e : entries.cards()) {
            String status = e.archived() == 2 ? "封存" : e.archived() == 1 ? "归档" : e.access();
            String title = DialogStyle.cut(e.name(), Math.min(8, 11 - status.length()));
            var caption =
                    Component.literal(title)
                            .withColor(DialogStyle.TEXT)
                            .append(
                                    Component.literal(" · " + status)
                                            .withColor(
                                                    e.archived() == 0 && e.access().equals("开放")
                                                            ? DialogStyle.GREEN
                                                            : DialogStyle.GOLD));
            var common =
                    new CommonButtonData(
                            caption,
                            Optional.of(
                                    Component.literal(
                                            "#"
                                                    + e.id()
                                                    + "  "
                                                    + e.name()
                                                    + " · "
                                                    + e.type()
                                                    + "\n"
                                                    + location(e.point()))),
                            DialogStyle.HALF);
            buttons.add(
                    new ActionButton(
                            common,
                            Optional.of(
                                    new StaticAction(
                                            new ClickEvent.RunCommand(
                                                    "/facility view " + e.id())))));
        }
        if (page > 1) buttons.add(button("上一页", "page " + (page - 1)));
        if (entries.next()) buttons.add(button("下一页", "page " + (page + 1)));
        buttons.add(button("筛选设施", "filter"));
        if (!history) {
            buttons.add(button("物资导航", "lookup"));
            buttons.add(button("设施公告栏", "board"));
            buttons.add(button("我的待办", "todo"));
            buttons.add(button("新增设施", "new"));
            buttons.add(button("设施历史", "history"));
        }
        if (!history && !filter.equals(Query.ALL)) buttons.add(button("清除筛选", ""));
        return page(
                history ? "设施历史" : "设施管理",
                lines,
                List.of(),
                buttons,
                history
                        ? button("返回设施目录", "")
                        : new ActionButton(
                                DialogStyle.action("返回社区"),
                                Optional.of(
                                        new StaticAction(
                                                new ClickEvent.RunCommand(
                                                        "/contribution ui community")))),
                2);
    }

    static Dialog filter(Query q, int page) {
        var back = directory(page);
        return page(
                "筛选设施",
                List.of("名称、建设者、设计者支持部分匹配。服务器填写服号，留空查整个群组。"),
                List.of(
                        textInput("word", "关键词", q.keyword(), 40),
                        textInput("server", "服务器", q.server(), 64),
                        choiceInput("kind", "设施类型", TYPES, q.type(), true),
                        choiceInput("visit", "参观状态", ACCESS, q.access(), true),
                        choiceInput("scope", "范围", SCOPES, q.scope(), false)),
                List.of(
                        submit("应用筛选", "find filter|$(word)|$(server)|$(kind)|$(visit)|$(scope)|."),
                        button("清除筛选", ""),
                        back),
                back,
                2);
    }

    private static List<String> describe(Details d, String creator, String others) {
        var lines = new ArrayList<String>();
        lines.add(d.name() + " · " + d.type() + " · " + d.access());
        lines.add(location(d.point()));
        lines.add("落成 " + date(d.completion()) + "（北京时间）");
        lines.add("建设者　" + show(d.builders()));
        lines.add("设计者　" + show(d.designers()));
        lines.add("编辑人　" + credits(creator, others));
        if (!d.introduction().isEmpty()) lines.add("介绍　" + d.introduction());
        if (!d.instructions().isEmpty()) lines.add("须知　" + d.instructions());
        return lines;
    }

    static Dialog detail(Landmark item, Player actor, int page) {
        var lines = describe(item.data(), item.creator(), item.editors());
        if (item.archived() > 0) lines.addFirst(item.archived() == 2 ? "管理员已封存" : "已归档");
        lines.add("由 " + item.creator() + " 登记于 " + date(item.created()));
        lines.add(
                "第 "
                        + item.revision()
                        + " 版 · "
                        + item.lastEditor()
                        + " 更新于 "
                        + date(item.updated()));
        var controls = new ArrayList<ActionButton>();

        boolean archived = item.archived() != 0;
        controls.add(button(archived ? "手册存档" : "使用手册", "manual " + item.id()));
        controls.add(button("手写记录", "notes " + item.id()));
        controls.add(button("监控历史", "monitor " + item.id()));
        controls.add(button(archived ? "维修记录" : "报修与维修", "repairs " + item.id()));
        if (archived) lines.add("历史资料只供查阅，已暂停监控和维修待办。");
        else if (item.edit(actor)) controls.add(button("编辑设施", "edit " + item.id()));
        if (item.canArchive(actor)) {
            if (item.archived() == 0) controls.add(button("归档设施", "archive " + item.id()));
            else controls.add(button("还原设施", "restore " + item.id()));
            if (actor.admin() && item.archived() != 2)
                controls.add(button("管理员封存", "seal " + item.id()));
            controls.add(button("删除设施", "delete " + item.id()));
        }
        var back = directory(page);
        return page("设施 #" + item.id(), lines, List.of(), controls, back, 2);
    }

    static Dialog message(String text, long id, int page) {
        var back = directory(page);
        var buttons = new ArrayList<ActionButton>();
        if (id > 0) buttons.add(button("查看设施", "view " + id));
        else buttons.add(button("筛选设施", "filter"));
        return page("设施管理", List.of(text), List.of(), buttons, back, 2);
    }

    static Dialog form(LandmarkDraft d, UUID token, int page, String error) {
        var lines = new ArrayList<String>();
        if (error != null) lines.add(error);
        String title = (d.id == 0 ? "新增设施" : "设施 #" + d.id) + " · ";
        String prefix = "form " + token + " ";
        ActionButton discard = d.id == 0 ? directory(page) : button("放弃修改", "view " + d.id);
        ActionButton back = button("上一步", prefix + "back");
        return switch (d.step) {
            case BASICS -> {
                lines.add(d.point.realm() + " · 坐标将公开，可修改下方预填位置。");
                lines.add("位置有变可点“取当前位置”。");
                var fields =
                        List.of(
                                textInput("name", "设施名称", d.name, 40),
                                choiceInput("kind", "设施类型", TYPES, d.type, false),
                                choiceInput("visit", "参观状态", ACCESS, d.access, false),
                                textInput("x", "X", Integer.toString(d.point.x()), 9),
                                textInput("y", "Y", Integer.toString(d.point.y()), 5),
                                textInput("z", "Z", Integer.toString(d.point.z()), 9),
                                textInput("when", "落成时间 · 北京时间", date(d.completion), 16));
                String vars = "|$(name)|$(kind)|$(visit)|$(x)|$(y)|$(z)|$(when)|.";
                yield page(
                        title + "位置与类型",
                        lines,
                        fields,
                        List.of(
                                submit("继续填写", prefix + "base" + vars),
                                submit("取当前位置", prefix + "here" + vars),
                                discard),
                        discard,
                        2);
            }
            case NOTES -> {
                lines.add("可填写到达方式、开关位置、启停顺序与安全提示。请勿输入半角竖线。");
                yield page(
                        title + "介绍与须知",
                        lines,
                        List.of(
                                textInput("intro", "设施介绍", d.intro, 90),
                                textInput("rules", "使用须知", d.rules, 90)),
                        List.of(
                                submit(
                                        d.manage ? "继续署名" : "核对内容",
                                        prefix + "notes|$(intro)|$(rules)|."),
                                back,
                                discard),
                        back,
                        2);
            }
            case CREDITS -> {
                lines.add("创建者 " + d.creator + " 始终可编辑。多人用逗号分隔，留空表示未填写。");
                lines.add("共同编辑人填写已注册的游戏名，最多 4 人。只有创建者与管理员能更改编辑权限和署名。");
                yield page(
                        title + "参与人员",
                        lines,
                        List.of(
                                textInput("builders", "建设者", d.builders, 64),
                                textInput("designers", "设计者", d.designers, 64),
                                textInput("editors", "共同编辑人", d.editors, 80)),
                        List.of(
                                submit(
                                        "核对内容",
                                        prefix + "credits|$(builders)|$(designers)|$(editors)|."),
                                back,
                                discard),
                        back,
                        2);
            }

            case REVIEW, ARCHIVE, DELETE, SEAL -> {
                boolean review = d.step == LandmarkDraft.Step.REVIEW;
                lines.addAll(describe(d.details(), d.creator, d.editors));
                String action =
                        switch (d.step) {
                            case ARCHIVE -> d.restore ? "确认还原" : "确认归档";
                            case DELETE -> "永久删除 #" + d.id;
                            case SEAL -> "确认封存";
                            default -> d.id == 0 ? "确认发布" : "保存修改";
                        };
                switch (d.step) {
                    case ARCHIVE ->
                            lines.add(
                                    d.restore
                                            ? "还原后设施回到公开目录，原有监控范围将重新生效。"
                                            : "记录将移至所有人可查阅的设施历史。归档期间停止监控，其他设施功能也会暂停。");
                    case SEAL -> lines.add("封存后仅管理员和创建者能查看，仅管理员可还原或删除。");
                    case DELETE -> {
                        lines.add("永久删除本条及手册、记录、监控和维修等附属数据，无法撤销。大事记将解除关联，保留正文、署名和纪念票。");
                        lines.add("如果只是设施被迭代，请改用归档。不会拆除世界中的任何方块。");
                    }
                    default -> lines.add("确认后，整个群组服都能看到坐标、署名和说明。");
                }
                var controls = new ArrayList<ActionButton>();
                if (!review) discard = button("取消", "view " + d.id);
                boolean deleting = d.step == LandmarkDraft.Step.DELETE;
                if (deleting) controls.add(discard);
                controls.add(button(action, "confirm " + token));
                if (review) controls.add(discard);
                var exit = deleting ? directory(page) : review ? back : discard;
                yield page(title + "核对", lines, List.of(), controls, exit, 2);
            }
        };
    }
}
