package cn.contribution.monthly;

import static cn.contribution.monthly.MonthlyService.*;

import static com.mojang.brigadier.arguments.IntegerArgumentType.*;
import static com.mojang.brigadier.arguments.StringArgumentType.*;

import static net.minecraft.commands.Commands.*;

import cn.contribution.runtime.ContributionRuntime;
import cn.contribution.ui.CommunityDialogs;
import cn.contribution.ui.DialogStyle;

import com.mojang.brigadier.CommandDispatcher;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.objects.AtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.dialog.action.StaticAction;
import net.minecraft.server.dialog.body.DialogBody;
import net.minecraft.server.dialog.body.PlainMessage;

import java.time.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** The same actions are consumed by the vanilla dialog and the optional client page renderer. */
public final class MonthlyCommands {
    private MonthlyCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = literal("monthly").executes(x -> view(x.getSource(), null, null, 1));
        root.then(
                literal("list")
                        .executes(x -> list(x.getSource(), null, 1))
                        .then(
                                argument("player", word())
                                        .executes(
                                                x -> list(x.getSource(), getString(x, "player"), 1))
                                        .then(
                                                argument("page", integer(1, 100000))
                                                        .executes(
                                                                x ->
                                                                        list(
                                                                                x.getSource(),
                                                                                getString(
                                                                                        x,
                                                                                        "player"),
                                                                                getInteger(
                                                                                        x,
                                                                                        "page"))))));
        root.then(
                literal("view")
                        .then(
                                argument("player", word())
                                        .then(
                                                argument("month", word())
                                                        .executes(
                                                                x ->
                                                                        view(
                                                                                x.getSource(),
                                                                                getString(
                                                                                        x,
                                                                                        "player"),
                                                                                getString(
                                                                                        x, "month"),
                                                                                1))
                                                        .then(
                                                                argument("page", integer(1, 3))
                                                                        .executes(
                                                                                x ->
                                                                                        view(
                                                                                                x
                                                                                                        .getSource(),
                                                                                                getString(
                                                                                                        x,
                                                                                                        "player"),
                                                                                                getString(
                                                                                                        x,
                                                                                                        "month"),
                                                                                                getInteger(
                                                                                                        x,
                                                                                                        "page")))))));
        root.then(
                literal("share")
                        .then(
                                argument("month", word())
                                        .then(
                                                argument("state", word())
                                                        .executes(
                                                                x ->
                                                                        change(
                                                                                x.getSource(),
                                                                                getString(
                                                                                        x, "month"),
                                                                                getString(
                                                                                        x, "state"),
                                                                                true)))));
        root.then(
                literal("cover")
                        .then(
                                argument("month", word())
                                        .then(
                                                argument("cover", word())
                                                        .executes(
                                                                x ->
                                                                        change(
                                                                                x.getSource(),
                                                                                getString(
                                                                                        x, "month"),
                                                                                getString(
                                                                                        x, "cover"),
                                                                                false)))));
        dispatcher.register(root);
    }

    private static int list(CommandSourceStack src, String player, int page) {
        return CommunityDialogs.run(
                src,
                () ->
                        ContributionRuntime.monthly()
                                .list(src.getPlayer().getUUID(), player, page)
                                .thenApply(index -> directory(index, page)));
    }

    private static YearMonth parse(String raw) {
        if (raw == null || !raw.matches("[0-9]{4}-[0-9]{2}")) return null;
        try {
            return YearMonth.parse(raw);
        } catch (DateTimeException bad) {
            return null;
        }
    }

    private static int view(CommandSourceStack src, String player, String input, int page) {
        YearMonth month = parse(input);
        return CommunityDialogs.run(
                src,
                () -> {
                    if (input != null && month == null)
                        return CompletableFuture.completedFuture(
                                message("月份请填写 YYYY-MM，例如 2026-01。", "monthly list"));
                    return ContributionRuntime.monthly()
                            .view(src.getPlayer().getUUID(), player, month)
                            .thenApply(report -> report(report, page));
                });
    }

    private static int change(CommandSourceStack src, String input, String option, boolean share) {
        return CommunityDialogs.run(
                src,
                () -> {
                    var id = src.getPlayer().getUUID();
                    var month = parse(input);
                    var service = ContributionRuntime.monthly();
                    if (month == null || !(share ? List.of("on", "off") : COVERS).contains(option))
                        return CompletableFuture.completedFuture(
                                message("请从个人月报选择有效月份和设置。", "monthly list"));
                    return service.preference(id, month, option)
                            .thenCompose(
                                    changed -> {
                                        if (!changed)
                                            return CompletableFuture.completedFuture(
                                                    message("该月份没有可设置的报告。", "monthly list"));
                                        return service.view(id, null, month)
                                                .thenApply(report -> report(report, 3));
                                    });
                });
    }

    private static ActionButton link(String caption, String target) {
        return new ActionButton(
                DialogStyle.action(caption),
                Optional.of(new StaticAction(new ClickEvent.RunCommand("/" + target))));
    }

    private static Dialog message(String text, String back) {
        return DialogStyle.page(
                "weekly",
                "个人月报",
                List.of(DialogStyle.body(text)),
                List.of(),
                List.of(),
                link("返回", back),
                1);
    }

    static Dialog directory(Index index, int page) {
        if (index == null) return message("没有可查看的月报。", "profile");
        String name = index.owner().name();
        var actions = new ArrayList<ActionButton>();
        for (var month : index.months())
            actions.add(link(month + " 月报", "monthly view " + name + " " + month));
        String prefix = "monthly list " + name + " ";
        if (page > 1) actions.add(link("上一页", prefix + (page - 1)));
        if (index.more()) actions.add(link("下一页", prefix + (page + 1)));
        String hint =
                index.months().isEmpty()
                        ? "没有可查看的月报。"
                        : index.self() ? "默认仅自己可见，可在各月的第三页选择公开。" : "这里只展示玩家主动公开的月份。";
        return DialogStyle.page(
                "weekly",
                name + " 的月报 · 第 " + page + " 页",
                List.of(DialogStyle.line(hint, DialogStyle.MUTED)),
                List.of(),
                actions,
                link("个人主页", "profile view " + name),
                2);
    }

    static Dialog report(Report r, int page) {
        if (r == null) return message("该月报未公开或不存在。", "profile");
        String name = r.owner().name(), view = "monthly view " + name + " " + r.month() + " ";
        var body = new ArrayList<DialogBody>();
        var actions = new ArrayList<ActionButton>();
        boolean published = r.preferences().published();
        String cover =
                switch (r.preferences().cover()) {
                    case "forest" -> "林间手札";
                    case "copper" -> "铜芯工坊";
                    default -> "旅行之书";
                };
        String icon =
                switch (r.preferences().cover()) {
                    case "forest" -> "tickets";
                    case "copper" -> "industries";
                    default -> "weekly";
                };
        String sprite =
                switch (r.preferences().cover()) {
                    case "forest" -> "sweet_berries";
                    case "copper" -> "copper_ingot";
                    default -> "writable_book";
                };
        int tint =
                switch (r.preferences().cover()) {
                    case "forest" -> 0x98DB8D;
                    case "copper" -> 0xFFA880;
                    default -> DialogStyle.GOLD;
                };
        var art =
                new AtlasSprite(
                        Identifier.withDefaultNamespace("items"),
                        Identifier.withDefaultNamespace("item/" + sprite));
        body.add(
                new PlainMessage(
                        Component.empty()
                                .append(Component.object(art, Component.empty()))
                                .append(Component.literal("   " + cover + "   ").withColor(tint))
                                .append(Component.object(art, Component.empty()))
                                .append(
                                        Component.literal(
                                                        "   ·   "
                                                                + (published ? "主页公开" : "仅自己可见")
                                                                + "   ·   "
                                                                + page
                                                                + " / 3")
                                                .withColor(DialogStyle.MUTED)),
                        DialogStyle.WIDTH));
        body.add(
                DialogStyle.line(
                        r.month().atDay(1) + " 至 " + r.month().atEndOfMonth() + "  ·  " + r.zone(),
                        DialogStyle.MUTED));
        boolean missing = r.month().isBefore(YearMonth.from(r.coverage()));
        switch (page) {
            case 1 -> {
                body.add(DialogStyle.line("足迹与收入", DialogStyle.GOLD));
                body.add(
                        DialogStyle.body(
                                "在线 "
                                        + (r.online() / 3600)
                                        + " 小时 "
                                        + (r.online() / 60 % 60)
                                        + " 分 "
                                        + r.online() % 60
                                        + " 秒"));
                body.add(
                        DialogStyle.body(
                                "历史总收入净增 " + r.income() + " 点  ·  入账合计 " + r.positive() + " 点"));
                body.add(DialogStyle.line("入账含退款和卖出回款。净增只计影响历史总收入的流水。", DialogStyle.MUTED));
                body.add(DialogStyle.line("挖掘与建设", DialogStyle.GOLD));
                if (!missing) {
                    body.add(
                            DialogStyle.body(
                                    "挖掘 "
                                            + r.build().mined()
                                            + " 块  ·  放置 "
                                            + r.build().placed()
                                            + " 块"));
                    body.add(DialogStyle.body("建设度最高  " + r.build().leading()));
                }
            }
            case 2 -> {
                body.add(DialogStyle.line("合作与参与", DialogStyle.GOLD));
                if (!missing) body.add(DialogStyle.body("通过验收的任务  " + r.jobs() + " 份"));
                body.add(DialogStyle.body("建设署名  " + r.sites().display()));
                body.add(DialogStyle.body("到场活动  " + r.events().display()));
                body.add(DialogStyle.line("设施按落成时间和当前名称署名匹配。活动只计实际签到。", DialogStyle.MUTED));
                body.add(DialogStyle.line("本月收藏", DialogStyle.GOLD));
                body.add(DialogStyle.body("获得称号  " + r.titles().display()));
                body.add(DialogStyle.body("解锁皮肤  " + r.skins().display()));
                body.add(DialogStyle.line("称号只含仍保留的授予和购买记录。动态头衔没有可靠取得时间。", DialogStyle.MUTED));
            }
            case 3 -> {
                body.add(DialogStyle.line("统计与可见性", DialogStyle.GOLD));
                body.add(DialogStyle.body("按共享库已提交记录实时汇总。在线按签到日累计，每日最多 24 小时。历史缺档无法补算。"));
                if (r.self()) {
                    body.add(
                            DialogStyle.line(
                                    "公开后所有玩家都能从主页看到这一个月的全部数据，包括收入和在线时长。新入账也会更新，可随时撤回。",
                                    DialogStyle.MUTED));
                    actions.add(
                            link(
                                    published ? "撤回本月公开" : "公开本月到主页",
                                    "monthly share " + r.month() + (published ? " off" : " on")));
                    body.add(DialogStyle.line("选择封面  ·  设置后立即显示", DialogStyle.GOLD));
                    actions.add(link("旅行之书", "monthly cover " + r.month() + " book"));
                    actions.add(link("林间手札", "monthly cover " + r.month() + " forest"));
                    actions.add(link("铜芯工坊", "monthly cover " + r.month() + " copper"));
                }
            }
            default -> throw new IllegalArgumentException("page");
        }
        if (!r.month().isAfter(YearMonth.from(r.coverage())))
            body.add(
                    DialogStyle.line(
                            "方块、行业与任务验收自 " + r.coverage() + " 开始记录，之前的数据缺失。", DialogStyle.MUTED));
        if (page > 1) actions.add(link("上一页", view + (page - 1)));
        if (page < 3) actions.add(link("下一页", view + (page + 1)));
        if (page == 1 && r.self()) actions.add(link("封面与公开设置", view + 3));
        actions.add(link("个人主页", "profile view " + name));
        return DialogStyle.page(
                icon,
                name + " · " + r.month() + " 月报",
                body,
                List.of(),
                actions,
                link("往月月报", "monthly list " + name),
                2);
    }
}
