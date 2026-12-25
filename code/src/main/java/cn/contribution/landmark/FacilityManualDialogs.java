package cn.contribution.landmark;

import static cn.contribution.landmark.FacilityManual.*;
import static cn.contribution.landmark.Landmark.*;
import static cn.contribution.landmark.LandmarkDialogs.*;

import cn.contribution.ui.DialogStyle;

import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.*;
import net.minecraft.server.dialog.action.StaticAction;

import java.util.*;

final class FacilityManualDialogs {
    private FacilityManualDialogs() {}

    private static ActionButton home(Landmark item) {
        return button("设施详情", "view " + item.id());
    }

    private static ActionButton book(long id) {
        return button("使用手册", "manual " + id);
    }

    private static ActionButton log(long id) {
        return button("手写记录", "notes " + id);
    }

    private static String heading(Landmark item) {
        return "#"
                + item.id()
                + "  "
                + item.data().name()
                + " · "
                + (item.archived() > 0 ? "历史存档" : item.data().access());
    }

    static Dialog read(FacilityManual manual, Player viewer) {
        var item = manual.item();
        var lines = new ArrayList<String>();
        lines.add(heading(item));
        lines.add(item.data().point().realm() + " · 设施位置 " + item.data().point().position());
        if (!item.data().instructions().isEmpty()) lines.add("设施须知　" + item.data().instructions());
        var actions = new ArrayList<ActionButton>();
        boolean filled = false;
        for (Chapter ch : Chapter.values()) {
            var body = new StringJoiner("\n");
            for (Field f : ch.fields) {
                var value = manual.value(f);
                if (!value.isEmpty()) body.add(f.label() + "　" + value);
            }
            if (body.length() > 0) {
                filled = true;
                if (ch == Chapter.PLACES && manual.moved())
                    lines.add("设施已迁移，以下为旧点位（" + manual.placesRealm() + "），核对前暂停复制。");
                lines.add("〔" + ch.label + "〕");
                lines.add(body.toString());
            }
            if (item.edit(viewer))
                actions.add(button("编辑" + ch.label, "manual " + item.id() + " " + ch.key()));
        }
        if (!filled) lines.add("暂无详细说明，创建者和共同编辑人可以分节填写使用手册。");
        if (manual.revision() > 0)
            lines.add(
                    "第 "
                            + manual.revision()
                            + " 版 · "
                            + manual.editor()
                            + " 更新于 "
                            + date(manual.updated()));
        long checked = Long.parseLong(manual.fields().getOrDefault("checked_at", "0"));
        if (checked > 0 && !manual.moved()) lines.add("物资核实于 " + date(checked) + " · 库存以现场为准");
        if (!manual.moved()) {
            for (String key : List.of("pickup", "waiting", "entrance")) {
                String pos = manual.fields().getOrDefault(key, "");
                if (!pos.isBlank())
                    actions.add(
                            new ActionButton(
                                    DialogStyle.action(
                                            "复制"
                                                    + switch (key) {
                                                        case "pickup" -> "取货点";
                                                        case "waiting" -> "挂机点";
                                                        default -> "入口";
                                                    }),
                                    Optional.of(
                                            new StaticAction(
                                                    new ClickEvent.CopyToClipboard(pos)))));
            }
        }
        if (item.archived() == 0) actions.add(button("维修记录", "repairs " + item.id()));
        actions.add(log(item.id()));
        actions.add(button("物资导航", "lookup"));
        return page("使用手册", lines, List.of(), actions, home(item), 2);
    }

    static Dialog edit(
            FacilityManual manual,
            Chapter ch,
            List<String> values,
            UUID token,
            boolean nearby,
            String error) {
        var item = manual.item();
        var lines = new ArrayList<String>();
        lines.add(heading(item));
        if (error != null) lines.add(error);
        lines.add(ch.hint);
        if (ch == Chapter.PLACES) {
            if (manual.moved()) lines.add("旧点位属于 " + manual.placesRealm() + "。请核对各项，仍有效可原样保存。");
            lines.add("本页坐标将保存到 " + item.data().point().realm());
            if (!nearby) lines.add("回到同一服务器和维度可直接取当前位置。");
        }
        lines.add("留空即清除该项，保存后全服可见。");
        var fields = new ArrayList<Input>();
        StringBuilder args = new StringBuilder();
        for (int i = 0; i < ch.fields.size(); i++) {
            var f = ch.fields.get(i);
            fields.add(textInput("f" + i, f.label(), values.get(i), f.length()));
            args.append("|$(f").append(i).append(")");
        }
        args.append("|.");
        var actions = new ArrayList<ActionButton>();
        String prefix = "mform " + token + " ";
        actions.add(
                submit(
                        ch == Chapter.PLACES && manual.moved() ? "确认点位并保存" : "保存本节",
                        prefix + "save" + args));
        var back = book(item.id());
        actions.add(back);
        if (ch == Chapter.GOODS || ch == Chapter.STORAGE)
            actions.add(
                    submit(ch == Chapter.GOODS ? "主手添入主产物" : "主手添入仓储", prefix + "held0" + args));
        if (ch == Chapter.GOODS) actions.add(submit("主手添入副产物", prefix + "held1" + args));
        if (ch == Chapter.STORAGE && !manual.moved())
            actions.add(submit("保存并确认已核实", prefix + "verify" + args));
        if (ch == Chapter.PLACES && nearby)
            for (int i = 0; i < ch.fields.size(); i++)
                actions.add(submit("当前位置作" + ch.fields.get(i).label(), prefix + "here" + i + args));
        return page("编辑手册 · " + ch.label, lines, fields, actions, back, 2);
    }

    static Dialog search(String keyword) {
        var back = button("返回目录", "");
        return page(
                "物资导航",
                List.of("输入名称优先查完整词条，也会列出相关结果。主手或完整物品 ID 只查精确匹配。", "物品名称与效率由编辑人登记，不显示实时库存。"),
                List.of(textInput("item", "物资", keyword, 40)),
                List.of(submit("查找设施", "lookup $(item)"), button("主手物品", "held"), back),
                back,
                2);
    }

    static Dialog results(Matches found, int number) {
        var lines = new ArrayList<String>();
        lines.add("第 " + number + " 页 · " + found.keyword() + " · 点击打开使用手册");
        boolean exact = MaterialNavigation.exactLookup(found.keyword());
        if (exact) lines.add("精确查找 · 只显示登记了该物品的设施。");
        if (found.entries().isEmpty()) lines.add("暂无匹配的设施。可修改搜索，使用部分名称查找。");
        var actions = new ArrayList<ActionButton>();
        for (var hit : found.entries()) {
            var caption =
                    Component.literal("#" + hit.id() + "  ")
                            .withColor(DialogStyle.JADE)
                            .append(
                                    Component.literal(shortName(hit.name()))
                                            .withColor(DialogStyle.TEXT))
                            .append(
                                    Component.literal(" · " + hit.match() + " · " + hit.status())
                                            .withColor(
                                                    hit.status().equals("开放")
                                                            ? DialogStyle.GREEN
                                                            : DialogStyle.GOLD));
            String tooltip =
                    hit.name()
                            + " · "
                            + hit.summary()
                            + (hit.stored().isEmpty() ? "" : "\n仓储　" + hit.stored())
                            + "\n主要产物　"
                            + hit.products()
                            + (hit.byproducts().isEmpty() ? "" : "\n副产物　" + hit.byproducts())
                            + (hit.rate().isEmpty() ? "" : "\n参考效率　" + hit.rate());
            var common =
                    new CommonButtonData(
                            caption, Optional.of(Component.literal(tooltip)), DialogStyle.WIDTH);
            actions.add(
                    new ActionButton(
                            common,
                            Optional.of(
                                    new StaticAction(
                                            new ClickEvent.RunCommand(
                                                    "/facility manual " + hit.id())))));
        }
        if (number > 1) actions.add(button("上一页", "matches " + (number - 1)));
        if (found.more()) actions.add(button("下一页", "matches " + (number + 1)));
        var back = button("返回目录", "");
        if (exact && found.keyword().startsWith("minecraft:"))
            actions.add(button("查相关物资", "lookup " + found.keyword().substring(10)));
        actions.add(button("修改搜索", "lookup"));
        actions.add(back);
        return page("物资导航 · 查找结果", lines, List.of(), actions, back, 1);
    }

    static Dialog notes(Notes page, Player viewer, int number) {
        var item = page.item();
        var lines = new ArrayList<String>();
        lines.add(heading(item));
        lines.add("第 " + number + " 页 · 北京时间 · 最新在前");
        if (page.entries().isEmpty()) lines.add("暂无手写记录。");
        var actions = new ArrayList<ActionButton>();
        if (item.archived() == 0) actions.add(button("写一条记录", "write " + item.id()));
        for (var note : page.entries()) {
            lines.add(
                    "#"
                            + note.id()
                            + "　"
                            + note.name()
                            + " · "
                            + date(note.posted())
                            + "\n"
                            + (note.message().isEmpty() ? "（正文已撤回）" : note.message()));
            if (note.removable(item, viewer))
                actions.add(button("撤回 #" + note.id(), "withdraw " + note.id()));
        }
        if (number > 1) actions.add(button("上一页", "notes " + item.id() + " " + (number - 1)));
        if (page.more()) actions.add(button("下一页", "notes " + item.id() + " " + (number + 1)));
        actions.add(book(item.id()));
        return page("手写记录", lines, List.of(), actions, home(item), 2);
    }

    static Dialog write(Landmark item, UUID token) {
        var back = log(item.id());
        return page(
                "写一条记录",
                List.of(
                        heading(item),
                        "可记录运行情况、调试心得或交接事项。自动署名，全服可见。",
                        "单行最多 " + NOTE_LENGTH + " 字，请勿输入竖线。每 30 秒可写一条。"),
                List.of(textInput("message", "内容", "", NOTE_LENGTH)),
                List.of(submit("公开记录", "mform " + token + " post|$(message)|.")),
                back,
                2);
    }

    static Dialog confirm(Landmark item, Note note, UUID token) {
        var back = log(item.id());
        return page(
                "撤回记录 #" + note.id(),
                List.of(
                        heading(item),
                        note.name() + " · " + date(note.posted()),
                        note.message(),
                        "确认后正文不可恢复，保留原作者和时间。"),
                List.of(),
                List.of(button("确认撤回", "mform " + token + " remove")),
                back,
                2);
    }

    static Dialog receipt(Receipt receipt, boolean notes) {
        var back = button("返回目录", "");
        var next = notes ? log(receipt.id()) : book(receipt.id());
        return page("设施管理", List.of(receipt.message()), List.of(), List.of(next), back, 1);
    }

    static Dialog unavailable(String reason) {
        var back = button("返回目录", "");
        return page("设施管理", List.of(reason), List.of(), List.of(button("物资导航", "lookup")), back, 1);
    }
}
