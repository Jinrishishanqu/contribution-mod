package cn.contribution.landmark;

import static cn.contribution.landmark.FacilityWorkService.*;
import static cn.contribution.landmark.Landmark.*;

import cn.contribution.command.RequestLimiter;
import cn.contribution.runtime.ContributionRuntime;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

public final class FacilityWorkCommands {
    private FacilityWorkCommands() {}

    private static final Map<UUID, Session> sessions = new HashMap<>();

    public static void forget(UUID id) {
        sessions.remove(id);
    }

    public static void clear() {
        sessions.clear();
    }

    static void attach(LiteralArgumentBuilder<CommandSourceStack> root) {
        for (String cmd : List.of("board", "todo", "reported")) {
            root.then(
                    Commands.literal(cmd)
                            .executes(x -> run(x.getSource(), s -> s.list(cmd, 0, 1)))
                            .then(
                                    Commands.argument(
                                                    "page", IntegerArgumentType.integer(1, 100000))
                                            .executes(
                                                    x ->
                                                            run(
                                                                    x.getSource(),
                                                                    s ->
                                                                            s.list(
                                                                                    cmd,
                                                                                    0,
                                                                                    IntegerArgumentType
                                                                                            .getInteger(
                                                                                                    x,
                                                                                                    "page"))))));
        }
        root.then(
                Commands.literal("repairs")
                        .then(
                                Commands.argument("id", LongArgumentType.longArg(1))
                                        .executes(
                                                x ->
                                                        run(
                                                                x.getSource(),
                                                                s -> s.list("repairs", id(x), 1)))
                                        .then(
                                                Commands.argument(
                                                                "page",
                                                                IntegerArgumentType.integer(
                                                                        1, 100000))
                                                        .executes(
                                                                x ->
                                                                        run(
                                                                                x.getSource(),
                                                                                s ->
                                                                                        s.list(
                                                                                                "repairs",
                                                                                                id(
                                                                                                        x),
                                                                                                IntegerArgumentType
                                                                                                        .getInteger(
                                                                                                                x,
                                                                                                                "page")))))));
        root.then(
                Commands.literal("repair")
                        .then(
                                Commands.argument("id", LongArgumentType.longArg(1))
                                        .executes(x -> run(x.getSource(), s -> s.repair(id(x))))));
        root.then(Commands.literal("announce").executes(x -> run(x.getSource(), Session::compose)));
        root.then(
                Commands.literal("bulletin")
                        .then(
                                Commands.argument("post", LongArgumentType.longArg(1))
                                        .executes(
                                                x ->
                                                        run(
                                                                x.getSource(),
                                                                s ->
                                                                        s.bulletin(
                                                                                LongArgumentType
                                                                                        .getLong(
                                                                                                x,
                                                                                                "post"))))));
        root.then(
                Commands.literal("ticket")
                        .then(
                                Commands.argument("ticket", LongArgumentType.longArg(1))
                                        .executes(
                                                x ->
                                                        run(
                                                                x.getSource(),
                                                                s ->
                                                                        s.ticket(
                                                                                LongArgumentType
                                                                                        .getLong(
                                                                                                x,
                                                                                                "ticket"))))));
        root.then(
                Commands.literal("worksend")
                        .then(
                                Commands.argument("token", StringArgumentType.word())
                                        .then(
                                                Commands.argument(
                                                                "fields",
                                                                StringArgumentType.greedyString())
                                                        .executes(
                                                                x ->
                                                                        run(
                                                                                x.getSource(),
                                                                                s ->
                                                                                        s.send(
                                                                                                StringArgumentType
                                                                                                        .getString(
                                                                                                                x,
                                                                                                                "token"),
                                                                                                StringArgumentType
                                                                                                        .getString(
                                                                                                                x,
                                                                                                                "fields")))))));
    }

    private static long id(CommandContext<CommandSourceStack> x) {
        return LongArgumentType.getLong(x, "id");
    }

    private interface Operation {
        CompletableFuture<Supplier<Dialog>> perform(Session session);
    }

    private static int fail(CommandSourceStack src, String message) {
        src.sendFailure(Component.literal(message));
        return 0;
    }

    private static int run(CommandSourceStack src, Operation action) {
        var player = src.getPlayer();
        if (player == null) return fail(src, "请在游戏内打开设施管理。");
        var service = ContributionRuntime.facilityWork();
        if (service == null) return fail(src, "设施管理暂未就绪。");
        if (!RequestLimiter.allow(src)) return fail(src, "操作过快，请稍后重试。");
        UUID id = player.getUUID();
        var session =
                sessions.compute(
                        id,
                        (key, old) ->
                                old == null || old.player != player || old.service != service
                                        ? new Session(player, service)
                                        : old);
        if (session.busy) return fail(src, "请等待上次操作完成。");
        session.busy = true;
        session.actor = new Player(id, Commands.hasPermission(Commands.LEVEL_ADMINS).test(src));
        try {
            action.perform(session)
                    .whenComplete(
                            (dialog, error) ->
                                    src.getServer()
                                            .execute(
                                                    () -> {
                                                        session.busy = false;
                                                        if (sessions.get(id) != session
                                                                || player.hasDisconnected()
                                                                || src.getServer()
                                                                                .getPlayerList()
                                                                                .getPlayer(id)
                                                                        != player) return;
                                                        session.form = null;
                                                        if (error != null) {
                                                            cn.contribution.ContributionMod.LOGGER
                                                                    .warn(
                                                                            "Facility work request"
                                                                                    + " failed",
                                                                            error);
                                                            fail(src, "操作结果未确认，请刷新设施管理。");
                                                            return;
                                                        }
                                                        player.openDialog(
                                                                Holder.direct(
                                                                        cn.contribution.ui
                                                                                .DialogLinks
                                                                                .prepare(
                                                                                        player,
                                                                                        dialog
                                                                                                .get())));
                                                    }));
            return 1;
        } catch (IllegalArgumentException error) {
            session.busy = false;
            return fail(src, error.getMessage());
        } catch (RuntimeException error) {
            session.busy = false;
            return fail(src, "操作暂不可用，请稍后再试。");
        }
    }

    private enum Action {
        POST,
        REPORT,
        FINISH,
        WITHDRAW
    }

    private record Form(
            UUID token, Action action, long facility, long revision, long number, long opened) {}

    /** Only page construction on the server thread issues a one-use credential. */
    private static final class Session {
        final ServerPlayer player;
        final FacilityWorkService service;
        boolean busy;
        Player actor;
        Form form;

        Session(ServerPlayer player, FacilityWorkService service) {
            this.player = player;
            this.service = service;
        }

        UUID allow(Action action, long facility, long revision, long number) {
            form =
                    new Form(
                            UUID.randomUUID(),
                            action,
                            facility,
                            revision,
                            number,
                            System.nanoTime());
            return form.token();
        }

        CompletableFuture<Supplier<Dialog>> list(String cmd, long facility, int page) {
            if (cmd.equals("board"))
                return service.board(page)
                        .thenApply(rows -> () -> FacilityWorkDialogs.announcements(rows, page));
            var kind = ListKind.valueOf(cmd.toUpperCase(Locale.ROOT));
            return service.tickets(actor, kind, facility, page)
                    .thenApply(rows -> () -> FacilityWorkDialogs.repairs(rows, kind, page));
        }

        CompletableFuture<Supplier<Dialog>> compose() {
            return CompletableFuture.completedFuture(
                    () -> FacilityWorkDialogs.compose(allow(Action.POST, 0, 0, 0)));
        }

        CompletableFuture<Supplier<Dialog>> repair(long id) {
            return ContributionRuntime.landmarks()
                    .view(actor, id)
                    .thenApply(
                            found ->
                                    () -> {
                                        var item = found.orElse(null);
                                        if (item == null || item.archived() != 0)
                                            return FacilityWorkDialogs.result("该设施不存在或无法报修。", "");
                                        return FacilityWorkDialogs.request(
                                                item,
                                                allow(
                                                        Action.REPORT,
                                                        item.id(),
                                                        item.revision(),
                                                        0));
                                    });
        }

        CompletableFuture<Supplier<Dialog>> bulletin(long id) {
            return service.bulletin(id)
                    .thenApply(
                            row ->
                                    () ->
                                            FacilityWorkDialogs.announcement(
                                                    row,
                                                    row != null && row.canRemove(actor)
                                                            ? allow(Action.WITHDRAW, 0, 0, id)
                                                            : null));
        }

        CompletableFuture<Supplier<Dialog>> ticket(long id) {
            return service.ticket(actor, id)
                    .thenApply(
                            row ->
                                    () ->
                                            FacilityWorkDialogs.detail(
                                                    row,
                                                    row != null && row.canFinish(actor)
                                                            ? allow(
                                                                    Action.FINISH,
                                                                    row.facility(),
                                                                    row.revision(),
                                                                    id)
                                                            : null));
        }

        CompletableFuture<Supplier<Dialog>> send(String key, String fields) {
            var f = form;
            if (f == null
                    || !f.token().toString().equals(key)
                    || System.nanoTime() - f.opened() > TimeUnit.MINUTES.toNanos(10))
                throw new IllegalArgumentException("操作已失效，请重新打开。");
            form = null;
            String[] values = fields.split("\\|", -1);
            if (f.action() == Action.POST || f.action() == Action.REPORT) {
                if (values.length != (f.action() == Action.POST ? 2 : 3)
                        || !values[values.length - 1].equals("."))
                    throw new IllegalArgumentException("请重新填写表单，不可包含竖线。");
            } else if (!fields.equals("confirm")) throw new IllegalArgumentException("请通过原页面确认。");
            var task =
                    switch (f.action()) {
                        case POST -> service.post(actor.id(), values[0]);
                        case REPORT ->
                                service.report(
                                        actor.id(),
                                        f.facility(),
                                        f.revision(),
                                        values[0],
                                        values[1]);
                        case FINISH ->
                                service.complete(
                                        actor.id(), f.facility(), f.revision(), f.number());
                        case WITHDRAW -> service.withdraw(actor, f.number());
                    };
            return task.thenApply(
                    result ->
                            () -> {
                                String back =
                                        switch (f.action()) {
                                            case POST, WITHDRAW -> "board";
                                            case REPORT ->
                                                    result.ok()
                                                            ? "ticket " + result.id()
                                                            : "repairs " + f.facility();
                                            case FINISH -> "todo";
                                        };
                                return FacilityWorkDialogs.result(result.message(), back);
                            });
        }
    }
}
