package cn.contribution.industry;

import cn.contribution.account.AccountIdentityService;
import cn.contribution.account.AccountService;
import cn.contribution.account.EconomyLedger;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;
import cn.contribution.industry.activity.ActivityRules;
import cn.contribution.reward.RewardConfigGuard;
import cn.contribution.task.TaskGoal;
import cn.contribution.task.TaskService;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

/** Exercise the real journal reader and database batch-id fence, not just the goal counter. */
public final class TaskJournalChecks {
    private TaskJournalChecks() {}

    public static void run() throws Exception {
        var root = Files.createTempDirectory(Path.of("build"), "task-journal-");
        var config = new ServerConfig();
        config.database.mode = "embedded";
        var snapshot = new RuleSnapshot();
        snapshot.events.putAll(GameEventRules.loadBuiltIn().entries());
        UUID issuer = UUID.randomUUID(),
                original = UUID.randomUUID(),
                worker = UUID.randomUUID(),
                replacement = UUID.randomUUID();
        var log = root.resolve("journal");
        try (var db = new DatabaseService(config, root.resolve("world"))) {
            check(db.start().join() == DatabaseState.AVAILABLE, "startup");
            RewardConfigGuard.initialize(db, config).join();
            var accounts = new AccountService(db, config.serverId);
            accounts.registerPlayer(issuer, "ClientA").join();
            accounts.registerPlayer(original, "WorkerA").join();
            db.transaction(
                            c ->
                                    EconomyLedger.change(
                                            c,
                                            issuer,
                                            100,
                                            false,
                                            "ADMIN",
                                            "contribution:test",
                                            "测试",
                                            config.serverId,
                                            UUID.randomUUID()))
                    .join();
            var tasks = new TaskService(db, config);
            tasks.publish(issuer, TaskGoal.STONE, 12, 20, UUID.randomUUID()).join();
            var posting = tasks.board(issuer).join().mine().getFirst();
            tasks.accept(original, posting.id()).join();
            var identities = new AccountIdentityService(db);
            check(
                    identities.migrate(original, worker).join().startsWith("已迁移"),
                    "migrate active claim");
            long at = tasks.board(worker).join().mine().getFirst().startsAt();
            var stone = ActivityRules.byKey("mine/minecraft:stone");
            var legacy = new ActivityLedger.Key(worker, at / 3600, stone, 9);
            check(
                    legacy.canonical()
                            .equals(
                                    "Key[uuid="
                                            + worker
                                            + ", hour="
                                            + at / 3600
                                            + ", rule="
                                            + stone
                                            + ", gameDay=9]"),
                    "CSU7 content hash compatibility");
            var timed =
                    new StatisticsService.Batch(
                            UUID.randomUUID(),
                            2,
                            snapshot.hash(),
                            Map.of(),
                            Map.of(),
                            Map.of(),
                            Map.of(),
                            Map.of(),
                            Map.of(
                                    new ActivityLedger.Key(
                                                    worker, (at - 5) / 3600, stone, 9, at - 5),
                                            500L,
                                    new ActivityLedger.Key(worker, at / 3600, stone, 9, at), 8L,
                                    new ActivityLedger.Key(
                                                    worker, (at + 5) / 3600, stone, 9, at + 5),
                                            3L),
                            true);
            var old =
                    new StatisticsService.Batch(
                            UUID.randomUUID(),
                            1,
                            snapshot.hash(),
                            Map.of(),
                            Map.of(),
                            Map.of(),
                            Map.of(),
                            Map.of(),
                            Map.of(legacy, 21L),
                            true);
            var stats = new StatisticsService(db, config, log, snapshot);
            try {
                stats.writeJournal(timed);
                var restored = StatisticsService.readJournal(log.resolve(timed.id() + ".bin"));
                check(restored.activity().equals(timed.activity()), "CSU8 work time recovery");
                db.transaction(
                                c -> {
                                    stats.writeBatch(c, old);
                                    stats.writeBatch(c, restored);
                                    stats.writeBatch(c, timed);
                                    return null;
                                })
                        .join();
                check(
                        tasks.board(worker).join().mine().getFirst().progress() == 11,
                        "old, pre-claim and repeated actions excluded");
                check(
                        stats.activityReceipt(worker).join().earnedUnits() == 532L * 20,
                        "ordinary score intact");
                var last =
                        new StatisticsService.Batch(
                                UUID.randomUUID(),
                                3,
                                snapshot.hash(),
                                Map.of(),
                                Map.of(),
                                Map.of(),
                                Map.of(),
                                Map.of(),
                                Map.of(new ActivityLedger.Key(worker, at / 3600, stone, 9, at), 1L),
                                true);
                db.transaction(
                                c -> {
                                    stats.writeBatch(c, last);
                                    stats.writeBatch(c, last);
                                    return null;
                                })
                        .join();
                check(
                        tasks.board(worker).join().mine().getFirst().pending(),
                        "reward reserved once");
                check(
                        identities.migrate(worker, replacement).join().startsWith("已迁移"),
                        "move reserved payment");
                tasks.collect(replacement).join();
                tasks.collect(replacement).join();
                check(
                        tasks.board(replacement).join().balance() == 20,
                        "settle once after UUID migration");
            } finally {
                stats.close();
            }
        }
    }

    private static void check(boolean value, String description) {
        if (!value) throw new AssertionError(description);
    }
}
