package cn.contribution.ui;

import cn.contribution.command.RequestLimiter;
import cn.contribution.runtime.ContributionRuntime;
import cn.contribution.task.TaskGoal;
import cn.contribution.task.TaskService;
import cn.contribution.task.TaskService.Board;
import cn.contribution.task.TaskService.Card;
import cn.contribution.task.WeeklyChallenge;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.CommonButtonData;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.dialog.action.StaticAction;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Both clients use server-authored vanilla dialogs. Only explicit commands query or mutate tasks.
 */
public final class TaskDialogs {
    public enum Page {
        LIST,
        MINE,
        TEMPLATES
    }

    public enum Action {
        ACCEPT,
        ABANDON,
        CANCEL,
        COLLECT
    }

    private static final Map<UUID, TaskDialogSession> SESSIONS = new HashMap<>();
    private static final int PAGE_SIZE = 6;
    private static final int TEMPLATE_SIZE = 8;
    private static final List<TemplatePage> TEMPLATES = templatePages();
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("MM-dd HH:mm:ss", Locale.ROOT)
                    .withZone(ZoneOffset.ofHours(8));

    private TaskDialogs() {}

    public static void forget(UUID player) {
        SESSIONS.remove(player);
    }

    public static void clear() {
        SESSIONS.clear();
    }

    private static int fail(CommandSourceStack source, String message) {
        source.sendFailure(Component.literal(message));
        return 0;
    }

    private static TaskDialogSession begin(CommandSourceStack source) {
        var player = source.getPlayer();
        if (player == null) {
            fail(source, "请在游戏内使用任务大厅，命令说明见 /task help");
            return null;
        }
        if (!RequestLimiter.allow(source)) {
            fail(source, "操作过快，请稍后再试");
            return null;
        }
        if (ContributionRuntime.tasks() == null) {
            fail(source, "任务服务尚未就绪，请稍后用 /task 重试");
            return null;
        }
        var session = SESSIONS.computeIfAbsent(player.getUUID(), TaskDialogSession::new);
        if (session.writing) {
            fail(source, "上次操作还在处理，请等待回执");
            return null;
        }
        session.revision++;
        return session;
    }

    private static boolean current(
            CommandSourceStack source, TaskDialogSession session, long revision) {
        var player = source.getPlayer();
        return player != null
                && !player.hasDisconnected()
                && source.getServer().getPlayerList().getPlayer(player.getUUID()) == player
                && SESSIONS.get(player.getUUID()) == session
                && session.revision == revision;
    }

    private static int show(CommandSourceStack source, Dialog dialog) {
        var player = source.getPlayer();
        player.openDialog(Holder.direct(DialogLinks.prepare(player, dialog)));
        return 1;
    }

    private static int query(
            CommandSourceStack source, TaskDialogSession session, Function<Board, Dialog> render) {
        long version = session.revision;
        try {
            var read = session.loading;
            if (read == null || read.isDone()) {
                read = ContributionRuntime.tasks().board(source.getPlayer().getUUID());
                session.loading = read;
            }
            var pending = read;
            read.whenComplete(
                    (board, error) ->
                            source.getServer()
                                    .execute(
                                            () -> {
                                                if (session.loading == pending)
                                                    session.loading = null;
                                                if (!current(source, session, version)) return;
                                                if (error != null || board == null) {
                                                    show(source, receipt("任务数据暂时不可用，请稍后刷新。"));
                                                    return;
                                                }
                                                show(source, render.apply(board));
                                            }));
            return 1;
        } catch (RuntimeException unavailable) {
            session.loading = null;
            return fail(source, "读取任务失败，请稍后重试 /task");
        }
    }

    private static int submit(
            CommandSourceStack source,
            TaskDialogSession session,
            Supplier<CompletableFuture<String>> operation) {
        long version = session.revision;
        session.loading = null;
        session.writing = true;
        try {
            operation
                    .get()
                    .whenComplete(
                            (result, error) ->
                                    source.getServer()
                                            .execute(
                                                    () -> {
                                                        session.writing = false;
                                                        if (!current(source, session, version))
                                                            return;
                                                        String message =
                                                                error == null && result != null
                                                                        ? result
                                                                        : "操作结果未确认，请先查 /task mine 和"
                                                                                + " /contribution"
                                                                                + " history，勿重复提交。";
                                                        if (error == null && result != null)
                                                            source.sendSuccess(
                                                                    () ->
                                                                            Component.literal(
                                                                                    message),
                                                                    false);
                                                        else
                                                            source.sendFailure(
                                                                    Component.literal(message));
                                                        show(source, receipt(message));
                                                    }));
            return 1;
        } catch (RuntimeException unavailable) {
            session.writing = false;
            return fail(source, "操作结果未确认，请先查 /task mine 和 /contribution history");
        }
    }

    public static int open(CommandSourceStack source) {
        var session = begin(source);
        if (session == null) return 0;
        session.origin = "task";
        session.discard();
        return query(source, session, TaskDialogs::lobby);
    }

    public static int challenge(CommandSourceStack source) {
        var session = begin(source);
        if (session == null) return 0;
        session.discard();
        long version = session.revision;
        try {
            if (session.challenge == null || session.challenge.isDone())
                session.challenge =
                        ContributionRuntime.tasks().challenge(source.getPlayer().getUUID());
            var pending = session.challenge;
            pending.whenComplete(
                    (board, error) ->
                            source.getServer()
                                    .execute(
                                            () -> {
                                                if (session.challenge == pending)
                                                    session.challenge = null;
                                                if (!current(source, session, version)) return;
                                                show(
                                                        source,
                                                        error == null && board != null
                                                                ? challengePage(board)
                                                                : receipt("暂时无法查询全服挑战，请稍后刷新。"));
                                            }));
            return 1;
        } catch (RuntimeException unavailable) {
            session.challenge = null;
            return fail(source, "读取全服挑战失败，请稍后重试。");
        }
    }

    public static int page(CommandSourceStack source, Page view, int requested) {
        var session = begin(source);
        if (session == null) return 0;
        session.discard();
        if (view == Page.TEMPLATES) {
            session.templatePage = Math.clamp(requested, 1, TEMPLATES.size());
            session.editGoal = null;
            return show(source, templates(session.templatePage));
        }
        boolean mine = view == Page.MINE;
        return query(
                source,
                session,
                board -> {
                    int page = clampPage(requested, rows(board, mine).size(), PAGE_SIZE);
                    session.origin = (mine ? "task mine " : "task list ") + page;
                    return list(board, mine, page);
                });
    }

    public static int detail(CommandSourceStack source, long id) {
        var session = begin(source);
        if (session == null) return 0;
        if (id == 0) return fail(source, "编号不能为 0，请用 /task list 查看当前任务");
        session.discard();
        return query(source, session, board -> detail(board, id, session.origin));
    }

    public static int form(CommandSourceStack source, TaskGoal goal) {
        var session = begin(source);
        if (session == null) return 0;
        session.discard();
        session.templatePage = pageFor(goal);
        return show(
                source,
                session.editGoal == goal
                        ? form(goal, session.templatePage, session.editTarget, session.editReward)
                        : form(goal, session.templatePage, goal.base(), 10));
    }

    public static int preview(CommandSourceStack source, TaskGoal goal, int target, int reward) {
        var session = begin(source);
        if (session == null) return 0;
        session.discard();
        if (target < 1 || target > 10000 || reward < 5 || reward > 200)
            return fail(source, "数量须为 1 至 10000，奖励须为 5 至 200 点");
        session.editGoal = goal;
        session.editTarget = target;
        session.editReward = reward;
        return query(
                source,
                session,
                board -> {
                    UUID token =
                            board.balance() >= reward + TaskService.fee(reward)
                                    ? session.issue(goal, target, reward, System.nanoTime())
                                    : null;
                    return preview(goal, target, reward, board.balance(), token);
                });
    }

    public static int confirm(CommandSourceStack source, UUID token) {
        var session = begin(source);
        if (session == null) return 0;
        UUID id = source.getPlayer().getUUID();
        var draft = session.consume(id, token, System.nanoTime());
        if (draft == null) return fail(source, "确认码已使用、已过期或不属于你，请先查看 /task mine 再重新核对");
        return submit(
                source,
                session,
                () ->
                        ContributionRuntime.tasks()
                                .publish(
                                        id,
                                        draft.goal(),
                                        draft.target(),
                                        draft.reward(),
                                        draft.token()));
    }

    public static int act(CommandSourceStack source, Action action, long id) {
        var session = begin(source);
        if (session == null) return 0;
        if (action != Action.COLLECT && id == 0) return fail(source, "任务编号不能为 0");
        session.discard();
        var tasks = ContributionRuntime.tasks();
        UUID player = source.getPlayer().getUUID();
        return submit(
                source,
                session,
                () ->
                        switch (action) {
                            case ACCEPT -> tasks.accept(player, id);
                            case ABANDON -> tasks.abandon(player, id);
                            case CANCEL -> tasks.cancel(player, id);
                            case COLLECT -> tasks.collect(player);
                        });
    }

    private static int pages(int size, int limit) {
        return Math.max(1, (size + limit - 1) / limit);
    }

    private static int clampPage(int requested, int size, int limit) {
        return Math.clamp(requested, 1, pages(size, limit));
    }

    private static boolean system(Card card) {
        return card.id() < 0 || card.fee() == 0;
    }

    private static String amount(Card card) {
        return card.target() + " " + card.goal().unit();
    }

    private static String progress(Card card) {
        return card.progress() + "/" + amount(card);
    }

    private static String time(long at) {
        return at == 0 ? "未设置" : DATE.format(Instant.ofEpochSecond(at));
    }

    private static String status(Card card) {
        if (card.pending()) return "待收款";
        return switch (card.status()) {
            case "OPEN" -> "待接取";
            case "TAKEN" -> "进行中";
            case "DONE" -> "已完成";
            case "CANCELLED" -> "已撤单";
            case "EXPIRED" -> "已到期";
            default -> "请刷新";
        };
    }

    private static List<Card> rows(Board board, boolean mine) {
        return mine
                ? board.mine()
                : board.offers().stream()
                        .filter(c -> !c.own() && "OPEN".equals(c.status()))
                        .toList();
    }

    private static Card active(Board board) {
        return board.mine().stream()
                .filter(c -> c.assigned() && "TAKEN".equals(c.status()))
                .findFirst()
                .orElse(null);
    }

    private static long pending(Board board) {
        return board.mine().stream().filter(Card::pending).count();
    }

    private static ActionButton button(String label, String command) {
        return action(DialogStyle.action(label), command);
    }

    private static ActionButton action(CommonButtonData label, String command) {
        return new ActionButton(
                label, Optional.of(new StaticAction(new ClickEvent.RunCommand("/" + command))));
    }

    private static ActionButton highlighted(String label, int color, String command) {
        return action(
                new CommonButtonData(
                        Component.literal(label).withColor(color),
                        Optional.empty(),
                        DialogStyle.HALF),
                command);
    }

    private static ActionButton back() {
        return button("返回任务大厅", "task");
    }

    static Dialog receipt(String message) {
        return ContributionDialogs.cancelTo(
                ContributionDialogs.create(
                        "任务回执",
                        List.of(message),
                        List.of(),
                        List.of(
                                button("查看我的任务", "task mine"),
                                button("可接任务", "task list"),
                                button("查看流水", "contribution history"))),
                back());
    }

    static Dialog challengePage(WeeklyChallenge.Board board) {
        var lines = new ArrayList<String>();
        lines.add(
                (board.won() ? "全服已达标，仍可参与" : "全服合力完成三项")
                        + " · "
                        + board.participants()
                        + " 人参与 · 目标倍率 ×"
                        + board.scale());
        lines.add("截止 " + time(board.weekStart() + 604800) + "（北京时间）");
        lines.add((board.countingHere() ? "本服自动计数" : "本服仅可查询，请去统计服参与") + " · 不占任务名额");
        for (var g : board.goals()) {
            lines.add(
                    (g.total() >= g.target() ? "✓ " : "○ ")
                            + g.goal().label()
                            + "  "
                            + g.total()
                            + "/"
                            + g.target()
                            + g.goal().unit()
                            + "\n我完成 "
                            + g.mine()
                            + " · 个人门槛 "
                            + g.personalMinimum()
                            + g.goal().unit());
        }
        lines.add((board.eligible() ? "已满足个人条件" : "个人任一项达到门槛即可") + "。全服达标后，换周结算时自动发放本期纪念章，离线有效。");
        for (var h : board.history()) {
            lines.add(
                    time(h.weekStart()).substring(0, 5)
                            + "  "
                            + h.title()
                            + " · "
                            + (h.won()
                                    ? h.recipients() + " 人获章" + (h.awarded() ? " · 我已获得" : "")
                                    : "未达标"));
        }
        return DialogLinks.origin(
                "task challenge",
                ContributionDialogs.cancelTo(
                        ContributionDialogs.create(
                                "全服挑战 · " + board.title(),
                                lines,
                                List.of(),
                                List.of(
                                        button("刷新进度", "task challenge"),
                                        button("个人主页", "profile"),
                                        button("服务器周报", "weekly"),
                                        button("服务器大事记", "chronicle challenge"))),
                        back()));
    }

    static Dialog lobby(Board board) {
        var lines = new ArrayList<String>();
        var current = active(board);
        long pending = pending(board);
        long published =
                board.mine().stream()
                        .filter(
                                c ->
                                        c.own()
                                                && ("OPEN".equals(c.status())
                                                        || "TAKEN".equals(c.status())))
                        .count();
        var available = rows(board, false);
        int offers = available.size();
        int daily = (int) available.stream().filter(TaskDialogs::system).count();
        int commissions = offers - daily;
        lines.add(
                "余额 "
                        + board.balance()
                        + " 点  ·  发布中 "
                        + published
                        + "/3"
                        + (pending > 0 ? "  ·  待收 " + pending + " 笔" : ""));
        if (current != null) {
            lines.add("进行中  " + current.goal().label() + "  " + progress(current));
            lines.add("截止  " + time(current.expiresAt()) + "（北京时间）");
        } else lines.add(offers > 0 ? "选择一份任务开始。完成后自动结算。" : "暂无可接任务，可以发布委托或参加全服挑战。");
        lines.add("每日六选一，完成得 5 点。北京时间 08:00 刷新。");
        lines.add("玩家委托由发布者出资。全服挑战可同时参与。");
        var actions = new ArrayList<ActionButton>();
        if (pending > 0) actions.add(highlighted("领取待收款", DialogStyle.GOLD, "task collect"));
        if (current != null)
            actions.add(highlighted("查看当前进度", DialogStyle.GOLD, "task detail " + current.id()));
        actions.add(
                action(
                        DialogStyle.entry(
                                "task",
                                "可接任务",
                                offers + " 份",
                                DialogStyle.JADE,
                                "一次只能接一份。系统任务按个人分配，玩家委托由一人接取。"),
                        "task list"));
        if (daily > 0 && commissions > 0)
            actions.add(button("玩家委托 · " + commissions + " 份", "task list 2"));
        actions.add(
                action(
                        DialogStyle.entry(
                                "history",
                                "我的任务",
                                pending > 0 ? "待收 " + pending + " 笔" : "进度",
                                pending > 0 ? DialogStyle.GOLD : DialogStyle.JADE,
                                "查看接取与发布的任务、历史记录和待收款"),
                        "task mine"));
        actions.add(button("全服挑战", "task challenge"));
        actions.add(highlighted("发布委托", DialogStyle.JADE, "task templates"));
        actions.add(button("刷新大厅", "task"));
        actions.add(button("服务器邮局", "mail"));
        actions.add(button("命令帮助", "task help"));
        return DialogLinks.origin(
                "task",
                ContributionDialogs.cancelTo(
                        ContributionDialogs.create("任务大厅", lines, List.of(), actions),
                        button("贡献值首页", "contribution ui home")));
    }

    static Dialog list(Board board, boolean mine, int requested) {
        List<Card> entries = rows(board, mine);
        int page = clampPage(requested, entries.size(), PAGE_SIZE);
        int pages = pages(entries.size(), PAGE_SIZE);
        int offset = (page - 1) * PAGE_SIZE;
        var lines = new ArrayList<String>();
        lines.add(
                "第 "
                        + page
                        + "/"
                        + pages
                        + " 页  ·  "
                        + entries.size()
                        + " 份  ·  余额 "
                        + board.balance()
                        + " 点");
        if (entries.isEmpty())
            lines.add(mine ? "暂无任务记录。可从可接任务选一份，或发布委托。" : "暂无可接任务。北京时间 08:00 刷新系统任务。");
        else if (!mine) {
            if (system(entries.get(offset))) lines.add("每日六选一 · 采集、建设、生活各两项 · 接取后开始计数");
            else lines.add("玩家委托 · 报酬已托管，完成后自动结算。");
            if (active(board) != null) lines.add("已有进行中的任务，可先浏览下一份。");
        }
        var buttons = new ArrayList<ActionButton>();
        for (int i = offset; i < Math.min(offset + PAGE_SIZE, entries.size()); i++) {
            Card card = entries.get(i);
            String from = mine ? (card.own() ? "我发的" : "我接的") : system(card) ? "系统" : "玩家";
            String target = card.goal().label() + " " + (mine ? progress(card) : amount(card));
            String badge = mine ? status(card) : "+" + card.reward() + " 点";
            var caption =
                    Component.literal(from + "  ")
                            .withColor(DialogStyle.MUTED)
                            .append(Component.literal(target).withColor(DialogStyle.TEXT))
                            .append(
                                    Component.literal("  " + badge)
                                            .withColor(
                                                    !mine || card.pending()
                                                            ? DialogStyle.GOLD
                                                            : switch (card.status()) {
                                                                case "DONE" -> DialogStyle.GREEN;
                                                                case "EXPIRED", "CANCELLED" ->
                                                                        DialogStyle.MUTED;
                                                                default -> DialogStyle.JADE;
                                                            }));
            String tip =
                    "#"
                            + card.id()
                            + "  ·  "
                            + card.publisher()
                            + "  ·  奖励 "
                            + card.reward()
                            + " 点\n"
                            + target
                            + "\n截止 "
                            + time(card.expiresAt())
                            + "（北京时间）";
            buttons.add(
                    action(
                            new CommonButtonData(
                                    caption,
                                    Optional.of(Component.literal(tip)),
                                    DialogStyle.WIDTH),
                            "task detail " + card.id()));
        }
        String command = mine ? "task mine " : "task list ";
        boolean hasDaily = !mine && !entries.isEmpty() && system(entries.getFirst());
        if (page > 1)
            buttons.add(button(hasDaily && page == 2 ? "返回每日任务" : "上一页", command + (page - 1)));
        if (page < pages)
            buttons.add(button(hasDaily && page == 1 ? "查看玩家委托" : "下一页", command + (page + 1)));
        if (mine && pending(board) > 0)
            buttons.add(highlighted("领取待收款", DialogStyle.GOLD, "task collect"));
        buttons.add(button("刷新本页", command + page));
        buttons.add(mine ? button("可接任务", "task list") : button("我的任务", "task mine"));
        buttons.add(button("发布委托", "task templates"));
        return ContributionDialogs.cancelTo(
                ContributionDialogs.create(
                        mine ? "我的任务" : "可接任务", lines, List.of(), buttons, false, 1),
                back());
    }

    static Dialog detail(Board board, long id) {
        return detail(board, id, "task");
    }

    static Dialog detail(Board board, long id, String origin) {
        Card card = board.mine().stream().filter(c -> c.id() == id).findFirst().orElse(null);
        if (card == null)
            card = board.offers().stream().filter(c -> c.id() == id).findFirst().orElse(null);
        if (card == null) return receipt("这份任务已不在当前列表，可能已被接取或过期。请刷新后查看。");
        boolean system = system(card);
        var lines = new ArrayList<String>();
        lines.add(
                "奖励 "
                        + card.reward()
                        + " 点  ·  "
                        + status(card)
                        + "  ·  "
                        + (system ? "系统任务" : "玩家委托"));
        lines.add("进度 " + progress(card) + "  ·  编号 " + card.id());
        if (!card.goal().requirement().isEmpty()) lines.add(card.goal().requirement());
        if (!system)
            lines.add(
                    "发布 "
                            + card.publisher()
                            + (card.worker().isBlank() ? "" : "  ·  接取 " + card.worker()));
        if (card.startsAt() != 0) lines.add("起算 " + time(card.startsAt()));
        if (card.expiresAt() != 0) lines.add("截止 " + time(card.expiresAt()) + "（北京时间）");
        if (card.own()) lines.add("发布手续费 " + card.fee() + " 点，撤单或到期不退。");
        var buttons = new ArrayList<ActionButton>();
        if (card.pending()) {
            lines.add("待收款将自动重试。请确认余额和累计收入有足够空间。");
            buttons.add(highlighted("领取待收款", DialogStyle.GOLD, "task collect"));
        }
        if ("OPEN".equals(card.status())) {
            if (card.own()) {
                lines.add("无人接取时可撤单，退回奖励本金。");
                buttons.add(highlighted("确认撤单", DialogStyle.RED, "task cancel " + card.id()));
            } else if (active(board) != null) {
                lines.add("一次只能接一份。请先完成或放弃当前任务。");
                buttons.add(button("我的任务", "task mine"));
            } else {
                if (system) lines.add("每天最多完成一份系统任务，放弃后可重新选择。");
                lines.add("接取后从下一次 5 秒整点起算。只有在服主指定的统计服上操作才计入进度。");
                buttons.add(highlighted("确认接取", DialogStyle.JADE, "task accept " + card.id()));
            }
        } else if ("TAKEN".equals(card.status())) {
            lines.add("仅统计服上的有效操作计入进度。到期后预留 60 秒处理延迟入账。");
            if (card.assigned()) {
                lines.add("放弃会清空进度，不能领取本次奖励。");
                buttons.add(highlighted("确认放弃", DialogStyle.RED, "task abandon " + card.id()));
            } else if (card.own()) lines.add("已有玩家接取，不能撤单。若到期未完成，自动退回奖励本金。");
        }
        buttons.add(button("刷新详情", "task detail " + card.id()));
        buttons.add(back());
        return ContributionDialogs.cancelTo(
                ContributionDialogs.create(
                        "task", card.goal().label(), lines, List.of(), buttons, 2),
                "task".equals(origin) ? back() : button("返回列表", origin));
    }

    private record TemplatePage(TaskGoal.Group group, List<TaskGoal> goals) {}

    private static List<TemplatePage> templatePages() {
        var result = new ArrayList<TemplatePage>();
        for (var group : TaskGoal.Group.values()) {
            var goals = group.goals();
            int width = Math.ceilDiv(goals.size(), pages(goals.size(), TEMPLATE_SIZE));
            for (int start = 0; start < goals.size(); start += width) {
                result.add(
                        new TemplatePage(
                                group,
                                goals.subList(start, Math.min(start + width, goals.size()))));
            }
        }
        return List.copyOf(result);
    }

    private static int pageFor(TaskGoal goal) {
        for (int i = 0; i < TEMPLATES.size(); i++)
            if (TEMPLATES.get(i).goals().contains(goal)) return i + 1;
        throw new IllegalArgumentException("Unknown template " + goal);
    }

    static Dialog templates(int requested) {
        int pages = TEMPLATES.size();
        int page = Math.clamp(requested, 1, pages);
        var category = TEMPLATES.get(page - 1);
        var buttons = new ArrayList<ActionButton>();
        for (var goal : category.goals()) {
            String tip =
                    "默认 "
                            + goal.base()
                            + " "
                            + goal.unit()
                            + "  ·  "
                            + goal.key()
                            + "\n"
                            + (goal.requirement().isEmpty() ? "可自行输入数量和奖励。" : goal.requirement());
            buttons.add(
                    action(
                            DialogStyle.spriteEntry(
                                    DialogSprites.item(goal.iconItem(), "task"),
                                    goal.label(),
                                    goal.base() + goal.unit(),
                                    DialogStyle.JADE,
                                    tip,
                                    false),
                            "task publish " + goal.key()));
        }
        for (var group : TaskGoal.Group.values()) {
            if (group != category.group())
                buttons.add(
                        button(
                                "转到" + group.label(),
                                "task templates " + pageFor(group.goals().getFirst())));
        }
        if (page > 1) buttons.add(button("上一页", "task templates " + (page - 1)));
        if (page < pages) buttons.add(button("下一页", "task templates " + (page + 1)));
        buttons.add(button("我的任务", "task mine"));
        buttons.add(back());
        return ContributionDialogs.cancelTo(
                ContributionDialogs.create(
                        "选择委托模板 · " + category.group().label(),
                        List.of(
                                "第 " + page + "/" + pages + " 页  ·  同时最多发布 3 份委托",
                                "委托有效期 72 小时，发布时扣除奖励和 10% 手续费，手续费向上取整且不退。",
                                "按钮显示默认数量，可在下一步修改并填写奖励。按计量单位验收，不交付物品。"),
                        List.of(),
                        buttons),
                back());
    }

    static Dialog form(TaskGoal goal) {
        return form(goal, pageFor(goal), goal.base(), 10);
    }

    static Dialog form(TaskGoal goal, int page, int target, int reward) {
        var lines = new ArrayList<String>();
        if (!goal.requirement().isEmpty()) lines.add(goal.requirement());
        lines.add("填写委托目标和奖励，其他玩家可在大厅接取。下一步只核对费用，不扣款。");
        return ContributionDialogs.cancelTo(
                ContributionDialogs.create(
                        "发布委托 · " + goal.label(),
                        lines,
                        List.of(
                                ContributionDialogs.input(
                                        "target",
                                        "目标数量（1 至 10000 " + goal.unit() + "）",
                                        Integer.toString(Math.clamp(target, 1, 10000)),
                                        5),
                                ContributionDialogs.input(
                                        "reward", "奖励（5 至 200 点）", Integer.toString(reward), 3)),
                        List.of(
                                ContributionDialogs.template(
                                        "核对费用",
                                        "task publish " + goal.key() + " $(target) $(reward)"),
                                button("换个模板", "task templates " + page))),
                button("返回模板", "task templates " + page));
    }

    static Dialog preview(TaskGoal goal, int target, int reward, int balance, UUID token) {
        int fee = TaskService.fee(reward);
        int total = reward + fee;
        var lines = new ArrayList<String>();
        lines.add(goal.label() + "  " + target + " " + goal.unit() + "  ·  有效期 72 小时");
        lines.add("奖励 " + reward + " 点  +  手续费 " + fee + " 点  =  共扣 " + total + " 点");
        lines.add(
                "余额 "
                        + balance
                        + " 点  ·  "
                        + (balance < total
                                ? "还差 " + (total - balance) + " 点"
                                : "预计剩余 " + (balance - total) + " 点"));
        lines.add("仅无人接取时可撤单。撤单或到期未完成，退回奖励，手续费不退。");
        var buttons = new ArrayList<ActionButton>();
        if (token != null && balance >= total) {
            lines.add("本次确认 5 分钟内有效。确认前不扣款。");
            buttons.add(
                    highlighted(
                            "确认发布 · " + total + " 点", DialogStyle.GOLD, "task confirm " + token));
        }
        buttons.add(button("修改委托", "task publish " + goal.key()));
        buttons.add(back());
        return ContributionDialogs.cancelTo(
                ContributionDialogs.create("核对委托", lines, List.of(), buttons),
                button("返回修改", "task publish " + goal.key()));
    }
}
