package cn.contribution.ui;

import static cn.contribution.ui.CommunityDialogs.*;
import static cn.contribution.ui.ContributionDialogs.input;
import static cn.contribution.ui.ContributionDialogs.template;

import static com.mojang.brigadier.arguments.IntegerArgumentType.*;
import static com.mojang.brigadier.arguments.LongArgumentType.*;
import static com.mojang.brigadier.arguments.StringArgumentType.*;

import static net.minecraft.commands.Commands.*;

import cn.contribution.chronicle.ChronicleService;
import cn.contribution.chronicle.ChronicleService.Entry;
import cn.contribution.runtime.ContributionRuntime;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.*;
import net.minecraft.server.dialog.body.DialogBody;

import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.CompletableFuture;

public final class ChronicleDialogs {
    private ChronicleDialogs() {}

    static boolean admin(CommandSourceStack src) {
        return src.getPlayer() == null ? hasPermission(LEVEL_ADMINS).test(src) : adminUi(src);
    }

    private static ChronicleService service() {
        return ContributionRuntime.chronicle();
    }

    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        var root = literal("chronicle").executes(x -> open(x.getSource(), "all", 1, null));
        ChronicleHistory.attach(root);
        for (String key : List.of("all", "manual", "milestone", "challenge", "hidden")) {
            var branch =
                    literal(key)
                            .executes(x -> open(x.getSource(), key, 1, null))
                            .then(
                                    argument("page", integer(1, 100000))
                                            .executes(
                                                    x ->
                                                            open(
                                                                    x.getSource(),
                                                                    key,
                                                                    getInteger(x, "page"),
                                                                    null)));
            if (key.equals("hidden")) branch.requires(ChronicleDialogs::admin);
            root.then(branch);
        }
        root.then(
                literal("tickets")
                        .executes(x -> open(x.getSource(), "tickets", 1, null))
                        .then(
                                argument("player", word())
                                        .executes(
                                                x ->
                                                        open(
                                                                x.getSource(),
                                                                "tickets",
                                                                1,
                                                                getString(x, "player")))
                                        .then(
                                                argument("page", integer(1, 100000))
                                                        .executes(
                                                                x ->
                                                                        open(
                                                                                x.getSource(),
                                                                                "tickets",
                                                                                getInteger(
                                                                                        x, "page"),
                                                                                getString(
                                                                                        x,
                                                                                        "player"))))));
        root.then(
                literal("view")
                        .then(
                                argument("id", longArg(1))
                                        .executes(
                                                x ->
                                                        view(
                                                                x.getSource(),
                                                                getLong(x, "id"),
                                                                false))));
        var manage =
                literal("admin")
                        .requires(ChronicleDialogs::admin)
                        .then(
                                literal("new")
                                        .executes(
                                                x ->
                                                        runAdmin(
                                                                x.getSource(),
                                                                () ->
                                                                        CompletableFuture
                                                                                .completedFuture(
                                                                                        editor(
                                                                                                null)))))
                        .then(
                                literal("edit")
                                        .then(
                                                argument("id", longArg(1))
                                                        .executes(
                                                                x ->
                                                                        view(
                                                                                x.getSource(),
                                                                                getLong(x, "id"),
                                                                                true))))
                        .then(
                                literal("save")
                                        .then(
                                                argument("id", longArg(0))
                                                        .then(
                                                                argument("revision", integer(0))
                                                                        .then(
                                                                                argument(
                                                                                                "token",
                                                                                                word())
                                                                                        .then(
                                                                                                argument(
                                                                                                                "fields",
                                                                                                                greedyString())
                                                                                                        .executes(
                                                                                                                ChronicleDialogs
                                                                                                                        ::save))))));
        for (String key : List.of("hide", "restore"))
            manage.then(
                    literal(key)
                            .then(
                                    argument("id", longArg(1))
                                            .then(
                                                    argument("revision", integer(0))
                                                            .executes(
                                                                    x ->
                                                                            runAdmin(
                                                                                    x.getSource(),
                                                                                    () ->
                                                                                            service()
                                                                                                    .visibility(
                                                                                                            getLong(
                                                                                                                    x,
                                                                                                                    "id"),
                                                                                                            getInteger(
                                                                                                                    x,
                                                                                                                    "revision"),
                                                                                                            key
                                                                                                                    .equals(
                                                                                                                            "hide"))
                                                                                                    .thenApply(
                                                                                                            ChronicleDialogs
                                                                                                                    ::result))))));
        return root.then(manage);
    }

    private static int save(CommandContext<CommandSourceStack> x) {
        UUID token;
        try {
            token = UUID.fromString(getString(x, "token"));
        } catch (IllegalArgumentException e) {
            return fail(x.getSource(), "无效的发布编号");
        }
        return runAdmin(
                x.getSource(),
                () ->
                        service()
                                .save(
                                        x.getSource().getPlayer().getGameProfile().name(),
                                        getLong(x, "id"),
                                        getInteger(x, "revision"),
                                        token,
                                        getString(x, "fields"))
                                .thenApply(ChronicleDialogs::result));
    }

    private static Dialog result(ChronicleService.Result res) {
        return note(res.text(), res.id() > 0 ? "chronicle view " + res.id() : "chronicle");
    }

    private static int open(CommandSourceStack src, String key, int index, String name) {
        boolean elevated = admin(src);
        if (name != null && !name.matches("[A-Za-z0-9_]{1,16}")) return fail(src, "请填写完整玩家名");
        return run(
                src,
                elevated || key.equals("hidden"),
                () -> {
                    String who = name == null ? src.getPlayer().getGameProfile().name() : name;
                    return service()
                            .feed(src.getPlayer().getUUID(), key, index, name)
                            .thenApply(
                                    feed -> {
                                        if (!feed.error().isEmpty())
                                            return note(feed.error(), "chronicle");
                                        var actions = new ArrayList<ActionButton>();
                                        for (var e : feed.rows()) actions.add(entry(e));
                                        String base =
                                                "chronicle "
                                                        + key
                                                        + (key.equals("tickets") ? " " + who : "")
                                                        + " ";
                                        if (index > 1) actions.add(link("上一页", base + (index - 1)));
                                        if (feed.more())
                                            actions.add(link("下一页", base + (index + 1)));
                                        if (!key.equals("all"))
                                            actions.add(link("全部大事记", "chronicle"));
                                        actions.add(link("建设与活动", "chronicle manual"));
                                        actions.add(link("全服里程碑", "chronicle milestone"));
                                        actions.add(link("挑战回顾", "chronicle challenge"));
                                        actions.add(link("我的纪念票", "chronicle tickets"));
                                        actions.add(link("服务器时间轴", "chronicle timeline"));
                                        actions.add(link("荣誉殿堂", "chronicle hall"));
                                        if (elevated) {
                                            actions.add(link("补录大事", "chronicle admin new"));
                                            actions.add(link("已撤下", "chronicle hidden"));
                                        }

                                        String title =
                                                switch (key) {
                                                    case "tickets" -> who + " 的纪念票";
                                                    case "hidden" -> "已撤下";
                                                    case "manual" -> "建设与活动";
                                                    case "milestone" -> "全服里程碑";
                                                    case "challenge" -> "挑战回顾";
                                                    default -> "服务器大事记";
                                                };
                                        return DialogStyle.page(
                                                "chronicle",
                                                title + " · 第 " + index + " 页",
                                                List.of(
                                                        DialogStyle.line(
                                                                feed.rows().isEmpty()
                                                                        ? "这一页暂时没有记录。"
                                                                        : "按北京时间排列 · 悬停查看摘要，点击阅读故事",
                                                                DialogStyle.MUTED)),
                                                List.of(),
                                                actions,
                                                link("返回社区", "contribution ui community"),
                                                1);
                                    });
                });
    }

    private static ActionButton entry(Entry event) {
        String kind =
                event.hidden()
                        ? "已撤下"
                        : switch (event.category()) {
                            case "activity" -> "活动";
                            case "challenge" -> "挑战";
                            case "milestone" -> "里程碑";
                            default -> "手记";
                        };
        var label =
                Component.literal(event.date() + "  ")
                        .withColor(DialogStyle.JADE)
                        .append(
                                Component.literal(kind + "  ")
                                        .withColor(
                                                event.hidden()
                                                        ? DialogStyle.RED
                                                        : DialogStyle.GOLD))
                        .append(
                                Component.literal(DialogStyle.cut(event.title(), 15))
                                        .withColor(DialogStyle.TEXT));
        var hover = Component.literal(event.title() + "\n" + event.body());
        return StockDialogSession.command(
                new CommonButtonData(label, Optional.of(hover), DialogStyle.WIDTH),
                "chronicle view " + event.id());
    }

    private static int view(CommandSourceStack src, long id, boolean edit) {
        boolean elevated = admin(src);
        return run(
                src,
                elevated || edit,
                () ->
                        service()
                                .get(id, elevated)
                                .thenApply(
                                        entry -> {
                                            if (entry == null)
                                                return note("事件不存在或已撤下", "chronicle");
                                            if (edit && entry.category().equals("manual"))
                                                return editor(entry);
                                            return detail(entry, elevated);
                                        }));
    }

    static Dialog detail(Entry e, boolean elevated) {
        var lines = new ArrayList<DialogBody>();
        lines.add(DialogStyle.line(e.title(), DialogStyle.GOLD));
        lines.add(
                DialogStyle.line(
                        e.date() + " · " + e.author() + " 记录" + (e.hidden() ? " · 已撤下" : ""),
                        e.hidden() ? DialogStyle.RED : DialogStyle.JADE));
        lines.add(DialogStyle.line(e.body(), DialogStyle.TEXT));
        if (!e.guests().isEmpty())
            lines.add(DialogStyle.line("参与者 · " + String.join("、", e.guests()), DialogStyle.JADE));
        var actions = new ArrayList<ActionButton>();
        if (e.landmark() > 0) actions.add(link("查看关联设施", "facility view " + e.landmark()));
        if (e.category().equals("challenge")) actions.add(link("本周挑战", "task challenge"));
        if (e.category().equals("activity")) actions.add(link("活动历史", "event history"));
        if (elevated) {
            if (!e.hidden() && e.category().equals("manual"))
                actions.add(link("收录特别荣誉", "chronicle honor " + e.id()));
            if (e.category().equals("manual"))
                actions.add(link("编辑条目", "chronicle admin edit " + e.id()));
            actions.add(
                    link(
                            e.hidden() ? "恢复展示" : "撤下条目",
                            "chronicle admin "
                                    + (e.hidden() ? "restore" : "hide")
                                    + " "
                                    + e.id()
                                    + " "
                                    + e.revision()));
        }
        actions.add(link("我的纪念票", "chronicle tickets"));
        return DialogLinks.origin(
                "chronicle view " + e.id(),
                DialogStyle.page(
                        "chronicle",
                        "大事记 #" + e.id(),
                        lines,
                        List.of(),
                        actions,
                        link("返回大事记", "chronicle"),
                        2));
    }

    static Dialog editor(Entry e) {
        String command =
                "chronicle admin save "
                        + (e == null ? "0 0" : e.id() + " " + e.revision())
                        + " "
                        + UUID.randomUUID()
                        + " $(date)|$(headline)|$(guests)|$(landmark)|$(story)";
        return DialogStyle.page(
                "chronicle",
                e == null ? "补录大事" : "编辑大事",
                List.of(
                        DialogStyle.line("署名公开，每位参与者获得纪念票。变更名单会同步更新票根。", DialogStyle.TEXT),
                        DialogStyle.line("竖线用于分隔字段，请勿在内容中使用。", DialogStyle.MUTED)),
                List.of(
                        input(
                                "date",
                                "日期（北京时间）",
                                e == null
                                        ? LocalDate.now(ChronicleService.ZONE).toString()
                                        : e.date(),
                                10),
                        input("headline", "事件标题", e == null ? "" : e.title(), 30),
                        input(
                                "guests",
                                "玩家名，逗号分隔，最多 8 位。无则填 -",
                                e == null || e.guests().isEmpty()
                                        ? "-"
                                        : String.join(",", e.guests()),
                                60),
                        input(
                                "landmark",
                                "关联设施编号，0 表示无",
                                e == null ? "0" : Long.toString(e.landmark()),
                                16),
                        input("story", "写下当时的故事", e == null ? "" : e.body(), 96)),
                List.of(template("保存并更新纪念票", command)),
                link("取消", e == null ? "chronicle" : "chronicle view " + e.id()),
                1);
    }
}
