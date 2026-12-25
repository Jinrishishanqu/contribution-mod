package cn.contribution.event;

import static cn.contribution.event.EventModel.*;

import static com.mojang.brigadier.arguments.LongArgumentType.getLong;

import static net.minecraft.commands.Commands.*;

import cn.contribution.runtime.ContributionRuntime;
import cn.contribution.ui.CommunityDialogs;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.*;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import java.util.*;
import java.util.concurrent.*;

public final class EventCommands {
    private EventCommands() {}

    private static final Map<UUID, Draft> drafts = new ConcurrentHashMap<>();

    record Draft(
            UUID token,
            long id,
            long revision,
            Place base,
            boolean cancel,
            long opened,
            Event initial) {
        boolean valid(String key, long now) {
            return token.toString().equals(key) && now - opened < TimeUnit.MINUTES.toNanos(10);
        }
    }

    public static void forget(UUID id) {
        drafts.remove(id);
    }

    public static void clear() {
        drafts.clear();
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = literal("event").executes(x -> list(x.getSource(), ListKind.UPCOMING, 1));
        root.then(literal("help").executes(x -> help(x.getSource())));
        for (var scope : ListKind.values()) {
            String key = scope.name().toLowerCase(Locale.ROOT);
            root.then(
                    literal(key)
                            .executes(x -> list(x.getSource(), scope, 1))
                            .then(
                                    argument("page", IntegerArgumentType.integer(1, 100000))
                                            .executes(
                                                    x ->
                                                            list(
                                                                    x.getSource(),
                                                                    scope,
                                                                    IntegerArgumentType.getInteger(
                                                                            x, "page")))));
        }
        root.then(
                literal("view")
                        .then(
                                argument("id", LongArgumentType.longArg(1))
                                        .executes(
                                                x -> detail(x.getSource(), getLong(x, "id"), 0))));
        root.then(
                literal("guests")
                        .then(
                                argument("id", LongArgumentType.longArg(1))
                                        .executes(x -> detail(x.getSource(), getLong(x, "id"), 1))
                                        .then(
                                                argument("page", IntegerArgumentType.integer(1, 8))
                                                        .executes(
                                                                x ->
                                                                        detail(
                                                                                x.getSource(),
                                                                                getLong(x, "id"),
                                                                                IntegerArgumentType
                                                                                        .getInteger(
                                                                                                x,
                                                                                                "page"))))));
        for (var op : Action.values()) {
            root.then(
                    literal(op.name().toLowerCase(Locale.ROOT))
                            .then(
                                    argument("id", LongArgumentType.longArg(1))
                                            .then(
                                                    argument(
                                                                    "revision",
                                                                    LongArgumentType.longArg(1))
                                                            .executes(x -> participate(x, op)))));
        }
        root.then(
                literal("admin")
                        .requires(EventCommands::admin)
                        .then(literal("new").executes(x -> prepare(x.getSource(), 0, false)))
                        .then(
                                literal("edit")
                                        .then(
                                                argument("id", LongArgumentType.longArg(1))
                                                        .executes(
                                                                x ->
                                                                        prepare(
                                                                                x.getSource(),
                                                                                getLong(x, "id"),
                                                                                false))))
                        .then(
                                literal("cancel")
                                        .then(
                                                argument("id", LongArgumentType.longArg(1))
                                                        .executes(
                                                                x ->
                                                                        prepare(
                                                                                x.getSource(),
                                                                                getLong(x, "id"),
                                                                                true))))
                        .then(
                                literal("submit")
                                        .then(
                                                argument("token", StringArgumentType.word())
                                                        .then(
                                                                argument(
                                                                                "values",
                                                                                StringArgumentType
                                                                                        .greedyString())
                                                                        .executes(
                                                                                x ->
                                                                                        send(
                                                                                                x
                                                                                                        .getSource(),
                                                                                                StringArgumentType
                                                                                                        .getString(
                                                                                                                x,
                                                                                                                "token"),
                                                                                                StringArgumentType
                                                                                                        .getString(
                                                                                                                x,
                                                                                                                "values")))))));
        dispatcher.register(root);
    }

    private static boolean admin(CommandSourceStack src) {
        return Commands.hasPermission(Commands.LEVEL_ADMINS).test(src);
    }

    private static int help(CommandSourceStack src) {
        src.sendSuccess(
                () ->
                        Component.literal(
                                "活动中心  /event\n"
                                        + "我的报名  /event mine\n"
                                        + "往期活动  /event history\n"
                                        + "活动详情  /event view <编号>\n"
                                        + "报名后，在活动期间到集合点 32 格内签到。"
                                        + (CommunityDialogs.adminUi(src)
                                                ? "\n管理员  /event admin new、edit <编号>、cancel <编号>"
                                                : "")),
                false);
        return 1;
    }

    private static EventService service() {
        return ContributionRuntime.events();
    }

    private static Actor actor(CommandSourceStack src) {
        var p = src.getPlayer();
        var b = p.blockPosition();
        var here =
                new Place(
                        service().server,
                        p.level().dimension().identifier().toString(),
                        b.getX(),
                        b.getY(),
                        b.getZ());
        return new Actor(p.getUUID(), CommunityDialogs.adminUi(src), here);
    }

    private static int list(CommandSourceStack src, ListKind kind, int index) {
        return CommunityDialogs.run(
                src,
                CommunityDialogs.adminUi(src),
                () -> {
                    var user = actor(src);
                    return service()
                            .list(user.id(), kind, index)
                            .thenApply(p -> EventDialogs.list(p, user.admin()));
                });
    }

    private static int detail(CommandSourceStack src, long id, int page) {
        return CommunityDialogs.run(
                src,
                CommunityDialogs.adminUi(src),
                () -> {
                    var user = actor(src);
                    return service()
                            .detail(id)
                            .thenApply(
                                    d -> {
                                        if (d == null)
                                            return EventDialogs.message(fail(0, "活动不存在"));
                                        return page == 0
                                                ? EventDialogs.detail(d, user)
                                                : EventDialogs.guests(d, page);
                                    });
                });
    }

    private static int participate(CommandContext<CommandSourceStack> x, Action op) {
        var src = x.getSource();
        return CommunityDialogs.run(
                src,
                () ->
                        service()
                                .participate(
                                        actor(src), getLong(x, "id"), getLong(x, "revision"), op)
                                .thenApply(EventDialogs::message));
    }

    private static int prepare(CommandSourceStack src, long id, boolean cancel) {
        if (!admin(src)) return 0;
        return CommunityDialogs.runAdmin(
                src,
                () -> {
                    var user = actor(src);
                    var token = UUID.randomUUID();
                    var first =
                            new Draft(token, id, 0, user.here(), cancel, System.nanoTime(), null);
                    drafts.put(user.id(), first);
                    if (id == 0)
                        return CompletableFuture.completedFuture(
                                EventDialogs.form(token, null, user.here(), null, ""));
                    return service()
                            .detail(id)
                            .thenApply(
                                    d -> {
                                        if (d == null
                                                || !d.event().active(d.now())
                                                || (!cancel
                                                        && d.now() >= d.event().plan().start())) {
                                            drafts.remove(user.id(), first);
                                            return EventDialogs.message(
                                                    fail(id, "活动不存在或当前状态不允许此操作"));
                                        }
                                        var item = d.event();
                                        var bound =
                                                new Draft(
                                                        token,
                                                        id,
                                                        item.revision(),
                                                        item.plan().place(),
                                                        cancel,
                                                        first.opened(),
                                                        item);
                                        drafts.replace(user.id(), first, bound);
                                        return cancel
                                                ? EventDialogs.cancel(token, d)
                                                : EventDialogs.form(
                                                        token, item, item.plan().place(), null, "");
                                    });
                });
    }

    private static int send(CommandSourceStack src, String token, String text) {
        if (!admin(src)) return 0;
        return CommunityDialogs.runAdmin(
                src,
                () -> {
                    var user = actor(src);
                    var draft = drafts.get(user.id());
                    if (draft == null
                            || !draft.valid(token, System.nanoTime())
                            || !drafts.remove(user.id(), draft))
                        return CompletableFuture.completedFuture(
                                EventDialogs.message(fail(0, "操作已失效，请重新打开")));
                    if (draft.cancel) {
                        if (!text.equals("confirm"))
                            return CompletableFuture.completedFuture(
                                    EventDialogs.message(fail(draft.id, "取消操作无效")));
                        return service()
                                .cancel(user, draft.id, draft.revision)
                                .thenApply(EventDialogs::message);
                    }
                    var retry =
                            new Draft(
                                    UUID.randomUUID(),
                                    draft.id,
                                    draft.revision,
                                    draft.base,
                                    false,
                                    System.nanoTime(),
                                    draft.initial);
                    drafts.put(user.id(), retry);
                    Plan plan;
                    try {
                        plan = parse(text, draft.base, user.here());
                    } catch (IllegalArgumentException e) {
                        var fields = EventDialogs.retryFields(text);
                        if (fields != null)
                            return CompletableFuture.completedFuture(
                                    EventDialogs.form(
                                            retry.token,
                                            retry.initial,
                                            retry.base,
                                            fields,
                                            e.getMessage()));
                        drafts.remove(user.id(), retry);
                        return CompletableFuture.completedFuture(
                                EventDialogs.message(fail(draft.id, e.getMessage())));
                    }
                    return service()
                            .save(user, draft.id, draft.revision, draft.token, plan)
                            .thenApply(
                                    r -> {
                                        var fields = EventDialogs.retryFields(text);
                                        if (r.retryable() && fields != null)
                                            return EventDialogs.form(
                                                    retry.token,
                                                    retry.initial,
                                                    retry.base,
                                                    fields,
                                                    r.message());
                                        drafts.remove(user.id(), retry);
                                        return EventDialogs.message(r);
                                    });
                });
    }
}
