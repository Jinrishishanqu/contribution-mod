package cn.contribution.landmark;

import static cn.contribution.landmark.Landmark.*;
import static cn.contribution.landmark.LandmarkDialogs.*;

import cn.contribution.command.RequestLimiter;
import cn.contribution.runtime.ContributionRuntime;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/** The server binds every form button to one connection and one short-lived draft. */
public final class LandmarkCommands {
    private LandmarkCommands() {}

    private static final Map<UUID, Session> sessions = new HashMap<>();

    public static void forget(UUID id) {
        sessions.remove(id);
    }

    public static void clear() {
        sessions.clear();
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = directoryCommands("facility");
        root.then(
                Commands.literal("history")
                        .executes(x -> run(x.getSource(), s -> s.list(Query.HISTORY, 1))));
        root.then(byId("delete", "delete"));
        root.then(byId("seal", "seal").requires(Commands.hasPermission(Commands.LEVEL_ADMINS)));
        FacilityManualCommands.attach(root);
        FacilityWorkCommands.attach(root);
        FacilityMonitorCommands.attach(root);
        dispatcher.register(root);
        dispatcher.register(directoryCommands("landmark"));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> directoryCommands(String name) {
        var root =
                Commands.literal(name)
                        .executes(x -> open(x.getSource()))
                        .then(Commands.literal("help").executes(x -> help(x.getSource())))
                        .then(
                                Commands.literal("new")
                                        .executes(x -> run(x.getSource(), Session::create)))
                        .then(
                                Commands.literal("page")
                                        .then(
                                                Commands.argument(
                                                                "page",
                                                                IntegerArgumentType.integer(
                                                                        1, 1000000))
                                                        .executes(
                                                                x ->
                                                                        run(
                                                                                x.getSource(),
                                                                                s ->
                                                                                        s.list(
                                                                                                s.query,
                                                                                                IntegerArgumentType
                                                                                                        .getInteger(
                                                                                                                x,
                                                                                                                "page"))))))
                        .then(
                                Commands.literal("filter")
                                        .executes(
                                                x ->
                                                        run(
                                                                x.getSource(),
                                                                s -> now(filter(s.query, s.page)))))
                        .then(
                                Commands.literal("find")
                                        .then(
                                                Commands.argument(
                                                                "values",
                                                                StringArgumentType.greedyString())
                                                        .executes(
                                                                x ->
                                                                        run(
                                                                                x.getSource(),
                                                                                s ->
                                                                                        s.list(
                                                                                                LandmarkDraft
                                                                                                        .filter(
                                                                                                                StringArgumentType
                                                                                                                        .getString(
                                                                                                                                x,
                                                                                                                                "values")),
                                                                                                1)))))
                        .then(
                                Commands.literal("search")
                                        .then(
                                                Commands.argument(
                                                                "keyword",
                                                                StringArgumentType.greedyString())
                                                        .executes(
                                                                x ->
                                                                        run(
                                                                                x.getSource(),
                                                                                s ->
                                                                                        s.list(
                                                                                                new Query(
                                                                                                        StringArgumentType
                                                                                                                .getString(
                                                                                                                        x,
                                                                                                                        "keyword"),
                                                                                                        "",
                                                                                                        "全部",
                                                                                                        "全部",
                                                                                                        "全部"),
                                                                                                1)))))
                        .then(
                                Commands.literal("form")
                                        .then(
                                                Commands.argument(
                                                                "token", StringArgumentType.word())
                                                        .then(
                                                                Commands.argument(
                                                                                "values",
                                                                                StringArgumentType
                                                                                        .greedyString())
                                                                        .executes(
                                                                                x ->
                                                                                        run(
                                                                                                x
                                                                                                        .getSource(),
                                                                                                s ->
                                                                                                        s
                                                                                                                .submit(
                                                                                                                        StringArgumentType
                                                                                                                                .getString(
                                                                                                                                        x,
                                                                                                                                        "token"),
                                                                                                                        StringArgumentType
                                                                                                                                .getString(
                                                                                                                                        x,
                                                                                                                                        "values")))))))
                        .then(
                                Commands.literal("confirm")
                                        .then(
                                                Commands.argument(
                                                                "token", StringArgumentType.word())
                                                        .executes(
                                                                x ->
                                                                        run(
                                                                                x.getSource(),
                                                                                s ->
                                                                                        s.confirm(
                                                                                                StringArgumentType
                                                                                                        .getString(
                                                                                                                x,
                                                                                                                "token"))))));
        for (String action : List.of("view", "edit", "archive", "restore")) {
            String operation =
                    action.equals("archive") && name.equals("landmark") ? "legacy_archive" : action;
            root.then(byId(action, operation));
        }
        return root;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> byId(String label, String action) {
        return Commands.literal(label)
                .then(
                        Commands.argument("id", LongArgumentType.longArg(1))
                                .executes(
                                        x ->
                                                run(
                                                        x.getSource(),
                                                        s ->
                                                                s.select(
                                                                        action,
                                                                        LongArgumentType.getLong(
                                                                                x, "id")))));
    }

    public static int open(CommandSourceStack source) {
        return run(source, s -> s.list(Query.ALL, 1));
    }

    private static int help(CommandSourceStack src) {
        src.sendSuccess(
                () ->
                        Component.literal(
                                "设施管理 · /facility 查看目录，/facility filter 筛选，/facility lookup 物资导航\n"
                                    + "/facility new 登记，/facility view 编号 查看，/facility edit 编号 编辑\n"
                                    + "/facility board 公告栏，/facility todo 我的待办，/facility history"
                                    + " 设施历史\n"
                                    + "创建者或管理员可用 /facility archive 编号 归档、/facility restore 编号"
                                    + " 还原、/facility delete 编号 永久删除。操作前请核对。"),
                false);
        return 1;
    }

    private interface Operation {
        CompletableFuture<Supplier<Dialog>> execute(Session session);
    }

    private static CompletableFuture<Supplier<Dialog>> now(Dialog d) {
        return CompletableFuture.completedFuture(() -> d);
    }

    private static int fail(CommandSourceStack src, String error) {
        src.sendFailure(Component.literal(error));
        return 0;
    }

    private static int run(CommandSourceStack src, Operation op) {
        var player = src.getPlayer();
        if (player == null) return help(src);
        LandmarkService service = ContributionRuntime.landmarks();
        if (service == null) return fail(src, "设施服务暂未启动。");
        if (!RequestLimiter.allow(src)) return fail(src, "操作过快，请稍后重试。");
        UUID id = player.getUUID();
        Session s =
                sessions.compute(
                        id,
                        (k, old) ->
                                old == null || old.player != player || old.service != service
                                        ? new Session(service, player)
                                        : old);
        if (s.busy) return fail(src, "请等待上一次操作完成。");
        s.actor = new Player(id, Commands.hasPermission(Commands.LEVEL_ADMINS).test(src));
        s.busy = true;
        try {
            op.execute(s)
                    .whenComplete(
                            (factory, error) ->
                                    src.getServer()
                                            .execute(
                                                    () -> {
                                                        s.busy = false;
                                                        if (sessions.get(id) != s
                                                                || player.hasDisconnected()
                                                                || src.getServer()
                                                                                .getPlayerList()
                                                                                .getPlayer(id)
                                                                        != player) return;
                                                        if (error != null) {
                                                            fail(src, "设施请求未确认，请重新查询目录。");
                                                            return;
                                                        }
                                                        player.openDialog(
                                                                Holder.direct(
                                                                        cn.contribution.ui
                                                                                .DialogLinks
                                                                                .prepare(
                                                                                        player,
                                                                                        factory
                                                                                                .get())));
                                                    }));
        } catch (IllegalArgumentException bad) {
            s.busy = false;
            return fail(src, bad.getMessage());
        } catch (RuntimeException error) {
            s.busy = false;
            return fail(src, "设施操作暂不可用。");
        }
        return 1;
    }

    private static final class Session {
        final LandmarkService service;
        final ServerPlayer player;
        boolean busy;
        Player actor;
        Query query = Query.ALL;
        int page = 1;
        LandmarkDraft draft;
        UUID token;
        long issued;

        Session(LandmarkService service, ServerPlayer player) {
            this.service = service;
            this.player = player;
        }

        Point here() {
            var p = player.blockPosition();
            return new Point(
                    service.server,
                    player.level().dimension().identifier().toString(),
                    p.getX(),
                    p.getY(),
                    p.getZ());
        }

        CompletableFuture<Supplier<Dialog>> list(Query filter, int number) {
            draft = null;
            page = number;
            query = filter;
            return service.list(actor, filter, number)
                    .thenApply(items -> () -> board(items, filter, number));
        }

        CompletableFuture<Supplier<Dialog>> create() {
            draft = new LandmarkDraft(player.getGameProfile().name(), here());
            return now(render(null));
        }

        CompletableFuture<Supplier<Dialog>> select(String action, long id) {
            draft = null;
            return service.view(actor, id)
                    .thenApply(
                            row ->
                                    () -> {
                                        var item = row.orElse(null);
                                        if (item == null)
                                            return message("没有找到该设施，或你无权查看。", 0, page);
                                        if (action.equals("view")) return detail(item, actor, page);

                                        boolean seal =
                                                action.equals("seal")
                                                        || action.equals("legacy_archive")
                                                                && actor.admin()
                                                                && !actor.id().equals(item.owner());
                                        boolean allowed =
                                                switch (action) {
                                                    case "edit" -> item.edit(actor);
                                                    case "delete" -> item.canArchive(actor);
                                                    case "archive", "legacy_archive" ->
                                                            item.canArchive(actor)
                                                                    && item.archived() == 0;
                                                    case "restore" ->
                                                            item.canArchive(actor)
                                                                    && item.archived() != 0;
                                                    case "seal" ->
                                                            actor.admin() && item.archived() != 2;
                                                    default -> false;
                                                };
                                        if (!allowed) return message("没有权限，或设施状态已改变。", id, page);
                                        draft =
                                                new LandmarkDraft(
                                                        item, actor, !action.equals("edit"));
                                        if (action.equals("delete"))
                                            draft.step = LandmarkDraft.Step.DELETE;
                                        if (seal) draft.step = LandmarkDraft.Step.SEAL;
                                        return render(null);
                                    });
        }

        Dialog render(String error) {
            token = UUID.randomUUID();
            issued = System.nanoTime();
            return form(draft, token, page, error);
        }

        boolean valid(String expected) {
            return draft != null
                    && token != null
                    && token.toString().equals(expected)
                    && System.nanoTime() - issued < TimeUnit.MINUTES.toNanos(10);
        }

        CompletableFuture<Supplier<Dialog>> expired() {
            return now(message("表单已失效，切服或超时后请重新打开。", 0, page));
        }

        CompletableFuture<Supplier<Dialog>> submit(String expected, String values) {
            if (!valid(expected)) return expired();
            try {
                draft.next(values, here());
            } catch (IllegalArgumentException bad) {
                return now(render(bad.getMessage()));
            }
            return now(render(null));
        }

        CompletableFuture<Supplier<Dialog>> confirm(String expected) {
            if (!valid(expected)) return expired();
            var d = draft;
            if (d.step != LandmarkDraft.Step.REVIEW
                    && d.step != LandmarkDraft.Step.ARCHIVE
                    && d.step != LandmarkDraft.Step.SEAL
                    && d.step != LandmarkDraft.Step.DELETE) return expired();
            token = null;
            var future =
                    switch (d.step) {
                        case ARCHIVE -> service.archive(actor, d.id, d.revision, d.restore);
                        case DELETE -> service.delete(actor, d.id, d.revision);
                        case SEAL -> service.seal(actor, d.id, d.revision);
                        case REVIEW ->
                                service.save(
                                        actor, d.request, d.id, d.revision, d.details(), d.editors);
                        default -> throw new IllegalStateException("Unexpected form step");
                    };
            return future.thenApply(
                    result ->
                            () -> {
                                if (!result.ok()
                                        && d.step == LandmarkDraft.Step.REVIEW
                                        && result.message().startsWith("未找到共同编辑人")
                                        && d.manage) {
                                    d.step = LandmarkDraft.Step.CREDITS;
                                    return render(result.message());
                                }
                                draft = null;
                                return message(result.message(), result.id(), page);
                            });
        }
    }
}
