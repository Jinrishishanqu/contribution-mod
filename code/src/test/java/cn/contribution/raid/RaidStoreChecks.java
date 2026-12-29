package cn.contribution.raid;

import cn.contribution.account.AccountIdentityService;
import cn.contribution.account.AccountService;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;
import cn.contribution.raid.RaidRun.Outcome;
import cn.contribution.raid.RaidRun.Report;
import cn.contribution.raid.RaidStore.Action;
import cn.contribution.raid.world.RaidLayout;
import cn.contribution.telemetry.Telemetry;

import com.google.gson.JsonParser;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionException;

public final class RaidStoreChecks {
    public static void main(String[] args) throws Exception {
        var cfg = new ServerConfig();
        cfg.serverId = "raid";
        Path file =
                Files.createTempDirectory(Path.of("build"), "raid-store-").resolve("contribution");
        Telemetry.start(file.resolve("telemetry/server"), "test", "26.3", false);
        try (var db = new DatabaseService(cfg, file)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "startup");
            shared(db, db);
            verifyObservations(Telemetry.export().join());
        } finally {
            Telemetry.stop();
        }
    }

    private static void verifyObservations(Path path) throws Exception {
        int encounters = 0, totalCounters = 0;
        int orders = 0, results = 0, delta = 0, first = 0, lost = 0, interruptions = 0, paired = 0;
        try (var zip = new java.util.zip.ZipFile(path.toFile())) {
            for (var entry : zip.stream().filter(e -> e.getName().endsWith(".jsonl")).toList()) {
                String events;
                try (var in = zip.getInputStream(entry)) {
                    events = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                }
                for (String line : events.lines().toList()) {
                    var row = JsonParser.parseString(line).getAsJsonObject();
                    String kind = row.get("kind").getAsString();
                    check(!kind.equals("loss"), "observations rejected");
                    if (!kind.startsWith("raid_")) continue;
                    check(
                            row.get("player").getAsString().matches("p_[a-f0-9]{24}")
                                    && !row.has("run_id")
                                    && !row.has("seed")
                                    && !row.has("note")
                                    && !line.contains("铁路撤离")
                                    && !line.contains("wrong kit"),
                            "private raid notes");
                    switch (kind) {
                        case "raid_order" -> {
                            orders++;
                            delta += row.get("delta").getAsInt();
                        }
                        case "raid_encounter" -> {
                            encounters++;
                            var cast = RaidCast.draw(RaidLayout.Theme.DEPOT, 54);
                            check(
                                    row.get("boss").getAsString().equals(cast.boss().key())
                                            && row.get("west")
                                                    .getAsString()
                                                    .equals(cast.west().key())
                                            && row.get("east")
                                                    .getAsString()
                                                    .equals(cast.east().key())
                                            && row.get("party").getAsInt() == 2
                                            && row.get("outcome").getAsString().equals("EXTRACTED")
                                            && row.get("boss_near").getAsBoolean()
                                            && row.get("boss_targets").getAsInt() == 2
                                            && row.get("boss_counters").getAsInt() == 1
                                            && row.get("boss_exposed").getAsInt() == 1
                                            && !row.get("boss_down").getAsBoolean()
                                            && row.get("west_down").getAsBoolean()
                                            && !row.get("east_near").getAsBoolean()
                                            && !row.get("east_down").getAsBoolean(),
                                    "snapshot at personal exit");
                        }
                        case "raid_result" -> {
                            totalCounters += row.get("counters").getAsInt();
                            results++;
                            for (var field :
                                    java.util.List.of(
                                            "parts",
                                            "parts_value",
                                            "resumes",
                                            "folds",
                                            "surveyed",
                                            "maneuvers"))
                                check(row.get(field).getAsInt() == 0, "no fabricated raid actions");
                            delta += row.get("earned").getAsInt();
                            first += row.get("first_bonus").getAsInt();
                            lost += row.get("lost_value").getAsInt();
                            if (row.get("party").getAsInt() == 2) paired++;
                            if (row.get("outcome").getAsString().equals("INTERRUPTED")) {
                                interruptions++;
                                check(row.get("lost_value").getAsInt() == 0, "refund not a loss");
                            }
                        }
                        default -> throw new AssertionError(kind);
                    }
                }
            }
        }
        check(
                orders == 4
                        && results == 5
                        && encounters == 1
                        && totalCounters == 1
                        && delta == 555
                        && first == 160
                        && lost == Goods.SPARK.price
                        && interruptions == 1
                        && paired == 2,
                "committed logs only: orders="
                        + orders
                        + " results="
                        + results
                        + " delta="
                        + delta
                        + " first="
                        + first
                        + " lost="
                        + lost);
        System.out.println(
                "RAID_OBSERVATION_PASS: 4 orders, 5 personal results, 1 frozen encounter, +555, no"
                        + " duplicate, rejection or rollback");
    }

    private static final Clock SUNDAY =
            Clock.fixed(Instant.parse("2026-12-27T15:59:59Z"), ZoneId.of("Asia/Shanghai"));

    public static void shared(DatabaseService db, DatabaseService raid) {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        var ac = new AccountService(db, "survival");
        for (UUID who : List.of(a, b))
            ac.registerPlayer(who, "QA" + who.toString().substring(0, 8)).join();
        db.transaction(
                        c -> {
                            try (var q =
                                    c.prepareStatement(
                                            "UPDATE contribution_account SET"
                                                    + " balance=24,total_income=24 WHERE"
                                                    + " player_uuid=?")) {
                                q.setBytes(1, AccountService.uuidBytes(a));
                                q.executeUpdate();
                            }
                            return null;
                        })
                .join();
        var service = new RaidStore(raid, SUNDAY);
        var before = service.open(a).join();
        var order = UUID.randomUUID();
        check(
                !service.order(b, 0, Action.EXCHANGE, null, UUID.randomUUID()).join().ok(),
                "insufficient");
        var x = service.order(a, before.revision(), Action.EXCHANGE, null, order);
        var y = service.order(a, before.revision(), Action.EXCHANGE, null, UUID.randomUUID());
        check(x.join().ok() != y.join().ok(), "simultaneous exchanges");
        var view = service.open(a).join();
        check(view.balance() == 22 && view.credits() == 200 && view.exchanged(), "spend only once");
        check(
                !service.order(a, 1, Action.EXCHANGE, null, UUID.randomUUID()).join().ok(),
                "weekly cap");
        var next = new RaidStore(raid, Clock.offset(SUNDAY, java.time.Duration.ofSeconds(1)));
        check(!next.open(a).join().exchanged(), "Monday boundary");
        check(next.order(a, 1, Action.EXCHANGE, null, UUID.randomUUID()).join().ok(), "next week");
        UUID retry = UUID.randomUUID();
        var bought = next.order(a, 2, Action.BUY, Goods.SPARK, retry).join();
        check(
                bought.ok() && next.order(a, 2, Action.BUY, Goods.SPARK, retry).join().ok(),
                "replay");
        check(!next.order(b, 0, Action.BUY, Goods.SPARK, retry).join().ok(), "owner mismatch");
        check(
                bought.account().credits() == 130 && bought.account().count(Goods.SPARK) == 1,
                "stock");
        var account =
                next.order(a, 3, Action.EQUIP, Goods.SPARK, UUID.randomUUID()).join().account();
        check(
                !next.order(a, account.revision(), Action.SELL, Goods.SPARK, UUID.randomUUID())
                        .join()
                        .ok(),
                "pinned item");
        var run = new RaidRun(UUID.randomUUID(), "depot", 54, false);
        check(!next.launch(run, Map.of(a, 4L, b, 12L)).join().ok(), "stale group");
        check(
                next.open(a).join().activeRun() == null && next.open(b).join().activeRun() == null,
                "atomic");
        var start = next.launch(run, Map.of(a, 4L, b, 0L)).join();
        check(start.ok() && start.members().get(a).weapon() == Goods.SPARK, "deploy");
        check(next.open(a).join().count(Goods.SPARK) == 0, "escrow");
        check(
                !next.order(a, 5, Action.BUY, Goods.RATION, UUID.randomUUID()).join().ok(),
                "no purchases during run");
        check(
                !next.launch(new RaidRun(UUID.randomUUID(), "depot", 55, true), Map.of(a, 5L))
                        .join()
                        .ok(),
                "single active sortie");
        try {
            next.settle(
                            a,
                            run.id(),
                            new Report(
                                    Outcome.EXTRACTED,
                                    List.of(Goods.CORE),
                                    Set.of(Goods.BLAST),
                                    100,
                                    "wrong kit"))
                    .join();
            throw new AssertionError("invalid report");
        } catch (CompletionException expected) {
            check(run.id().equals(next.open(a).join().activeRun()), "rollback on mismatch");
        }
        var report =
                new Report(
                        Outcome.EXTRACTED,
                        List.of(Goods.CORE, Goods.CORE, Goods.BADGE),
                        Set.of(),
                        80,
                        "铁路撤离");
        var mission = new RaidMission(RaidLayout.create(RaidLayout.Theme.DEPOT, run.seed()));
        var member = new RaidSession.Runner(null, start.members().get(a), null, mission.cast);
        member.initialRoute = RaidRoute.CORE;
        var boss = mission.cast.boss();
        var tally = member.encounters;
        if (tally != null) {
            tally.approach(boss);
            tally.target(boss);
            tally.expose(boss);
            tally.target(boss);
            tally.counter(boss);
            member.counters++;
        }
        mission.defeated(mission.cast.west());
        var snapshot = RaidObservation.capture(member, 620, mission);
        // Other players may defeat the rest while the database is still settling this member.
        mission.defeated(mission.cast.east());
        mission.defeated(boss);
        if (tally != null) tally.target(boss);
        var first = next.settle(a, run.id(), report, snapshot);
        var second = next.settle(a, run.id(), report, snapshot);
        check(first.join().result().ok() != second.join().result().ok(), "exclusive settlement");
        for (var claim : List.of(first.join(), second.join())) {
            check(claim.earned() == (claim.result().ok() ? 240 : 0), "committed receipt only");
        }
        account = next.open(a).join();
        check(
                account.credits() == 370
                        && account.count(Goods.CORE) == 2
                        && account.count(Goods.SPARK) == 1
                        && account.escapes() == 1,
                "returned once");
        check(
                account.collected().contains(Goods.BADGE)
                        && account.history().getFirst().report().equals("铁路撤离 · 首撤 +160")
                        && account.history().getFirst().credits() == 240,
                "history");
        var sold = next.order(a, 6, Action.LIQUIDATE, null, UUID.randomUUID()).join().account();
        check(
                sold.credits() == 540
                        && sold.count(Goods.CORE) == 0
                        && sold.count(Goods.BADGE) == 1
                        && sold.collected().contains(Goods.CORE),
                "sale");
        check(
                next.settle(b, run.id(), Report.lost(Outcome.DEAD, "阵亡")).join().ok(),
                "other member");
        var interrupted = new RaidRun(UUID.randomUUID(), "depot", 56, false);
        check(next.launch(interrupted, Map.of(a, 7L)).join().ok(), "second run");
        check(
                new AccountIdentityService(db).migrate(a, UUID.randomUUID()).join().contains("搜打撤"),
                "active migration guard");
        check(
                new RaidStore(raid, SUNDAY).recover(a).join().account().count(Goods.SPARK) == 1,
                "recovery");
        check(next.recover(a).join().account().count(Goods.SPARK) == 1, "recovery replay");
        var fatal = new RaidRun(UUID.randomUUID(), "depot", 57, false);
        check(next.launch(fatal, Map.of(a, 9L)).join().ok(), "redeploy");
        var dead = next.settle(a, fatal.id(), Report.lost(Outcome.DEAD, "守卫击败")).join().account();
        check(
                dead.count(Goods.SPARK) == 0
                        && dead.departures() == 2
                        && dead.escapes() == 1
                        && dead.balance() == 20,
                "death");
        var again = new RaidRun(UUID.randomUUID(), "depot", 58, false);
        check(next.launch(again, Map.of(a, dead.revision())).join().ok(), "return after defeat");
        var success =
                next.settle(
                                a,
                                again.id(),
                                new Report(Outcome.EXTRACTED, List.of(), Set.of(), 15, "撤离"))
                        .join();
        check(
                success.ok()
                        && success.account().credits() == dead.credits() + 15
                        && success.account().escapes() == 2,
                "first-exit bonus once");
        check(
                db.transaction(
                                c -> {
                                    try (var q =
                                            c.prepareStatement(
                                                    "SELECT balance,total_income,(SELECT COUNT(*)"
                                                        + " FROM contribution_transaction WHERE"
                                                        + " player_uuid=? AND"
                                                        + " source='contribution:raid_exchange')"
                                                        + " FROM contribution_account WHERE"
                                                        + " player_uuid=?")) {
                                        q.setBytes(1, AccountService.uuidBytes(a));
                                        q.setBytes(2, AccountService.uuidBytes(a));
                                        try (var rows = q.executeQuery()) {
                                            return rows.next()
                                                    && rows.getInt(1) == 20
                                                    && rows.getInt(2) == 24
                                                    && rows.getInt(3) == 2;
                                        }
                                    }
                                })
                        .join(),
                "shared ledger");
        for (var g : Goods.values())
            check(Goods.from(g.key()) == g && (g.price == 0 || g.price > g.sale), "catalog " + g);
        System.out.println(
                "RAID_STORE_PASS: "
                        + Goods.values().length
                        + " goods, simultaneous orders, weekly cutoff, party escrow, duplicate"
                        + " settlement, inventory conservation, rollback, recovery and death");
    }

    private static void check(boolean ok, String msg) {
        if (!ok) throw new AssertionError(msg);
    }
}
