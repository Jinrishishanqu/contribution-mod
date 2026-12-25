package cn.contribution.ui;

import cn.contribution.command.TaskCommands;
import cn.contribution.task.TaskGoal;
import cn.contribution.task.TaskService;
import cn.contribution.task.TaskService.Board;
import cn.contribution.task.TaskService.Card;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.serialization.JsonOps;

import io.netty.buffer.Unpooled;

import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.dialog.MultiActionDialog;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Task dialog builders, vanilla JSON/wire encoding, command parsing and confirmation scope. */
public final class TaskDialogChecks {
    private TaskDialogChecks() {}

    public static void run() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var six = new ArrayList<Card>();
        for (int i = 1; i <= 6; i++) six.add(card(-i, "OPEN", false, false, false));
        six.add(card(17, "OPEN", false, false, false));
        var mixed = new Board(100, six, List.of());
        String pageOne = json(TaskDialogs.list(mixed, false, 1));
        check(
                pageOne.contains("/task detail -6")
                        && !pageOne.contains("/task detail 17")
                        && pageOne.contains("查看玩家委托")
                        && json(TaskDialogs.lobby(mixed)).contains("/task list 2"),
                "all daily cards and direct commission shortcut");
        check(
                json(TaskDialogs.list(mixed, false, 2)).contains("/task detail 17"),
                "commission page");
        var goal = TaskGoal.find("stone");
        var offers = new ArrayList<Card>();
        offers.add(card(-90123, "OPEN", false, false, false));
        for (int i = 1; i <= 6; i++) offers.add(card(i, "OPEN", false, false, false));
        offers.add(card(7, "OPEN", true, false, false));
        var board =
                new Board(
                        100,
                        offers,
                        List.of(
                                card(7, "OPEN", true, false, false),
                                card(8, "DONE", false, true, true),
                                card(9, "EXPIRED", true, false, false),
                                card(10, "CANCELLED", true, false, false)));
        var active =
                new Board(
                        100,
                        offers,
                        List.of(
                                card(11, "TAKEN", false, true, false),
                                card(12, "TAKEN", true, false, false)));
        var empty = new Board(0, List.of(), List.of());
        String home = json(TaskDialogs.lobby(board));
        check(
                home.contains("/contribution ui home")
                        && home.contains("/task challenge")
                        && home.contains("/task list")
                        && home.contains("/task mine")
                        && home.contains("/task templates")
                        && home.contains("/task collect")
                        && home.contains("余额 100"),
                "task hall actions");
        var goalRow = new cn.contribution.task.WeeklyChallenge.Goal(goal, 1024, 128, 1000, 110);
        String challenge =
                json(
                        TaskDialogs.challengePage(
                                new cn.contribution.task.WeeklyChallenge.Board(
                                        20160L * 86400,
                                        "测试周",
                                        1,
                                        2,
                                        List.of(goalRow, goalRow, goalRow),
                                        false,
                                        false,
                                        false,
                                        List.of(
                                                new cn.contribution.task.WeeklyChallenge.Result(
                                                        20153L * 86400, "上周", true, 2, 1, true)))));
        check(
                challenge.contains("1000/1024")
                        && challenge.contains("个人门槛 128")
                        && challenge.contains("仅可查询")
                        && challenge.contains("我已获得")
                        && challenge.contains("/task challenge")
                        && challenge.contains("/weekly")
                        && challenge.contains("/chronicle challenge"),
                "challenge progress");
        check(json(TaskDialogs.lobby(active)).contains("/task detail 11"), "active shortcut");
        check(!json(TaskDialogs.lobby(empty)).contains("/task collect"), "no pending claims");
        check(json(TaskDialogs.list(empty, false, 1)).contains("暂无可接任务"), "empty board");
        check(json(TaskDialogs.list(empty, true, 1)).contains("暂无任务记录"), "empty history");
        String first = json(TaskDialogs.list(board, false, 1));
        check(
                first.contains("/task detail -90123")
                        && first.contains("/task list 2")
                        && !first.contains("/task detail 6"),
                "first page includes negative system IDs");
        String last = json(TaskDialogs.list(board, false, Integer.MAX_VALUE));
        check(
                last.contains("/task detail 6")
                        && !last.contains("/task detail 7")
                        && !last.contains("下一页")
                        && last.contains("/task list 1"),
                "filtered and clamped last page");
        String mine = json(TaskDialogs.list(board, true, 1));
        check(
                mine.contains("已撤单")
                        && mine.contains("已到期")
                        && mine.contains("待收款")
                        && mine.contains("/task collect"),
                "my tasks and payment");
        String system = json(TaskDialogs.detail(board, -90123));
        check(
                system.contains("/task accept -90123")
                        && system.contains("01-02 08:00:00")
                        && !system.contains("/task cancel"),
                "system offer and Beijing deadline");
        check(
                !json(TaskDialogs.detail(active, -90123)).contains("/task accept"),
                "one active task");
        String own = json(TaskDialogs.detail(board, 7, "task mine 2"));
        check(
                own.contains("/task cancel 7")
                        && own.contains("/task mine 2")
                        && !own.contains("/task accept"),
                "issuer cancellation and preserved parent");
        check(
                json(TaskDialogs.detail(active, 11)).contains("/task abandon 11"),
                "worker abandonment");
        String taken = json(TaskDialogs.detail(active, 12));
        check(
                !taken.contains("/task cancel") && !taken.contains("/task abandon"),
                "no cancellation after acceptance");
        check(json(TaskDialogs.detail(board, 8)).contains("/task collect"), "pending payment");
        check(json(TaskDialogs.detail(board, 999)).contains("/task mine"), "absent card recovery");
        check(
                json(TaskDialogs.receipt("已处理")).contains("/contribution history"),
                "receipt and ledger");
        var templates = new ArrayList<String>();
        for (int i = 1; i <= 6; i++) {
            String page = json(TaskDialogs.templates(i));
            check(page.contains("第 " + i + "/6 页"), "template page " + i);
            check(page.contains("下一页") == (i < 6), "last template page");
            check(page.contains("上一页") == (i > 1), "first template page");
            templates.add(page);
        }
        check(
                templates.getFirst().contains("/task templates 3")
                        && templates.getFirst().contains("/task templates 5")
                        && templates.getLast().contains("/task templates 1"),
                "group shortcuts");
        for (TaskGoal choice : TaskGoal.values()) {
            var matches =
                    templates.stream()
                            .filter(p -> p.contains("/task publish " + choice.key()))
                            .toList();
            check(matches.size() == 1, "one template page for " + choice.key());
            int page = templates.indexOf(matches.getFirst()) + 1;
            String form = json(TaskDialogs.form(choice));
            check(
                    form.contains("task publish " + choice.key() + " $(target) $(reward)")
                            && form.contains("/task templates " + page)
                            && form.contains(choice.requirement()),
                    "template form " + choice.key());
        }
        String edit = json(TaskDialogs.form(goal, 2, 937, 74));
        check(
                edit.contains("937") && edit.contains("74") && edit.contains("/task templates 2"),
                "edit retains inputs");
        UUID token = UUID.randomUUID();
        String payment = json(TaskDialogs.preview(goal, 20, 11, 100, token));
        check(
                payment.contains("手续费 2")
                        && payment.contains("预计剩余 87")
                        && payment.contains("/task confirm " + token),
                "exact fee, total and token");
        check(
                !json(TaskDialogs.preview(goal, 20, 11, 12, token)).contains("/task confirm"),
                "no confirmation for insufficient balance");
        checkTokens(goal);
        checkCommands(token);
    }

    private static Card card(
            long id, String status, boolean own, boolean assigned, boolean pending) {
        return new Card(
                id,
                TaskGoal.find("stone"),
                64,
                11,
                TaskService.fee(11),
                id < 0 ? "系统" : "Alice",
                assigned || "TAKEN".equals(status) ? "Bob" : "",
                assigned ? 12 : 0,
                assigned ? 5 : 0,
                86400L,
                status,
                own,
                assigned,
                pending);
    }

    private static void checkTokens(TaskGoal goal) {
        UUID actor = UUID.randomUUID();
        var session = new TaskDialogSession(actor);
        long expiry = TimeUnit.MINUTES.toNanos(5);
        UUID old = session.issue(goal, 100, 5, 0);
        UUID correct = session.issue(goal, 301, 7, 1);
        check(
                session.consume(actor, old, 2) == null
                        && session.consume(UUID.randomUUID(), correct, 2) == null,
                "no superseded or cross-player confirmation");
        var draft = session.consume(actor, correct, expiry);
        check(
                draft != null
                        && draft.target() == 301
                        && draft.reward() == 7
                        && draft.goal() == goal
                        && draft.token().equals(correct)
                        && session.consume(actor, correct, expiry) == null,
                "one exact immutable draft consumed once");
        UUID expired = session.issue(goal, 100, 5, 1);
        check(
                session.consume(actor, expired, expiry + 1) == null,
                "expires exactly at five minutes");
        UUID discarded = session.issue(goal, 90, 8, 1);
        session.discard();
        check(
                session.consume(actor, discarded, 2) == null,
                "editing cancels the earlier confirmation");
    }

    private static void checkCommands(UUID token) {
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        TaskCommands.register(dispatcher);
        var source =
                new CommandSourceStack(
                        CommandSource.NULL,
                        Vec3.ZERO,
                        Vec2.ZERO,
                        null,
                        PermissionSet.ALL_PERMISSIONS,
                        net.minecraft.network.chat.Component.literal("test"),
                        null);
        for (String input :
                List.of(
                        "task",
                        "task help",
                        "task challenge",
                        "task mine 2",
                        "task list",
                        "task templates",
                        "task detail -90123",
                        "task accept -90123",
                        "task cancel 1",
                        "task abandon 2",
                        "task collect",
                        "task publish stone",
                        "task publish sticky_piston 32 10",
                        "task publish vault 1 5",
                        "task publish stone 1 5",
                        "task publish stone 10000 200",
                        "task confirm " + token)) {
            var parsed = dispatcher.parse(input, source);
            check(!parsed.getReader().canRead() && parsed.getContext().getCommand() != null, input);
        }
        for (String input :
                List.of(
                        "task mine 0",
                        "task list -5",
                        "task publish stone 0 5",
                        "task publish stone 10001 10",
                        "task publish stone 1 4",
                        "task publish stone 5 201",
                        "task confirm " + token + " 6",
                        "task accept 1 2")) {
            var parsed = dispatcher.parse(input, source);
            check(
                    parsed.getReader().canRead() || parsed.getContext().getCommand() == null,
                    "reject " + input);
        }
    }

    private static String json(Dialog dialog) {
        var encoded = Dialog.DIRECT_CODEC.encodeStart(JsonOps.INSTANCE, dialog).getOrThrow();
        Dialog.DIRECT_CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        var buffer = Unpooled.buffer();
        try {
            Dialog.CONTEXT_FREE_STREAM_CODEC.encode(buffer, dialog);
            var decoded = Dialog.CONTEXT_FREE_STREAM_CODEC.decode(buffer);
            check(
                    decoded instanceof MultiActionDialog
                            && decoded.common()
                                    .title()
                                    .getString()
                                    .equals(dialog.common().title().getString()),
                    "vanilla task wire round-trip");
        } finally {
            buffer.release();
        }
        return encoded.toString();
    }

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }
}
