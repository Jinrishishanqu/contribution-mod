package cn.contribution.landmark;

import static cn.contribution.landmark.FacilityWorkService.*;
import static cn.contribution.landmark.Landmark.*;

import cn.contribution.account.AccountService;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.serialization.JsonOps;

import io.netty.buffer.Unpooled;

import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.dialog.MultiActionDialog;
import net.minecraft.server.dialog.action.CommandTemplate;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;

public final class FacilityWorkChecks {
    private FacilityWorkChecks() {}

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var lookup =
                net.minecraft.data.registries.VanillaRegistries.createReloadableLookup(
                        net.minecraft.data.registries.VanillaRegistries.createWorldLookup());
        net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_INITIALIZERS
                .build(lookup)
                .forEach(
                        net.minecraft.core.component.DataComponentInitializers.PendingComponents
                                ::apply);
        dialogs();
        var cfg = new ServerConfig();
        cfg.database.mode = "embedded";
        cfg.databaseThreads = 3;
        var folder =
                Files.createTempDirectory(Path.of("build"), "facility-work-")
                        .resolve("contribution");
        long retained;
        try (var db = new DatabaseService(cfg, folder)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "start");
            shared(db, db);
            var service = new FacilityWorkService(db, cfg);
            var owner = register(db, "Mail");
            var id = facility(db, owner);
            var report = service.report(owner.id(), id, 1, owner.name(), "自检").join();
            retained = report.id();
            var old = pending(db, owner);
            check(old.size() == 1 && !old.getFirst().closed(), "pending self report");
            check(service.complete(owner.id(), id, 1, retained).join().ok(), "self repair");
            ack(db, old);
            check(
                    pending(db, owner).getFirst().closed(),
                    "stale assignment ack preserves completion");
            var next = register(db, "Next");
            db.transaction(
                            c -> {
                                check(
                                        hasIdentity(c, owner.id()) && !hasIdentity(c, next.id()),
                                        "detect identity");
                                moveIdentity(c, owner.id(), next.id());
                                check(
                                        !hasIdentity(c, owner.id()) && hasIdentity(c, next.id()),
                                        "move work identity");
                                return null;
                            })
                    .join();
            check(pending(db, next).getFirst().number() == retained, "pending migrated");
            check(
                    service.tickets(next.actor(), ListKind.REPORTED, 0, 1).join().rows().size()
                            == 1,
                    "reported migrated");
        }
        try (var db = new DatabaseService(cfg, folder)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "reopen");
            var service = new FacilityWorkService(db, cfg);
            var row = service.ticket(new Player(UUID.randomUUID(), false), retained).join();
            check(row.closed() > 0, "completion persisted");
            check(wire(FacilityWorkDialogs.detail(row, null)).contains("已修复"), "closed ticket");
            check(
                    wire(FacilityWorkDialogs.announcements(service.board(1).join(), 1))
                            .contains("修复"),
                    "board decode");
        }
        System.out.println("FACILITY_WORK_PASS");
    }

    private record Member(UUID id, String name) {
        Player actor() {
            return new Player(id, false);
        }
    }

    private static Member register(DatabaseService db, String prefix) {
        UUID id = UUID.randomUUID();
        String name = prefix + id.toString().substring(0, 8);
        new AccountService(db, "survival").registerPlayer(id, name).join();
        return new Member(id, name);
    }

    private static long facility(DatabaseService db, Member owner) {
        var site = new Point("survival", "minecraft:overworld", -25, 67, 130);
        var item =
                new Details(
                        "机房 " + owner.name(),
                        "机器",
                        "开放",
                        site,
                        Instant.now().getEpochSecond(),
                        "",
                        "",
                        "",
                        "");
        var saved =
                new LandmarkService(db, new ServerConfig())
                        .save(owner.actor(), UUID.randomUUID(), 0, 0, item, "")
                        .join();
        check(saved.ok(), "fixture");
        return saved.id();
    }

    private static List<FacilityWorkDelivery.Notice> pending(DatabaseService db, Member member) {
        return db.transaction(c -> FacilityWorkDelivery.pending(c, List.of(member.id()))).join();
    }

    private static void ack(DatabaseService db, List<FacilityWorkDelivery.Notice> notices) {
        db.transaction(
                        c -> {
                            FacilityWorkDelivery.acknowledge(c, notices);
                            return null;
                        })
                .join();
    }

    /** Also callable by the isolated MySQL lab using two independently started pools. */
    public static void shared(DatabaseService db, DatabaseService other) {
        var cfg = new ServerConfig();
        var a = new FacilityWorkService(db, cfg);
        var b = new FacilityWorkService(other, cfg);
        var directory = new LandmarkService(db, cfg);
        var reporter = register(db, "User");
        var tech = register(db, "Tech");
        var third = register(db, "Other");
        long id = facility(db, reporter);
        var p = a.post(reporter.id(), "今晚检修").join();
        check(
                p.ok() && b.bulletin(p.id()).join().text().equals("今晚检修"),
                "public bulletin across nodes");
        check(!a.withdraw(tech.actor(), p.id()).join().ok(), "unrelated withdrawal rejected");
        check(
                b.withdraw(reporter.actor(), p.id()).join().ok()
                        && a.bulletin(p.id()).join() == null,
                "withdraw own post");
        check(!a.post(reporter.id(), "重复").join().ok(), "withdraw cannot bypass cooldown");
        check(
                !a.report(reporter.id(), id, 1, "Unknown012345", "异常").join().ok(),
                "unknown assignee");
        var left =
                a.report(reporter.id(), id, 1, "@" + tech.name().toUpperCase(Locale.ROOT), "水道堵塞");
        var right = b.report(reporter.id(), id, 1, tech.name(), "水道堵塞");
        CompletableFuture.allOf(left, right).join();
        check(left.join().ok() != right.join().ok(), "concurrent reports not duplicated");
        long ticket = (left.join().ok() ? left : right).join().id();
        check(
                b.tickets(tech.actor(), ListKind.TODO, 0, 1).join().rows().getFirst().number()
                        == ticket,
                "assignment");
        var opened = b.board(1).join().rows().getFirst();
        check(opened.kind().equals("OPEN") && opened.repair() == ticket, "open notice");
        check(
                !a.withdraw(new Player(reporter.id(), true), opened.number()).join().ok(),
                "protect system notice");
        check(!a.complete(third.id(), id, 1, ticket).join().ok(), "only tagged account");
        check(directory.archive(reporter.actor(), id, 1, false).join().ok(), "archive");
        check(b.ticket(third.actor(), ticket).join() != null, "archived history");
        check(
                b.tickets(tech.actor(), ListKind.TODO, 0, 1).join().rows().isEmpty()
                        && pending(db, tech).isEmpty(),
                "archive pauses");
        check(b.bulletin(opened.number()).join() == null, "archive hides active board entry");
        check(!a.complete(tech.id(), id, 2, ticket).join().ok(), "archived read only");
        check(
                !b.report(third.id(), id, 2, tech.name(), "第二次报修").join().ok(),
                "archived report rejected");
        check(directory.archive(reporter.actor(), id, 2, true).join().ok(), "restore");
        check(!a.complete(tech.id(), id, 1, ticket).join().ok(), "stale button");
        var notices = pending(other, tech);
        check(notices.size() == 1 && !notices.getFirst().closed(), "notify technician");
        ack(db, notices);
        check(pending(other, tech).isEmpty(), "ack");
        var first = a.complete(tech.id(), id, 3, ticket);
        var second = b.complete(tech.id(), id, 3, ticket);
        CompletableFuture.allOf(first, second).join();
        check(first.join().ok() != second.join().ok(), "one completion");
        check(a.ticket(third.actor(), ticket).join().closed() > 0, "closed visible");
        var events = b.board(1).join().rows();
        check(
                events.getFirst().kind().equals("DONE")
                        && events.getFirst().repair() == ticket
                        && events.get(1).number() == opened.number(),
                "automatic completion announcement");
        var feedback = pending(other, reporter);
        check(
                feedback.size() == 1
                        && feedback.getFirst().closed()
                        && feedback.getFirst().number() == ticket,
                "completion feedback");
        ack(db, feedback);
        check(pending(other, reporter).isEmpty(), "withdraw notification after confirmation");
        var fixed = a.report(third.id(), id, 3, tech.name(), "群里确认已恢复").join();
        check(
                fixed.ok() && b.ticket(third.actor(), fixed.id()).join().canFinish(third.actor()),
                "reporter close allowed");
        check(
                a.complete(third.id(), id, 3, fixed.id()).join().ok()
                        && !b.complete(tech.id(), id, 3, fixed.id()).join().ok(),
                "one close across roles");
        check(
                b.ticket(third.actor(), fixed.id()).join().reporterClosed()
                        && pending(other, tech).getFirst().closed(),
                "technician notified of external fix");
        check(directory.delete(reporter.actor(), id, 3).join().ok(), "delete");
        check(
                b.ticket(third.actor(), ticket).join() == null
                        && a.bulletin(opened.number()).join() == null
                        && b.bulletin(events.getFirst().number()).join() == null,
                "cascade after deletion");
    }

    private static String wire(Dialog dialog) {
        var value = Dialog.DIRECT_CODEC.encodeStart(JsonOps.INSTANCE, dialog).getOrThrow();
        Dialog.DIRECT_CODEC.parse(JsonOps.INSTANCE, value).getOrThrow();
        var buf = Unpooled.buffer();
        try {
            Dialog.CONTEXT_FREE_STREAM_CODEC.encode(buf, dialog);
            Dialog.CONTEXT_FREE_STREAM_CODEC.decode(buf);
        } finally {
            buf.release();
        }
        return value.toString();
    }

    private static void dialogs() {
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        var root = Commands.literal("facility");
        FacilityWorkCommands.attach(root);
        dispatcher.register(root);
        var src =
                new CommandSourceStack(
                        CommandSource.NULL,
                        Vec3.ZERO,
                        Vec2.ZERO,
                        null,
                        PermissionSet.NO_PERMISSIONS,
                        Component.literal("test"),
                        null);
        var id = UUID.randomUUID();
        var item =
                new Landmark(
                        1,
                        1,
                        id,
                        "Player",
                        "Player",
                        0,
                        1,
                        1,
                        new Details(
                                "测试设施",
                                "机器",
                                "开放",
                                new Point("survival", "minecraft:overworld", 0, 65, 0),
                                0,
                                "",
                                "",
                                "",
                                ""),
                        Map.of());
        var dialog = (MultiActionDialog) FacilityWorkDialogs.request(item, id);
        check(
                wire(dialog).contains("technician")
                        && wire(FacilityWorkDialogs.compose(id)).contains("message"),
                "forms");
        var action = (CommandTemplate) dialog.actions().getFirst().action().orElseThrow();
        String request =
                action.template().instantiate(Map.of("technician", "@Steve", "issue", "北侧 机房"));
        check(request.equals("facility worksend " + id + " @Steve|北侧 机房|."), "template");
        for (String cmd :
                List.of(
                        request,
                        "facility todo",
                        "facility repairs 9 2",
                        "facility repair 11",
                        "facility board 3",
                        "facility reported",
                        "facility bulletin 3",
                        "facility ticket 10",
                        "facility announce")) {
            var p = dispatcher.parse(cmd, src);
            check(!p.getReader().canRead() && p.getContext().getCommand() != null, "route " + cmd);
        }
    }
}
