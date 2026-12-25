package cn.contribution.mail;

import static cn.contribution.mail.MailService.*;

import cn.contribution.ui.DialogLinks;
import cn.contribution.ui.DialogStyle;

import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;

import net.minecraft.network.chat.*;
import net.minecraft.server.dialog.*;
import net.minecraft.server.dialog.action.*;
import net.minecraft.server.dialog.body.*;
import net.minecraft.server.dialog.input.TextInput;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

final class MailDialogs {
    private static final int WIDTH = DialogStyle.WIDTH;
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withZone(ZoneOffset.ofHours(8));

    private MailDialogs() {}

    private static ActionButton link(String name, String command) {
        return new ActionButton(
                DialogStyle.action(name),
                Optional.of(new StaticAction(new ClickEvent.RunCommand("/" + command))));
    }

    private static Dialog dialog(
            String title,
            List<DialogBody> body,
            List<Input> inputs,
            List<ActionButton> actions,
            String back,
            int columns) {
        var label =
                !inputs.isEmpty()
                        ? "取消"
                        : back.equals("contribution ui community")
                                ? "返回社区"
                                : back.equals("mail") ? "返回收件箱" : "返回信箱";
        return DialogStyle.page("mail", title, body, inputs, actions, link(label, back), columns);
    }

    private static String address(Letter l) {
        return l.mine() ? "寄给 " + l.to() : l.from();
    }

    static Dialog list(Page page, String tab, int number, boolean admin) {
        var body = new ArrayList<DialogBody>();
        if (page.rows().isEmpty())
            body.add(
                    DialogStyle.line(
                            tab.equals("inbox") ? "暂无来信。你可以给离线玩家写信，也可以切换信箱查看发件记录。" : "这个信箱暂无邮件。",
                            DialogStyle.MUTED));
        else
            body.add(
                    DialogStyle.line(
                            "本页 "
                                    + page.rows().size()
                                    + " 封  ·  ◆ 未读 "
                                    + page.rows().stream().filter(Letter::unread).count()
                                    + "  ·  ◇ 已读  ·  北京时间",
                            DialogStyle.MUTED));
        var actions = new ArrayList<ActionButton>();
        for (var l : page.rows()) {
            String date = DATE.format(Instant.ofEpochSecond(l.timestamp()));
            var label =
                    Component.literal(l.unread() ? "◆ " : "◇ ")
                            .withColor(l.unread() ? DialogStyle.GOLD : DialogStyle.MUTED)
                            .append(
                                    Component.literal(DialogStyle.cut(address(l), 9) + "  ")
                                            .withColor(DialogStyle.JADE))
                            .append(
                                    Component.literal(DialogStyle.cut(l.subject(), 14))
                                            .withColor(DialogStyle.TEXT));
            var info =
                    Component.literal(
                            date
                                    + "  ·  "
                                    + address(l)
                                    + "\n"
                                    + l.subject()
                                    + "\n"
                                    + DialogStyle.cut(l.body(), 64));
            actions.add(
                    new ActionButton(
                            new CommonButtonData(label, Optional.of(info), WIDTH),
                            Optional.of(
                                    new StaticAction(
                                            new ClickEvent.RunCommand(
                                                    "/mail view "
                                                            + l.id()
                                                            + " "
                                                            + tab
                                                            + " "
                                                            + number)))));
        }
        if (number > 1) actions.add(link("上一页", "mail " + tab + " " + (number - 1)));
        if (page.more()) actions.add(link("下一页", "mail " + tab + " " + (number + 1)));
        actions.add(link("写信", "mail write"));
        actions.add(link("切换信箱与设置", "mail folders"));
        if (tab.equals("inbox") || tab.equals("unread")) {
            if (page.newest() > 0) actions.add(link("全部标为已读", "mail readall " + page.newest()));
            if (admin) actions.add(link("管理员 · 发全服信", "mail admin new"));
        }
        return dialog(
                TABS.get(tab) + " · 第 " + number + " 页",
                body,
                List.of(),
                actions,
                tab.equals("inbox") ? "contribution ui community" : "mail",
                1);
    }

    static Dialog folders(boolean accepts, boolean admin) {
        var actions = new ArrayList<ActionButton>();
        TABS.forEach((k, v) -> actions.add(link(v, "mail " + k)));
        actions.add(link("写信", "mail write"));
        actions.add(
                link(accepts ? "拒收玩家来信" : "接收玩家来信", "mail accept " + (!accepts ? "on" : "off")));
        if (admin) actions.add(link("发全服信", "mail admin new"));
        return dialog(
                "服务器邮局",
                List.of(
                        DialogStyle.line("玩家来信  ·  " + (accepts ? "接收中" : "已关闭"), DialogStyle.JADE),
                        DialogStyle.line("拒收来信不会影响系统通知和管理员信件。归档只改变自己的信箱。", DialogStyle.MUTED)),
                List.of(),
                actions,
                "mail",
                2);
    }

    static Dialog detail(Letter l, String tab, int number) {
        if (l == null) return note("找不到这封信", "mail");
        var body =
                List.<DialogBody>of(
                        DialogStyle.line(l.subject(), DialogStyle.GOLD),
                        DialogStyle.line(
                                address(l)
                                        + "  ·  "
                                        + DATE.format(Instant.ofEpochSecond(l.timestamp())),
                                DialogStyle.JADE),
                        DialogStyle.line(l.body(), DialogStyle.TEXT));
        var actions = new ArrayList<ActionButton>();
        if (!l.destination().isEmpty() && PostOffice.destination(l.destination()))
            actions.add(link("查看相关内容", l.destination()));
        if (l.kind().equals("letter") && !l.mine()) actions.add(link("回信", "mail reply " + l.id()));
        actions.add(
                link(
                        l.filed() ? "恢复到原信箱" : "归档",
                        "mail " + (l.filed() ? "restore " : "file ") + l.id()));
        return DialogLinks.origin(
                "mail view " + l.id() + " " + tab + " " + number,
                dialog(
                        PostOffice.labels.getOrDefault(l.kind(), "邮件") + " · #" + l.id(),
                        body,
                        List.of(),
                        actions,
                        "mail " + tab + " " + number,
                        2));
    }

    private static Input field(String key, String title, String initial, int max) {
        return new Input(
                key,
                new TextInput(
                        WIDTH,
                        Component.literal(title).withColor(DialogStyle.JADE),
                        true,
                        initial,
                        max,
                        Optional.empty()));
    }

    static Dialog write(
            UUID token, boolean broadcast, String name, String title, String text, String error) {
        var inputs = new ArrayList<Input>();
        if (!broadcast) inputs.add(field("who", "收件人 · 完整游戏名", name, 16));
        inputs.add(field("subject", "主题 · 最多 32 字", title, 32));
        inputs.add(field("body", "正文 · 最多 140 字", text, 140));
        var fields = (broadcast ? "-" : "$(who)") + "|$(subject)|$(body)|.";
        var template =
                ParsedTemplate.CODEC
                        .parse(
                                JsonOps.INSTANCE,
                                new JsonPrimitive("mail prepare " + token + " " + fields))
                        .getOrThrow();
        var body = new ArrayList<DialogBody>();
        if (!error.isBlank()) body.add(DialogStyle.line(error, DialogStyle.RED));
        body.add(
                DialogStyle.line(
                        broadcast ? "以管理员身份向全服发信，信件将显示署名。" : "可寄给离线玩家。每 20 秒可寄一封纯文字信件。",
                        DialogStyle.MUTED));
        body.add(DialogStyle.line("请勿输入竖线 | 。核对后再发送。", DialogStyle.MUTED));
        return dialog(
                broadcast ? "全服信 · 管理员" : "写信",
                body,
                inputs,
                List.of(
                        new ActionButton(
                                DialogStyle.action("核对信件", WIDTH),
                                Optional.of(new CommandTemplate(template)))),
                "mail",
                1);
    }

    static Dialog review(Draft draft, String error) {
        var body = new ArrayList<DialogBody>();
        if (!error.isBlank()) body.add(DialogStyle.line(error, DialogStyle.RED));
        body.add(
                DialogStyle.line(
                        draft.broadcast() ? "收件人 · 全服玩家" : "收件人 · " + draft.target().name(),
                        DialogStyle.JADE));
        body.add(DialogStyle.line(draft.subject(), DialogStyle.GOLD));
        body.add(DialogStyle.line(draft.body(), DialogStyle.TEXT));
        body.add(DialogStyle.line("寄出后无法撤回，其他人无法代替你确认。", DialogStyle.MUTED));
        return dialog(
                "确认寄出",
                body,
                List.of(),
                List.of(
                        link(
                                draft.broadcast() ? "确认发至全服" : "确认寄出",
                                "mail confirm " + draft.token()),
                        link("继续编辑", "mail revise " + draft.token())),
                "mail",
                2);
    }

    static Dialog note(String message, String back) {
        return dialog(
                "服务器邮局",
                List.of(DialogStyle.line(message, DialogStyle.TEXT)),
                List.of(),
                List.of(
                        back.equals("mail")
                                ? link("信箱设置", "mail folders")
                                : link(
                                        back.equals("mail sent")
                                                ? "查看已寄出"
                                                : back.equals("mail folders") ? "信箱设置" : "返回信箱",
                                        back)),
                "mail",
                1);
    }
}
