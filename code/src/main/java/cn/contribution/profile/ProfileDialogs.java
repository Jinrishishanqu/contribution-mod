package cn.contribution.profile;

import cn.contribution.profile.ProfileService.Page;
import cn.contribution.profile.ProfileService.Post;
import cn.contribution.profile.ProfileService.Result;
import cn.contribution.reward.DeliveryService;
import cn.contribution.ui.DialogLinks;
import cn.contribution.ui.DialogStyle;

import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.Input;
import net.minecraft.server.dialog.MultiActionDialog;
import net.minecraft.server.dialog.action.CommandTemplate;
import net.minecraft.server.dialog.action.ParsedTemplate;
import net.minecraft.server.dialog.action.StaticAction;
import net.minecraft.server.dialog.body.DialogBody;
import net.minecraft.server.dialog.body.ItemBody;
import net.minecraft.server.dialog.body.PlainMessage;
import net.minecraft.server.dialog.input.TextInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

final class ProfileDialogs {
    private ProfileDialogs() {}

    private static final int WIDTH = DialogStyle.WIDTH;
    private static final int GROUP_SIZE = 6;
    private static final String COMMUNITY = "contribution ui community";
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneOffset.ofHours(8));

    private static ActionButton link(String label, String cmd) {
        return new ActionButton(
                DialogStyle.action(label),
                Optional.of(new StaticAction(new ClickEvent.RunCommand("/" + cmd))));
    }

    private static String visit(String name) {
        return "profile view " + name;
    }

    private static MultiActionDialog page(
            String title, List<DialogBody> body, List<ActionButton> buttons, String back) {
        return dialog(title, body, List.of(), buttons, back);
    }

    private static MultiActionDialog dialog(
            String title,
            List<DialogBody> body,
            List<Input> fields,
            List<ActionButton> buttons,
            String back) {
        String target = back == null ? COMMUNITY : back;
        var label =
                !fields.isEmpty()
                        ? "取消"
                        : target.equals(COMMUNITY)
                                ? "返回社区"
                                : target.startsWith("profile album ") ? "返回图鉴" : "返回主页";
        return DialogStyle.page("profile", title, body, fields, buttons, link(label, target), 2);
    }

    static MultiActionDialog form(
            String title,
            String note,
            String label,
            String initial,
            int length,
            String submit,
            String command,
            String back) {
        var field =
                new Input(
                        "value",
                        new TextInput(
                                WIDTH,
                                Component.literal(label).withColor(DialogStyle.JADE),
                                true,
                                initial,
                                length,
                                Optional.empty()));
        var template =
                ParsedTemplate.CODEC
                        .parse(JsonOps.INSTANCE, new JsonPrimitive(command + " $(value)"))
                        .getOrThrow();
        var button =
                new ActionButton(
                        DialogStyle.action(submit), Optional.of(new CommandTemplate(template)));
        return dialog(
                title, List.of(DialogStyle.body(note)), List.of(field), List.of(button), back);
    }

    static MultiActionDialog find() {
        return form(
                "访问玩家",
                "输入已有贡献值账户的完整玩家名，可查看离线玩家。",
                "玩家名",
                "",
                16,
                "访问主页",
                "profile view",
                "profile");
    }

    static MultiActionDialog write(Page p) {
        if (p == null || p.self() || !p.accepting()) return note("该主页当前不接受你的留言。");
        String name = p.owner().name();
        return form(
                "给 " + name + " 留言",
                "留言将公开显示你的名字和正文。每 30 秒可发一条，所有子服共用冷却。",
                "公开留言",
                "",
                ProfileService.MESSAGE_LENGTH,
                "发布留言",
                "profile post " + name,
                visit(name));
    }

    static MultiActionDialog sign(Page p) {
        if (p == null || !p.self()) return note("无法编辑此主页。");
        return form(
                "编辑签名",
                "签名对所有访客可见。请勿填写私人信息。",
                "个人签名",
                p.tagline(),
                ProfileService.TAGLINE_LENGTH,
                "保存签名",
                "profile sign",
                "profile");
    }

    static MultiActionDialog settings(Page p) {
        if (p == null || !p.self()) return note("无法编辑此主页。");
        var actions = new ArrayList<ActionButton>();
        actions.add(link("编辑签名", "profile edit"));
        if (!p.tagline().isBlank()) actions.add(link("清除签名", "profile clear"));
        actions.add(
                link(
                        p.shared() ? "设为私密" : "公开图鉴",
                        "profile settings album " + (p.shared() ? "off" : "on")));
        actions.add(
                link(
                        p.accepting() ? "关闭新留言" : "允许留言",
                        "profile settings comments " + (p.accepting() ? "off" : "on")));
        actions.add(link("我的称号", "honor"));
        actions.add(link("我的展柜", "shop showcase"));

        return page(
                "主页设置",
                List.of(
                        DialogStyle.line(
                                "收藏图鉴  ·  " + (p.shared() ? "公开" : "仅自己"), DialogStyle.GOLD),
                        DialogStyle.body(
                                "公开后他人可查看全部已解锁外观、可用称号、挑战纪念章、股东纪念册和活动纪念票。具体挖掘、放置和收入统计仍只在自己的主页显示。"),
                        DialogStyle.line(
                                "新留言  ·  " + (p.accepting() ? "允许" : "关闭"), DialogStyle.GOLD),
                        DialogStyle.body("关闭后已有留言仍可见，可以从留言板删除。")),
                actions,
                "profile");
    }

    private static PlainMessage postText(Post post) {
        return new PlainMessage(
                Component.literal(
                                "#"
                                        + post.number()
                                        + "  "
                                        + post.author().name()
                                        + "  ·  "
                                        + DATE.format(Instant.ofEpochSecond(post.timestamp())))
                        .withColor(DialogStyle.JADE)
                        .append(Component.literal("\n" + post.text()).withColor(DialogStyle.TEXT)),
                WIDTH);
    }

    static MultiActionDialog home(Page p) {
        if (p == null) return note("没有找到这名玩家的贡献值账户。");
        String name = p.owner().name();
        var r = p.ratings();
        var body = new ArrayList<DialogBody>();
        String title = p.title().isEmpty() ? "未佩戴称号" : "「" + p.title() + "」";
        body.add(
                DialogStyle.line(
                        title
                                + (p.display().isEmpty()
                                        ? ""
                                        : "  ·  " + String.join(" · ", p.display())),
                        DialogStyle.GOLD));
        if (p.shareholder() != null) {
            var badge = p.shareholder();
            var icon =
                    new net.minecraft.network.chat.contents.objects.AtlasSprite(
                            net.minecraft.resources.Identifier.withDefaultNamespace("items"),
                            net.minecraft.resources.Identifier.withDefaultNamespace(
                                    "item/" + badge.icon()));
            body.add(
                    new PlainMessage(
                            Component.object(icon, Component.empty())
                                    .append(
                                            Component.literal("  " + badge.name() + " · 长期股东")
                                                    .withColor(badge.color())),
                            WIDTH));
        }
        if (!p.tagline().isEmpty())
            body.add(DialogStyle.line("「" + p.tagline() + "」", DialogStyle.TEXT));
        if (p.self()) {
            var stats = p.stats();
            body.add(
                    DialogStyle.line(
                            "个人统计  ·  历史贡献 "
                                    + stats.income()
                                    + "  ·  专长 "
                                    + stats.specialty()
                                    + "\n放置 "
                                    + stats.placed()
                                    + "  ·  挖掘 "
                                    + stats.mined(),
                            DialogStyle.MUTED));
        }
        body.add(
                DialogStyle.line(
                        "赞 " + r.likes() + "    踩 " + r.dislikes() + "    问号 " + r.questions(),
                        DialogStyle.JADE));
        body.add(DialogStyle.line("最新留言" + (p.accepting() ? "" : "  ·  已关闭新留言"), DialogStyle.GOLD));
        if (p.posts().isEmpty()) body.add(DialogStyle.body("暂无留言。"));
        p.posts().stream().limit(2).forEach(post -> body.add(postText(post)));
        var actions = new ArrayList<ActionButton>();
        if (p.self() || p.shared()) actions.add(link("收藏图鉴", "profile album " + name));
        else body.add(DialogStyle.line("收藏图鉴仅本人可见。", DialogStyle.MUTED));
        actions.add(link("留言板", "profile posts " + name));
        actions.add(link(p.self() ? "我的月报" : "公开月报", "monthly list " + name));
        if (p.self()) actions.add(link("主页设置", "profile settings"));
        else {
            if (p.accepting()) actions.add(link("写留言", "profile write " + name));
            actions.add(link("寄一封信", "mail write " + name));
            vote(actions, p, "like", "点赞");
            vote(actions, p, "dislike", "点踩");
            vote(actions, p, "question", "点问号");
            actions.add(link("我的主页", "profile"));
        }
        actions.add(link("访问玩家", "profile find"));
        if (!p.self()) actions.add(link("服务器社区", COMMUNITY));
        return DialogLinks.origin(
                visit(name), page(name + " 的主页", body, actions, p.self() ? COMMUNITY : "profile"));
    }

    private static void vote(List<ActionButton> actions, Page p, String kind, String label) {
        boolean selected = kind.equals(p.ratings().mine());
        actions.add(
                link(
                        (selected ? "取消" : "") + label,
                        "profile react " + p.owner().name() + " " + (selected ? "off" : kind)));
    }

    static MultiActionDialog posts(Page p, UUID viewer, boolean admin) {
        if (p == null) return note("没有这个玩家的贡献值账户。");
        String name = p.owner().name();
        var body = new ArrayList<DialogBody>();
        var actions = new ArrayList<ActionButton>();
        if (p.posts().isEmpty()) body.add(DialogStyle.body("本页暂无留言。"));
        for (var post : p.posts()) {
            body.add(postText(post));
            if (p.self() || admin || viewer.equals(post.author().id()))
                actions.add(link("删除 #" + post.number(), "profile remove " + post.number()));
        }
        body.add(DialogStyle.line("时间为北京时间  ·  新留言在上方", DialogStyle.MUTED));
        String base = "profile posts " + name + " ";
        if (p.page() > 1) actions.add(link("上一页", base + (p.page() - 1)));
        if (p.more()) actions.add(link("下一页", base + (p.page() + 1)));
        if (p.accepting() && !p.self()) actions.add(link("写留言", "profile write " + name));
        if (p.self()) actions.add(link("主页设置", "profile settings"));
        else if (actions.isEmpty()) actions.add(link("我的主页", "profile"));
        return page(name + " 的留言板  ·  第 " + p.page() + " 页", body, actions, visit(name));
    }

    static MultiActionDialog remove(long id) {
        return page(
                "删除留言",
                List.of(DialogStyle.line("确认删除 #" + id + " 留言？删除后无法恢复。", DialogStyle.RED)),
                List.of(link("确认删除", "profile erase " + id), link("取消", "profile")),
                "profile");
    }

    static MultiActionDialog note(String message) {
        return page(
                "个人主页",
                List.of(DialogStyle.line(message, DialogStyle.RED)),
                List.of(link("我的主页", "profile"), link("访问玩家", "profile find")),
                null);
    }

    static MultiActionDialog result(Result result) {
        if (!result.ok() || result.target() == null) return note(result.message());
        String name = result.target();
        return page(
                "个人主页",
                List.of(DialogStyle.line(result.message(), DialogStyle.JADE)),
                List.of(link("留言板", "profile posts " + name)),
                visit(name));
    }

    static MultiActionDialog album(ProfileAlbum a, int requested) {
        if (a == null) return note("此玩家尚无账户或尚未公开收藏图鉴。");
        String name = a.owner().name();
        String route = "profile album " + name;
        var body = new ArrayList<DialogBody>();
        var actions = new ArrayList<ActionButton>();
        if (a.section().equals("all")) {
            long owned = a.entries().stream().filter(ProfileAlbum.Item::available).count();
            body.add(
                    DialogStyle.line(
                            "可用 " + owned + " / " + a.entries().size() + "  ·  含当前达标的称号",
                            DialogStyle.GOLD));
            body.add(DialogStyle.body("装备和展柜按永久解锁记录。商店称号只在称号中统计。实物、纪念票和纪念章不计入比例。"));
            for (var pair : ProfileAlbum.SECTIONS.entrySet()) {
                var group =
                        a.entries().stream()
                                .filter(i -> i.section().equals(pair.getKey()))
                                .toList();
                long count = group.stream().filter(ProfileAlbum.Item::available).count();
                actions.add(
                        link(
                                pair.getValue() + "  " + count + "/" + group.size(),
                                route + " " + pair.getKey()));
            }
            actions.add(link("已收集", route + " owned"));
            actions.add(link("未收集", route + " missing"));
            actions.add(link("挑战纪念章", route + " medals"));
            actions.add(link("活动纪念票", "chronicle tickets " + name));
            actions.add(link("股东纪念册", "stock album " + name));
            return DialogLinks.origin(route, page(name + " 的收藏图鉴", body, actions, visit(name)));
        }
        if (a.section().equals("medals")) {
            for (String line : a.medals()) body.add(DialogStyle.body(line));
            return DialogLinks.origin(
                    route + " medals 1",
                    page(name + " 的挑战纪念章", body, List.of(link("全服挑战", "task challenge")), route));
        }
        var items = a.visible();
        int pages = Math.max(1, Math.ceilDiv(items.size(), GROUP_SIZE));
        int page = Math.clamp(requested, 1, pages);
        int start = (page - 1) * GROUP_SIZE;
        String label =
                ProfileAlbum.SECTIONS.getOrDefault(
                        a.section(), a.section().equals("owned") ? "已收集" : "未收集");
        for (int i = start; i < Math.min(items.size(), start + GROUP_SIZE); i++)
            body.add(icon(items.get(i)));
        if (items.isEmpty()) body.add(DialogStyle.body("这个分类暂无条目。"));
        String here = route + " " + a.section() + " ";
        if (page > 1) actions.add(link("上一页", here + (page - 1)));
        if (page < pages) actions.add(link("下一页", here + (page + 1)));
        if (a.self())
            actions.add(
                    a.section().equals("titles")
                            ? link("选择称号", "honor list")
                            : link("前往商店", "shop"));

        actions.add(link("返回主页", visit(name)));
        return DialogLinks.origin(
                here + page,
                page(name + "  ·  " + label + "  " + page + " / " + pages, body, actions, route));
    }

    private static DialogBody icon(ProfileAlbum.Item item) {
        var e = item.display();
        var line =
                new PlainMessage(
                        Component.literal((item.available() ? "已获  " : "未获  ") + e.name())
                                .withColor(item.available() ? DialogStyle.JADE : DialogStyle.MUTED)
                                .append(
                                        Component.literal("  ·  " + item.hint())
                                                .withColor(DialogStyle.TEXT)),
                        245);
        var icon = DeliveryService.findItem(e.icon());
        if (icon == null) return line;
        var stack = new ItemStack(icon);
        if (e.skin())
            stack.set(
                    DataComponents.ITEM_MODEL,
                    Identifier.parse("contribution:wardrobe/" + e.key()));
        return new ItemBody(
                ItemStackTemplate.fromNonEmptyStack(stack),
                Optional.of(line),
                false,
                false,
                22,
                22);
    }
}
