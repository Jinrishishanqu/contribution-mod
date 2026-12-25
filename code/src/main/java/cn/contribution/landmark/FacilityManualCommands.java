package cn.contribution.landmark;

import static cn.contribution.landmark.FacilityManual.*;
import static cn.contribution.landmark.Landmark.*;

import static com.mojang.brigadier.arguments.IntegerArgumentType.*;
import static com.mojang.brigadier.arguments.LongArgumentType.*;
import static com.mojang.brigadier.arguments.StringArgumentType.*;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

import cn.contribution.command.RequestLimiter;
import cn.contribution.runtime.ContributionRuntime;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;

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

/** Every mutable form belongs to one player connection and expires after ten minutes. */
public final class FacilityManualCommands {
    private FacilityManualCommands() {}

    private static final Map<UUID, Session> sessions = new HashMap<>();

    public static void forget(UUID id) {
        sessions.remove(id);
    }

    public static void clear() {
        sessions.clear();
    }

    static void attach(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(
                literal("lookup")
                        .executes(
                                x ->
                                        run(
                                                x.getSource(),
                                                s -> now(FacilityManualDialogs.search(s.query))))
                        .then(
                                argument("item", greedyString())
                                        .executes(
                                                x ->
                                                        run(
                                                                x.getSource(),
                                                                s ->
                                                                        s.lookup(
                                                                                getString(
                                                                                        x, "item"),
                                                                                1)))));
        root.then(
                literal("matches")
                        .then(
                                argument("page", integer(1, 1000000))
                                        .executes(
                                                x ->
                                                        run(
                                                                x.getSource(),
                                                                s ->
                                                                        s.lookup(
                                                                                s.query,
                                                                                getInteger(
                                                                                        x,
                                                                                        "page"))))));
        root.then(literal("held").executes(x -> run(x.getSource(), s -> s.lookup(s.held(), 1))));
        var manual =
                argument("id", longArg(1))
                        .executes(
                                x ->
                                        run(
                                                x.getSource(),
                                                s -> s.open(getLong(x, "id"), null, false)));
        manual.then(
                argument("chapter", word())
                        .suggests(
                                (ctx, b) -> {
                                    for (var ch : Chapter.values())
                                        if (ch.key().startsWith(b.getRemaining()))
                                            b.suggest(ch.key());
                                    return b.buildFuture();
                                })
                        .executes(
                                x ->
                                        run(
                                                x.getSource(),
                                                s ->
                                                        s.open(
                                                                getLong(x, "id"),
                                                                Chapter.parse(
                                                                        getString(x, "chapter")),
                                                                false))));
        root.then(literal("manual").then(manual));
        var notes =
                argument("id", longArg(1))
                        .executes(x -> run(x.getSource(), s -> s.notes(getLong(x, "id"), 1)));
        notes.then(
                argument("page", integer(1, 1000000))
                        .executes(
                                x ->
                                        run(
                                                x.getSource(),
                                                s ->
                                                        s.notes(
                                                                getLong(x, "id"),
                                                                getInteger(x, "page")))));
        root.then(literal("notes").then(notes));
        root.then(
                literal("write")
                        .then(
                                argument("id", longArg(1))
                                        .executes(
                                                x ->
                                                        run(
                                                                x.getSource(),
                                                                s ->
                                                                        s.open(
                                                                                getLong(x, "id"),
                                                                                null,
                                                                                true)))));
        root.then(
                literal("withdraw")
                        .then(
                                argument("note", longArg(1))
                                        .executes(
                                                x ->
                                                        run(
                                                                x.getSource(),
                                                                s ->
                                                                        s.confirm(
                                                                                getLong(
                                                                                        x,
                                                                                        "note"))))));
        var token = argument("token", word());
        token.then(
                argument("values", greedyString())
                        .executes(
                                x ->
                                        run(
                                                x.getSource(),
                                                s ->
                                                        s.submit(
                                                                getString(x, "token"),
                                                                getString(x, "values")))));
        root.then(literal("mform").then(token));
    }

    private interface Operation {
        CompletableFuture<Supplier<Dialog>> run(Session session);
    }

    private interface Submission {
        CompletableFuture<Supplier<Dialog>> apply(String payload);
    }

    private static CompletableFuture<Supplier<Dialog>> now(Dialog dialog) {
        return CompletableFuture.completedFuture(() -> dialog);
    }

    private static int fail(CommandSourceStack src, String error) {
        src.sendFailure(Component.literal(error));
        return 0;
    }

    private static int run(CommandSourceStack src, Operation action) {
        var player = src.getPlayer();
        if (player == null) return fail(src, "请在游戏内打开设施管理。");
        var service = ContributionRuntime.facilityManual();
        if (service == null) return fail(src, "设施服务尚未启动。");
        if (!RequestLimiter.allow(src)) return fail(src, "操作过快，请稍后重试。");
        var id = player.getUUID();
        var s =
                sessions.compute(
                        id,
                        (key, old) ->
                                old != null && old.player == player && old.service == service
                                        ? old
                                        : new Session(player, service));
        if (s.busy) return fail(src, "请等待上一项操作完成。");
        s.actor = new Player(id, Commands.hasPermission(Commands.LEVEL_ADMINS).test(src));
        s.busy = true;
        try {
            action.run(s)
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
                                                            cn.contribution.ContributionMod.LOGGER
                                                                    .warn(
                                                                            "Facility manual"
                                                                                + " request failed",
                                                                            error);
                                                            fail(src, "操作结果未确认，请先重新查看。");
                                                        } else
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
        } catch (RuntimeException failed) {
            s.busy = false;
            return fail(src, "设施操作暂不可用。");
        }
        return 1;
    }

    static List<String> parse(String raw, String action, int size) {
        var parts = raw.split("\\|", -1);
        if (parts.length != size + 2 || !parts[0].equals(action) || !parts[size + 1].equals("."))
            throw new IllegalArgumentException("表单内容不完整，请重新填写并避免输入竖线。");
        return List.of(parts).subList(1, size + 1);
    }

    private static final class Session {
        final ServerPlayer player;
        final FacilityManualService service;
        Player actor;
        boolean busy;
        String query = "";
        Notes shown;
        long issued;
        UUID token;
        Submission pending;

        Session(ServerPlayer player, FacilityManualService service) {
            this.player = player;
            this.service = service;
        }

        UUID issue(Submission next) {
            token = UUID.randomUUID();
            pending = next;
            issued = System.nanoTime();
            return token;
        }

        CompletableFuture<Supplier<Dialog>> submit(String expected, String values) {
            if (pending == null
                    || !token.toString().equals(expected)
                    || System.nanoTime() - issued >= TimeUnit.MINUTES.toNanos(10))
                return now(FacilityManualDialogs.unavailable("表单已失效，请重新打开。"));
            var action = pending;
            pending = null;
            return action.apply(values);
        }

        String held() {
            var hand = player.getMainHandItem();
            if (hand.isEmpty()) throw new IllegalArgumentException("请先将要查找的物品拿在主手。");
            return net.minecraft.core.registries.BuiltInRegistries.ITEM
                    .getKey(hand.getItem())
                    .toString();
        }

        CompletableFuture<Supplier<Dialog>> lookup(String word, int number) {
            pending = null;
            if (word.isBlank()) return now(FacilityManualDialogs.search(""));
            return service.lookup(word, number)
                    .thenApply(
                            results ->
                                    () -> {
                                        query = results.keyword();
                                        return FacilityManualDialogs.results(results, number);
                                    });
        }

        CompletableFuture<Supplier<Dialog>> notes(long id, int number) {
            pending = null;
            shown = null;
            return service.notes(actor, id, number)
                    .thenApply(
                            result ->
                                    () -> {
                                        shown = result.orElse(null);
                                        return shown == null
                                                ? FacilityManualDialogs.unavailable("找不到该设施。")
                                                : FacilityManualDialogs.notes(shown, actor, number);
                                    });
        }

        CompletableFuture<Supplier<Dialog>> open(long id, Chapter chapter, boolean write) {
            pending = null;
            return service.manual(actor, id)
                    .thenApply(
                            result ->
                                    () -> {
                                        var manual = result.orElse(null);
                                        if (manual == null)
                                            return FacilityManualDialogs.unavailable("找不到该设施。");
                                        var item = manual.item();
                                        if (write) {
                                            if (item.archived() != 0)
                                                return FacilityManualDialogs.unavailable(
                                                        "历史存档只供查阅。");
                                            var key =
                                                    issue(
                                                            payload ->
                                                                    done(
                                                                            service.add(
                                                                                    actor,
                                                                                    item,
                                                                                    parse(
                                                                                                    payload,
                                                                                                    "post",
                                                                                                    1)
                                                                                            .getFirst()),
                                                                            true));
                                            return FacilityManualDialogs.write(item, key);
                                        }
                                        if (chapter == null)
                                            return FacilityManualDialogs.read(manual, actor);
                                        if (!item.edit(actor))
                                            return FacilityManualDialogs.unavailable("此设施不可编辑。");
                                        return edit(
                                                manual,
                                                chapter,
                                                chapter.fields.stream().map(manual::value).toList(),
                                                null);
                                    });
        }

        boolean nearby(Landmark item) {
            var p = item.data().point();
            return service.server.equals(p.server())
                    && player.level().dimension().identifier().toString().equals(p.dimension());
        }

        Dialog edit(FacilityManual manual, Chapter chapter, List<String> values, String error) {
            var key =
                    issue(
                            payload -> {
                                String verb = payload.split("\\|", 2)[0];
                                var data =
                                        new ArrayList<>(
                                                parse(payload, verb, chapter.fields.size()));
                                boolean here =
                                        chapter == Chapter.PLACES && verb.matches("here[0-3]");
                                boolean confirm =
                                        chapter == Chapter.STORAGE && verb.equals("verify");
                                boolean append =
                                        (chapter == Chapter.STORAGE && verb.equals("held0"))
                                                || (chapter == Chapter.GOODS
                                                        && verb.matches("held[01]"));
                                if (append) {
                                    int index = verb.charAt(4) - '0';
                                    try {
                                        String material = held(), before = data.get(index).strip();
                                        if (!java.util.Arrays.asList(before.split("[、,，]"))
                                                .contains(material))
                                            data.set(
                                                    index,
                                                    before.isEmpty()
                                                            ? material
                                                            : before + "、" + material);
                                        return now(
                                                edit(
                                                        manual,
                                                        chapter,
                                                        validate(chapter, data),
                                                        null));
                                    } catch (IllegalArgumentException bad) {
                                        data.set(
                                                index,
                                                parse(payload, verb, chapter.fields.size())
                                                        .get(index));
                                        return now(edit(manual, chapter, data, bad.getMessage()));
                                    }
                                }
                                if (here) {
                                    if (!nearby(manual.item()))
                                        return now(edit(manual, chapter, values, "请回到设施所在服务器与维度。"));
                                    var p = player.blockPosition();
                                    data.set(
                                            verb.charAt(4) - '0',
                                            p.getX() + " " + p.getY() + " " + p.getZ());
                                } else if (!confirm && !verb.equals("save"))
                                    throw new IllegalArgumentException("表单操作无效。");
                                try {
                                    if (here)
                                        return now(
                                                edit(
                                                        manual,
                                                        chapter,
                                                        validate(chapter, data),
                                                        null));
                                    return done(
                                            service.save(actor, manual, chapter, data, confirm),
                                            false);
                                } catch (IllegalArgumentException bad) {
                                    // Keep ordinary typos editable, but never echo malformed
                                    // control text.
                                    for (int i = 0; i < data.size(); i++) {
                                        var f = chapter.fields.get(i);
                                        try {
                                            text(f.label(), data.get(i), f.length());
                                        } catch (IllegalArgumentException unsafe) {
                                            data.set(i, values.get(i));
                                        }
                                    }
                                    return now(edit(manual, chapter, data, bad.getMessage()));
                                }
                            });
            return FacilityManualDialogs.edit(
                    manual, chapter, values, key, nearby(manual.item()), error);
        }

        CompletableFuture<Supplier<Dialog>> confirm(long id) {
            if (shown == null) return now(FacilityManualDialogs.unavailable("请先打开设施的手写记录。"));
            var item = shown.item();
            for (var note : shown.entries()) {
                if (note.id() != id || !note.removable(item, actor)) continue;
                var key =
                        issue(
                                payload -> {
                                    if (!payload.equals("remove"))
                                        throw new IllegalArgumentException("请重新确认。");
                                    return done(service.withdraw(actor, item, id), true);
                                });
                return now(FacilityManualDialogs.confirm(item, note, key));
            }
            return now(FacilityManualDialogs.unavailable("请从原记录页面再次操作。"));
        }

        CompletableFuture<Supplier<Dialog>> done(CompletableFuture<Receipt> result, boolean notes) {
            shown = null;
            return result.thenApply(r -> () -> FacilityManualDialogs.receipt(r, notes));
        }
    }
}
