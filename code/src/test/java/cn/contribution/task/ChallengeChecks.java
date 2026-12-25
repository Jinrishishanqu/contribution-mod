package cn.contribution.task;

import static cn.contribution.task.WeeklyChallenge.WEEK;

import cn.contribution.account.AccountService;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicLong;

/** Run independently against real migrations, including actual chronicle inserts. */
public final class ChallengeChecks {
    private static final long FIRST = 4 * 86400L + 2800 * WEEK;
    private final AtomicLong now = new AtomicLong(FIRST + 37);
    private final ServerConfig config = new ServerConfig();
    private DatabaseService db;
    private TaskService main, remote;
    private UUID a, b, guest;

    private static final class ExpectedRollback extends RuntimeException {}

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var checks = new ChallengeChecks();
        checks.rotation();
        checks.run(Files.createTempDirectory(Path.of("build"), "weekly-").resolve("contribution"));
        System.out.println("CHALLENGE_PASS");
    }

    private void rotation() {
        var themes = new HashSet<WeeklyChallenge.Theme>();
        for (long week = FIRST; week < FIRST + WEEK * 8; week += WEEK) {
            var theme = WeeklyChallenge.theme(week);
            check(
                    themes.add(theme)
                            && theme.objectives.stream()
                                            .map(WeeklyChallenge.Objective::goal)
                                            .distinct()
                                            .count()
                                    == 3,
                    "eight unique themes with three goals");
            check(
                    WeeklyChallenge.start(week) == week
                            && WeeklyChallenge.start(week - 1) == week - WEEK
                            && WeeklyChallenge.start(week + WEEK - 1) == week,
                    "Monday boundaries");
        }
        check(
                WeeklyChallenge.theme(FIRST) == WeeklyChallenge.theme(FIRST + 8 * WEEK),
                "repeating rotation");
    }

    private void open(DatabaseService database) {
        db = database;
        check(db.start().join() == DatabaseState.AVAILABLE, "migrations");
        main = new TaskService(db, config, c -> now.get());
        var secondary = new ServerConfig();
        secondary.mainServer = false;
        secondary.serverId = "lobby";
        remote = new TaskService(db, secondary, c -> now.get());
    }

    private void run(Path file) {
        config.database.mode = "embedded";
        config.databaseThreads = 3;
        try (var database = new DatabaseService(config, file)) {
            open(database);
            a = player("WeeklyA");
            b = player("WeeklyB");
            guest = player("Passerby");
            firstWeek();
            settle();
            scaled();
        }
        try (var database = new DatabaseService(config, file)) {
            open(database);
            main.maintainChallenges().join();
            var board = main.challenge(a).join();
            check(
                    board.history().size() == 2
                            && !board.history().getFirst().won()
                            && board.history().getLast().awarded(),
                    "history survives restart");
            check(
                    count("verified_challenge_medal") == 2 && count("community_event") == 1,
                    "durable receipts");
        }
    }

    private UUID player(String name) {
        UUID id = UUID.randomUUID();
        new AccountService(db, config.serverId).registerPlayer(id, name).join();
        return id;
    }

    private void firstWeek() {
        var initial = remote.challenge(a).join();
        check(
                !initial.countingHere()
                        && initial.goals().size() == 3
                        && initial.title().equals("红石工业")
                        && initial.scale() == 1,
                "remote status and first theme");
        main.maintainChallenges().join();
        var work = new TaskProgress();
        work.record(a, TaskGoal.WIRING.ruleKey(), FIRST - 5, 2000);
        work.record(a, TaskGoal.WIRING.ruleKey(), FIRST, 25);
        work.record(a, TaskGoal.WIRING.ruleKey(), FIRST + 5, 6);
        work.record(a, TaskGoal.HONEY.ruleKey(), FIRST + 5, 731);
        work.record(guest, TaskGoal.WIRING.ruleKey(), FIRST, 1);
        rollback(c -> work.apply(c, ignored -> now.get()));
        check(count("verified_challenge_score") == 0, "batch rollback");
        apply(work).join();
        var partial = remote.challenge(a).join();
        check(
                partial.participants() == 2
                        && partial.goals().getFirst().mine() == 31
                        && partial.goals().getFirst().total() == 32
                        && !partial.eligible(),
                "sums, wrong event, personal threshold");
        var x = new TaskProgress();
        x.record(a, TaskGoal.WIRING.ruleKey(), FIRST + 30, 1);
        x.record(a, TaskGoal.OBSERVER.ruleKey(), FIRST + 30, 63);
        var y = new TaskProgress();
        y.record(a, TaskGoal.OBSERVER.ruleKey(), FIRST + 30, 1);
        y.record(b, TaskGoal.WIRING.ruleKey(), FIRST, 223);
        y.record(b, TaskGoal.COMPARATOR.ruleKey(), FIRST, 31);
        CompletableFuture.allOf(apply(x), apply(y)).join();
        var q = main.challenge(a).join();
        check(
                q.countingHere()
                        && q.eligible()
                        && !q.won()
                        && q.goals().get(1).mine() == 64
                        && q.goals().getFirst().total() == 256,
                "concurrent independent server batches");
        check(main.board(a).join().mine().isEmpty(), "no personal slot required");
    }

    private void settle() {
        now.set(FIRST + WEEK + 10);
        main.maintainChallenges().join();
        check(remote.challenge(a).join().history().isEmpty(), "grace period");
        var work = new TaskProgress();
        work.record(a, TaskGoal.COMPARATOR.ruleKey(), FIRST + WEEK - 5, 1);
        work.record(guest, TaskGoal.COMPARATOR.ruleKey(), FIRST + WEEK, 40);
        work.record(b, TaskGoal.CARROTS.ruleKey(), FIRST + WEEK, 68);
        apply(work).join();
        now.set(FIRST + WEEK + 60);
        remote.maintainChallenges().join();
        check(count("verified_challenge_medal") == 0, "secondary cannot close");
        rollback(c -> WeeklyChallenge.maintain(c, now.get()));
        check(
                count("verified_challenge_medal") == 0 && count("community_event") == 0,
                "medals and chronicle roll back together");
        CompletableFuture.allOf(main.maintainChallenges(), main.maintainChallenges()).join();
        var result = remote.challenge(a).join().history().getFirst();
        check(
                result.won()
                        && result.participants() == 3
                        && result.awarded()
                        && result.recipients() == 2,
                "automatic medals for qualifying contributors");
        check(
                !main.challenge(guest).join().history().getFirst().awarded(),
                "tiny contributions count but receive no medal");
        check(
                count("verified_challenge_medal") == 2
                        && count("community_event") == 1
                        && count("contribution_transaction") == 0,
                "unique rewards without income");
        var medals = db.transaction(c -> WeeklyChallenge.medals(c, a)).join();
        check(
                medals.size() == 8
                        && medals.getFirst().endsWith("1 枚")
                        && medals.getLast().endsWith("未收集"),
                "collection");
        var late = new TaskProgress();
        late.record(guest, TaskGoal.WIRING.ruleKey(), FIRST + WEEK - 5, 256);
        apply(late).join();
        check(
                db.transaction(c -> WeeklyChallenge.board(c, guest, FIRST, true))
                                .join()
                                .goals()
                                .getFirst()
                                .mine()
                        == 1,
                "late batches cannot reopen a settled week");
    }

    private void scaled() {
        var board = main.challenge(b).join();
        check(
                board.scale() == 2
                        && board.goals().getFirst().target() == 512
                        && board.goals().getFirst().mine() == 68,
                "previous contributors determine weekly scale");
        var batch = new TaskProgress();
        for (int i = 0; i < 7; i++)
            batch.record(player("Farmer" + i), TaskGoal.WHEAT.ruleKey(), FIRST + WEEK, 64);
        apply(batch).join();
        check(main.challenge(b).join().scale() == 2, "frozen difficulty");
        now.set(FIRST + 2 * WEEK + 120);
        main.maintainChallenges().join();
        check(
                main.challenge(a).join().scale() == 6 && count("verified_challenge_medal") == 2,
                "bounded scale and failed week");
    }

    private CompletableFuture<Void> apply(TaskProgress progress) {
        return db.transaction(
                c -> {
                    progress.apply(c, ignored -> now.get());
                    return null;
                });
    }

    private int count(String table) {
        return db.transaction(
                        c -> {
                            try (var q = c.createStatement();
                                    var r = q.executeQuery("SELECT COUNT(*) FROM " + table)) {
                                r.next();
                                return r.getInt(1);
                            }
                        })
                .join();
    }

    private interface Work {
        void run(Connection c) throws SQLException;
    }

    private void rollback(Work action) {
        try {
            db.transaction(
                            c -> {
                                action.run(c);
                                throw new ExpectedRollback();
                            })
                    .join();
            throw new AssertionError("rollback unexpectedly succeeded");
        } catch (CompletionException e) {
            Throwable cause = e;
            while (cause.getCause() != null) cause = cause.getCause();
            if (!(cause instanceof ExpectedRollback)) throw e;
        }
    }

    private static void check(boolean yes, String label) {
        if (!yes) throw new AssertionError(label);
    }
}
