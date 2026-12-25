package cn.contribution.ui;

import static cn.contribution.ui.CommunityDialogs.*;
import static cn.contribution.ui.ContributionDialogs.input;
import static cn.contribution.ui.ContributionDialogs.template;

import static com.mojang.brigadier.arguments.IntegerArgumentType.*;
import static com.mojang.brigadier.arguments.LongArgumentType.*;
import static com.mojang.brigadier.arguments.StringArgumentType.*;

import static net.minecraft.commands.Commands.*;

import cn.contribution.chronicle.ChronicleService;
import cn.contribution.monthly.MonthlyService.HistoryPage;
import cn.contribution.runtime.ContributionRuntime;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.*;
import net.minecraft.server.dialog.body.DialogBody;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

final class ChronicleHistory {
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm").withZone(ChronicleService.ZONE);
    private static final List<String> FILTERS =
            List.of("all", "manual", "milestone", "challenge", "activity", "facility", "tickets");
    private static final List<String> LABELS =
            List.of("全部", "手记", "里程碑", "挑战", "活动", "设施", "我的纪念票");

    private ChronicleHistory() {}

    static void attach(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(
                literal("hall")
                        .executes(x -> open(x.getSource(), "all", "hall", 1))
                        .then(
                                argument("page", integer(1, 100000))
                                        .executes(
                                                x ->
                                                        open(
                                                                x.getSource(),
                                                                "all",
                                                                "hall",
                                                                getInteger(x, "page")))));
        root.then(
                literal("timeline")
                        .executes(x -> open(x.getSource(), "all", "all", 1))
                        .then(
                                argument("month", word())
                                        .executes(
                                                x ->
                                                        open(
                                                                x.getSource(),
                                                                getString(x, "month"),
                                                                "all",
                                                                1))
                                        .then(
                                                argument("kind", word())
                                                        .executes(
                                                                x ->
                                                                        open(
                                                                                x.getSource(),
                                                                                getString(
                                                                                        x, "month"),
                                                                                getString(
                                                                                        x, "kind"),
                                                                                1))
                                                        .then(
                                                                argument("page", integer(1, 100000))
                                                                        .executes(
                                                                                x ->
                                                                                        open(
                                                                                                x
                                                                                                        .getSource(),
                                                                                                getString(
                                                                                                        x,
                                                                                                        "month"),
                                                                                                getString(
                                                                                                        x,
                                                                                                        "kind"),
                                                                                                getInteger(
                                                                                                        x,
                                                                                                        "page")))))));
        for (String command : List.of("honor", "monument")) {
            root.then(
                    literal(command)
                            .requires(ChronicleDialogs::admin)
                            .then(
                                    argument("id", longArg(1))
                                            .executes(
                                                    x ->
                                                            nominate(
                                                                    x.getSource(),
                                                                    command.equals("monument"),
                                                                    getLong(x, "id")))));
        }
    }

    private static int nominate(CommandSourceStack src, boolean site, long id) {
        if (!ChronicleDialogs.admin(src)) return fail(src, "没有收录权限。");
        String failure = site ? "只能收录已归档的设施。" : "只能收录公开的管理员手记。";
        if (src.getPlayer() == null) {
            ContributionRuntime.monthly()
                    .nominate(site, id)
                    .whenComplete(
                            (ok, error) ->
                                    src.getServer()
                                            .execute(
                                                    () -> {
                                                        if (error != null)
                                                            fail(src, "收录结果未知，请查询后再试。");
                                                        else if (!ok) fail(src, failure);
                                                        else
                                                            src.sendSuccess(
                                                                    () ->
                                                                            Component.literal(
                                                                                    "已收录到荣誉殿堂。"),
                                                                    false);
                                                    }));
            return 1;
        }
        return runAdmin(
                src,
                () ->
                        ContributionRuntime.monthly()
                                .nominate(site, id)
                                .thenApply(
                                        saved ->
                                                note(
                                                        saved ? "已收录到荣誉殿堂。" : failure,
                                                        "chronicle hall")));
    }

    private static int open(CommandSourceStack src, String period, String kind, int page) {
        boolean admin = ChronicleDialogs.admin(src);
        return run(
                src,
                admin,
                () ->
                        ContributionRuntime.monthly()
                                .history(src.getPlayer().getUUID(), period, kind, page)
                                .thenApply(result -> render(result, period, kind, page, admin)));
    }

    static Dialog render(HistoryPage result, String period, String kind, int page, boolean admin) {
        if (result == null) return note("时间请填年份、YYYY-MM 或 all。请选择有效的分类。", "chronicle timeline");
        boolean hall = kind.equals("hall");
        var actions = new ArrayList<ActionButton>();
        var body = new ArrayList<DialogBody>();
        var fields = new ArrayList<Input>();
        if (!hall) {
            body.add(
                    DialogStyle.line(
                            (period.equals("all") ? "全部时间" : period)
                                    + "  ·  "
                                    + LABELS.get(FILTERS.indexOf(kind))
                                    + "  ·  北京时间",
                            DialogStyle.JADE));
        } else body.add(DialogStyle.line("按达成时间排列  ·  北京时间  ·  历史纪录保留", DialogStyle.JADE));
        if (result.stories().isEmpty()) body.add(DialogStyle.body("这一页暂无公开记录。"));
        int i = 0;
        for (var event : result.stories()) {
            i++;
            String label =
                    DATE.format(Instant.ofEpochSecond(event.time())) + "  " + event.headline();
            if (hall) {
                body.add(DialogStyle.line(i + "  " + label, DialogStyle.GOLD));
                body.add(DialogStyle.line(event.basis(), DialogStyle.TEXT));
                if (!event.command().isEmpty()) actions.add(link("查看来源 " + i, event.command()));
            } else actions.add(link(label + "  ·  " + event.basis(), event.command()));
        }
        String prefix =
                hall ? "chronicle hall " : "chronicle timeline " + period + " " + kind + " ";
        if (page > 1) actions.add(link("上一页", prefix + (page - 1)));
        if (result.more()) actions.add(link("下一页", prefix + (page + 1)));
        if (hall) {
            actions.add(link("服务器时间轴", "chronicle timeline"));
            if (admin) {
                fields.add(input("facility", "收录代表设施 · 填写已归档设施编号", "", 18));
                actions.add(template("收录归档设施", "chronicle monument $(facility)"));
            }
        } else {
            fields.add(input("period", "年份、YYYY-MM 或 all", period, 7));
            actions.add(template("按时间查询", "chronicle timeline $(period) " + kind));
            for (int n = 0; n < FILTERS.size(); n++) {
                if (!kind.equals(FILTERS.get(n)))
                    actions.add(
                            link(
                                    LABELS.get(n),
                                    "chronicle timeline " + period + " " + FILTERS.get(n)));
            }
            actions.add(link("荣誉殿堂", "chronicle hall"));
        }
        return DialogStyle.page(
                hall ? "honor" : "chronicle",
                (hall ? "荣誉殿堂" : "服务器时间轴") + " · 第 " + page + " 页",
                body,
                fields,
                actions,
                link("返回大事记", "chronicle"),
                hall ? 2 : 1);
    }
}
