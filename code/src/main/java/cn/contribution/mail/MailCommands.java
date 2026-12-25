package cn.contribution.mail;

import static cn.contribution.mail.MailService.*;

import static com.mojang.brigadier.arguments.LongArgumentType.getLong;
import static com.mojang.brigadier.arguments.StringArgumentType.getString;

import static net.minecraft.commands.Commands.*;

import cn.contribution.runtime.ContributionRuntime;
import cn.contribution.ui.CommunityDialogs;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.*;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.dialog.Dialog;

import java.util.*;
import java.util.concurrent.*;

public final class MailCommands {
    private MailCommands() {}

    private record Session(UUID token, long created, boolean broadcast, Draft draft) {}

    private static final Map<UUID, Session> sessions = new ConcurrentHashMap<>();

    public static void clear() {
        sessions.clear();
    }

    public static void forget(UUID id) {
        sessions.remove(id);
        if (ContributionRuntime.mail() != null) ContributionRuntime.mail().forget(id);
    }

    private static boolean admin(CommandSourceStack s) {
        return Commands.hasPermission(Commands.LEVEL_ADMINS).test(s);
    }

    private static int list(CommandSourceStack src, String filter, int page) {
        boolean elevated = CommunityDialogs.adminUi(src);
        return CommunityDialogs.run(
                src,
                elevated,
                () -> {
                    return ContributionRuntime.mail()
                            .page(src.getPlayer().getUUID(), filter, page)
                            .thenApply(r -> MailDialogs.list(r, filter, page, elevated));
                });
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = literal("mail").executes(x -> list(x.getSource(), "inbox", 1));
        for (String k : TABS.keySet()) {
            root.then(
                    literal(k)
                            .executes(x -> list(x.getSource(), k, 1))
                            .then(
                                    argument("page", IntegerArgumentType.integer(1, 100000))
                                            .executes(
                                                    x ->
                                                            list(
                                                                    x.getSource(),
                                                                    k,
                                                                    IntegerArgumentType.getInteger(
                                                                            x, "page")))));
        }
        root.then(
                literal("folders")
                        .executes(
                                x -> {
                                    var s = x.getSource();
                                    boolean elevated = CommunityDialogs.adminUi(s);
                                    return CommunityDialogs.run(
                                            s,
                                            elevated,
                                            () -> {
                                                return ContributionRuntime.mail()
                                                        .page(s.getPlayer().getUUID(), "inbox", 1)
                                                        .thenApply(
                                                                r ->
                                                                        MailDialogs.folders(
                                                                                r.accepts(),
                                                                                elevated));
                                            });
                                }));
        root.then(
                literal("view")
                        .then(
                                argument("id", LongArgumentType.longArg(1))
                                        .executes(x -> open(x, "inbox", 1))
                                        .then(
                                                argument("folder", StringArgumentType.word())
                                                        .then(
                                                                argument(
                                                                                "page",
                                                                                IntegerArgumentType
                                                                                        .integer(
                                                                                                1,
                                                                                                100000))
                                                                        .executes(
                                                                                x ->
                                                                                        open(
                                                                                                x,
                                                                                                getString(
                                                                                                        x,
                                                                                                        "folder"),
                                                                                                IntegerArgumentType
                                                                                                        .getInteger(
                                                                                                                x,
                                                                                                                "page")))))));
        root.then(
                literal("write")
                        .executes(x -> compose(x.getSource(), false, "", 0))
                        .then(
                                argument("player", StringArgumentType.word())
                                        .suggests(
                                                (x, b) ->
                                                        net.minecraft.commands
                                                                .SharedSuggestionProvider.suggest(
                                                                x.getSource()
                                                                        .getOnlinePlayerNames(),
                                                                b))
                                        .executes(
                                                x ->
                                                        compose(
                                                                x.getSource(),
                                                                false,
                                                                getString(x, "player"),
                                                                0))));
        root.then(
                literal("reply")
                        .then(
                                argument("id", LongArgumentType.longArg(1))
                                        .executes(
                                                x ->
                                                        compose(
                                                                x.getSource(),
                                                                false,
                                                                "",
                                                                getLong(x, "id")))));
        root.then(
                literal("admin")
                        .requires(MailCommands::admin)
                        .then(literal("new").executes(x -> compose(x.getSource(), true, "", 0))));
        root.then(
                literal("prepare")
                        .then(
                                argument("token", StringArgumentType.word())
                                        .then(
                                                argument(
                                                                "fields",
                                                                StringArgumentType.greedyString())
                                                        .executes(x -> post(x, "prepare")))));
        for (String k : List.of("revise", "confirm"))
            root.then(
                    literal(k)
                            .then(
                                    argument("token", StringArgumentType.word())
                                            .executes(x -> post(x, k))));
        for (String k : List.of("file", "restore", "readall"))
            root.then(
                    literal(k)
                            .then(
                                    argument("id", LongArgumentType.longArg(1))
                                            .executes(
                                                    x -> {
                                                        var src = x.getSource();
                                                        return CommunityDialogs.run(
                                                                src,
                                                                () -> {
                                                                    var svc =
                                                                            ContributionRuntime
                                                                                    .mail();
                                                                    var who =
                                                                            src.getPlayer()
                                                                                    .getUUID();
                                                                    long id = getLong(x, "id");
                                                                    return (k.equals("readall")
                                                                                    ? svc.readAll(
                                                                                            who, id)
                                                                                    : svc.file(
                                                                                            who,
                                                                                            id,
                                                                                            k
                                                                                                    .equals(
                                                                                                            "file")))
                                                                            .thenApply(
                                                                                    r ->
                                                                                            MailDialogs
                                                                                                    .note(
                                                                                                            r
                                                                                                                    .text(),
                                                                                                            "mail"));
                                                                });
                                                    })));
        var accept = literal("accept");
        for (String k : List.of("on", "off"))
            accept.then(
                    literal(k)
                            .executes(
                                    x -> {
                                        var s = x.getSource();
                                        return CommunityDialogs.run(
                                                s,
                                                () ->
                                                        ContributionRuntime.mail()
                                                                .accept(
                                                                        s.getPlayer().getUUID(),
                                                                        k.equals("on"))
                                                                .thenApply(
                                                                        r ->
                                                                                MailDialogs.note(
                                                                                        r.text(),
                                                                                        "mail folders")));
                                    }));
        dispatcher.register(root.then(accept));
    }

    private static int open(CommandContext<CommandSourceStack> x, String filter, int page) {
        var s = x.getSource();
        return CommunityDialogs.run(
                s,
                () ->
                        ContributionRuntime.mail()
                                .open(s.getPlayer().getUUID(), getLong(x, "id"))
                                .thenApply(
                                        l ->
                                                MailDialogs.detail(
                                                        l,
                                                        TABS.containsKey(filter) ? filter : "inbox",
                                                        page)));
    }

    private static Session fresh(boolean all) {
        return new Session(UUID.randomUUID(), System.nanoTime(), all, null);
    }

    private static int compose(CommandSourceStack s, boolean broadcast, String name, long reply) {
        return CommunityDialogs.run(
                s,
                broadcast,
                () -> {
                    var viewer = s.getPlayer().getUUID();
                    var session = fresh(broadcast);
                    sessions.put(viewer, session);
                    if (reply > 0)
                        return ContributionRuntime.mail()
                                .reply(viewer, reply)
                                .thenApply(
                                        r ->
                                                r == null
                                                        ? MailDialogs.note("无法回信", "mail")
                                                        : MailDialogs.write(
                                                                session.token,
                                                                false,
                                                                r.name(),
                                                                "回信",
                                                                "",
                                                                ""));
                    return CompletableFuture.completedFuture(
                            MailDialogs.write(
                                    session.token,
                                    broadcast,
                                    name.matches("[A-Za-z0-9_]{1,16}") ? name : "",
                                    "",
                                    "",
                                    ""));
                });
    }

    private static CompletableFuture<Dialog> expired() {
        return CompletableFuture.completedFuture(MailDialogs.note("草稿已过期或权限已改变，请重新写信", "mail"));
    }

    private static int post(CommandContext<CommandSourceStack> x, String step) {
        var s = x.getSource();
        var draftSession = s.getPlayer() == null ? null : sessions.get(s.getPlayer().getUUID());
        return CommunityDialogs.run(
                s,
                draftSession != null && draftSession.broadcast,
                () -> {
                    UUID viewer = s.getPlayer().getUUID();
                    boolean elevated = CommunityDialogs.adminUi(s);
                    var state = sessions.get(viewer);
                    if (state == null
                            || !state.token.toString().equals(getString(x, "token"))
                            || state.broadcast && !elevated
                            || System.nanoTime() - state.created > TimeUnit.MINUTES.toNanos(5))
                        return expired();
                    var svc = ContributionRuntime.mail();
                    if (step.equals("prepare")) {
                        if (state.draft != null) return expired();
                        String[] fields = getString(x, "fields").split("\\|", -1);
                        if (fields.length != 4
                                || !fields[3].equals(".")
                                || !MailService.valid(fields[1], fields[2]))
                            return CompletableFuture.completedFuture(
                                    MailDialogs.write(
                                            state.token,
                                            state.broadcast,
                                            fields.length == 4
                                                            && fields[0].matches(
                                                                    "[A-Za-z0-9_]{1,16}")
                                                    ? fields[0]
                                                    : "",
                                            fields.length == 4
                                                            && cn.contribution.profile
                                                                    .ProfileService.printable(
                                                                    fields[1], 32)
                                                    ? fields[1]
                                                    : "",
                                            fields.length == 4
                                                            && cn.contribution.profile
                                                                    .ProfileService.printable(
                                                                    fields[2], 140)
                                                    ? fields[2]
                                                    : "",
                                            "请检查长度、空白或竖线"));
                        String name = fields[0].strip(),
                                title = fields[1].strip(),
                                body = fields[2].strip();
                        return (state.broadcast
                                        ? CompletableFuture
                                                .<cn.contribution.profile.ProfileService.Member>
                                                        completedFuture(null)
                                        : svc.address(name))
                                .thenApply(
                                        target -> {
                                            if (!state.broadcast
                                                    && (target == null
                                                            || target.id().equals(viewer)))
                                                return MailDialogs.write(
                                                        state.token,
                                                        false,
                                                        "",
                                                        title,
                                                        body,
                                                        "请填写其他玩家已有账户的完整名称");
                                            var draft =
                                                    new Draft(
                                                            UUID.randomUUID(),
                                                            viewer,
                                                            target,
                                                            title,
                                                            body,
                                                            state.broadcast);
                                            var revised =
                                                    new Session(
                                                            draft.token(),
                                                            state.created,
                                                            state.broadcast,
                                                            draft);
                                            if (!sessions.replace(viewer, state, revised))
                                                return MailDialogs.note("草稿已过期", "mail");
                                            return MailDialogs.review(draft, "");
                                        });
                    }
                    var draft = state.draft;
                    if (draft == null) return expired();
                    if (step.equals("revise")) {
                        var next = fresh(state.broadcast);
                        sessions.put(viewer, next);
                        return CompletableFuture.completedFuture(
                                MailDialogs.write(
                                        next.token,
                                        state.broadcast,
                                        state.broadcast ? "" : draft.target().name(),
                                        draft.subject(),
                                        draft.body(),
                                        ""));
                    }
                    return svc.deliver(viewer, elevated, draft)
                            .thenApply(
                                    result -> {
                                        if (!result.ok())
                                            return MailDialogs.review(draft, result.text());
                                        sessions.remove(viewer, state);
                                        return MailDialogs.note(
                                                result.text(),
                                                state.broadcast ? "mail" : "mail sent");
                                    });
                });
    }
}
