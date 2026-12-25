package cn.contribution.ui;

import cn.contribution.task.TaskGoal;
import cn.contribution.task.TaskService.Board;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Server-thread navigation and at most one pending publish confirmation per online player. */
final class TaskDialogSession {
    private static final long VALID_NANOS = TimeUnit.MINUTES.toNanos(5);

    record Draft(UUID token, TaskGoal goal, int target, int reward, long issued) {}

    private final UUID owner;
    private Draft draft;
    TaskGoal editGoal;
    int editTarget;
    int editReward;
    long revision;
    boolean writing;
    CompletableFuture<Board> loading;
    CompletableFuture<cn.contribution.task.WeeklyChallenge.Board> challenge;
    String origin = "task";
    int templatePage = 1;

    TaskDialogSession(UUID owner) {
        this.owner = owner;
    }

    void discard() {
        draft = null;
    }

    UUID issue(TaskGoal goal, int target, int reward, long now) {
        draft = new Draft(UUID.randomUUID(), goal, target, reward, now);
        return draft.token();
    }

    Draft consume(UUID player, UUID token, long now) {
        if (!owner.equals(player) || draft == null || !draft.token().equals(token)) return null;
        Draft result = draft;
        draft = null;
        long age = now - result.issued();
        return age >= 0 && age < VALID_NANOS ? result : null;
    }
}
