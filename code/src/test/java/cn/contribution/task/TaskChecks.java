package cn.contribution.task;

import cn.contribution.account.AccountService;
import cn.contribution.account.EconomyLedger;
import cn.contribution.api.AccountTarget;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;
import cn.contribution.industry.activity.ActivityRule;
import cn.contribution.industry.activity.ActivityRules;
import cn.contribution.task.TaskService.Card;
import cn.contribution.ui.TaskDialogChecks;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.NetherWartBlock;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Production migrations, wallet ledger, concurrent claims and durable settlements on isolated H2.
 */
public final class TaskChecks {
    private static final long DAY = 86_400L;
    private static final String STONE = "mine/minecraft:stone";
    private final AtomicLong now = new AtomicLong(20_160 * DAY + 123);
    private final DatabaseService db;
    private final AccountService accounts;
    private final TaskService tasks;

    private TaskChecks(DatabaseService db, ServerConfig config) {
        this.db = db;
        this.accounts = new AccountService(db, config.serverId);
        this.tasks = new TaskService(db, config, c -> now.get());
    }

    public static void main(String[] args) throws Exception {
        // The dialog fixture initializes SharedConstants and Bootstrap before building previews.
        TaskDialogChecks.run();
        bindings();
        rotationCycle();
        cn.contribution.industry.TaskJournalChecks.run();
        ServerConfig config = new ServerConfig();
        config.database.mode = "embedded";
        config.databaseThreads = 2;
        Path file = Files.createTempDirectory(Path.of("build"), "tasks-").resolve("contribution");
        try (var db = new DatabaseService(config, file)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "task migrations");
            var tests = new TaskChecks(db, config);
            tests.escrow();
            tests.raceForOneOffer();
            tests.oneWorkerSlot();
            tests.systemRotation();
            tests.expiry();
            tests.overflow();
            tests.allTemplates();
        }
        System.out.println("TASKS_PASS");
    }

    private static void bound(TaskGoal goal, ActivityRule rule) {
        check(rule != null && TaskGoal.forRule(rule.key()) == goal, "capture for " + goal);
    }

    private static void bindings() {
        var lookup =
                VanillaRegistries.createReloadableLookup(VanillaRegistries.createWorldLookup());
        BuiltInRegistries.DATA_COMPONENT_INITIALIZERS
                .build(lookup)
                .forEach(
                        net.minecraft.core.component.DataComponentInitializers.PendingComponents
                                ::apply);
        ActivityRules.bootstrap();
        var carrots = Blocks.CARROTS.defaultBlockState();
        var potatoes = Blocks.POTATOES.defaultBlockState();
        var wart = Blocks.NETHER_WART.defaultBlockState();
        check(
                ActivityRules.mine(carrots) == null
                        && ActivityRules.mine(potatoes) == null
                        && ActivityRules.mine(wart) == null,
                "no immature crops");
        bound(TaskGoal.CARROTS, ActivityRules.mine(carrots.setValue(CropBlock.AGE, 7)));
        bound(TaskGoal.POTATOES, ActivityRules.mine(potatoes.setValue(CropBlock.AGE, 7)));
        bound(TaskGoal.NETHER_WART, ActivityRules.mine(wart.setValue(NetherWartBlock.AGE, 3)));
        bound(TaskGoal.OAK_LOG, ActivityRules.mine(Blocks.OAK_LOG.defaultBlockState()));
        bound(TaskGoal.END_STONE, ActivityRules.mine(Blocks.END_STONE.defaultBlockState()));
        bound(TaskGoal.OBSIDIAN, ActivityRules.mine(Blocks.OBSIDIAN.defaultBlockState()));
        bound(TaskGoal.SAND, ActivityRules.mine(Blocks.SAND.defaultBlockState()));
        var debris = Blocks.ANCIENT_DEBRIS.defaultBlockState();
        bound(TaskGoal.DEBRIS, ActivityRules.premium(debris));
        check(TaskGoal.forRule(ActivityRules.mine(debris).key()) == null, "wrong debris tool");
        bound(
                TaskGoal.STICKY_PISTON,
                ActivityRules.place(Blocks.STICKY_PISTON.defaultBlockState()));
        bound(TaskGoal.COMPARATOR, ActivityRules.place(Blocks.COMPARATOR.defaultBlockState()));
        bound(TaskGoal.SEA_LANTERN, ActivityRules.place(Blocks.SEA_LANTERN.defaultBlockState()));
        bound(TaskGoal.POWERED_RAIL, ActivityRules.place(Blocks.POWERED_RAIL.defaultBlockState()));
        bound(TaskGoal.REPEATER, ActivityRules.place(Blocks.REPEATER.defaultBlockState()));
        bound(
                TaskGoal.CRAFTER,
                ActivityRules.craft(
                        new ItemStack(Items.CRAFTER), Identifier.parse("minecraft:crafter")));
        bound(
                TaskGoal.DROPPER,
                ActivityRules.craft(
                        new ItemStack(Items.DROPPER), Identifier.parse("minecraft:dropper")));
        check(
                ActivityRules.craft(
                                new ItemStack(Items.DROPPER), Identifier.parse("minecraft:crafter"))
                        == null,
                "mismatched recipe");
        bound(TaskGoal.ARCHAEOLOGY, ActivityRules.event("contribution:collect/archaeology"));
        bound(TaskGoal.TILL, ActivityRules.event("contribution:farm/till"));
        bound(TaskGoal.HONEY, ActivityRules.event("contribution:entity/honey"));
        bound(TaskGoal.VAULT, ActivityRules.event("contribution:explore/vault"));
        bound(TaskGoal.SHEAR, ActivityRules.event("contribution:entity/shear"));
    }

    private static void rotationCycle() {
        final int period = 11 * 13 * 9;
        var combinations = new HashSet<List<TaskGoal>>();
        var ids = new HashSet<Long>();
        var counts = new EnumMap<TaskGoal, Integer>(TaskGoal.class);
        for (long day = 20_160; day < 20_160 + period; day++) {
            var cards = TaskService.dailyOffers(day);
            check(
                    cards.size() == 6 && cards.stream().map(Card::goal).distinct().count() == 6,
                    "two distinct options per group");
            for (int i = 0; i < 3; i++) {
                var group = TaskGoal.Group.values()[i].goals();
                check(
                        group.contains(cards.get(i).goal())
                                && group.contains(cards.get(i + 3).goal()),
                        "group coverage");
                check(
                        cards.get(i).goal() == group.get(Math.floorMod(day + i, group.size())),
                        "previous offer remains valid");
            }
            check(combinations.add(cards.stream().map(Card::goal).toList()), "repeated offer set");
            for (int slot = 0; slot < cards.size(); slot++) {
                var card = cards.get(slot);
                check(
                        card.reward() == 5
                                && card.target() == card.goal().base()
                                && card.expiresAt() == (day + 1) * DAY,
                        "daily terms");
                check(
                        card.id() < 0 && ids.add(card.id()) && -card.id() % 10 == 4,
                        "unique day and goal code outside legacy slot IDs");
                check(
                        TaskService.dailyCard(slot, day + period).goal() == card.goal(),
                        "full cycle repeats");
                counts.merge(card.goal(), 1, Integer::sum);
            }
        }
        check(counts.size() == 33 && counts.size() == TaskGoal.values().length, "all goals rotate");
        for (var group : TaskGoal.Group.values()) {
            for (var goal : group.goals())
                check(
                        counts.get(goal) == 2 * period / group.goals().size(),
                        "unequal frequency " + goal);
        }
    }

    private void allTemplates() {
        int count = TaskGoal.values().length;
        UUID owner = player("AllGoals", count * 6);
        UUID worker = player("AllJobs", 0);
        for (var goal : TaskGoal.values()) {
            tasks.publish(owner, goal, goal.base(), 5, UUID.randomUUID()).join();
            var offer = mine(owner).getFirst();
            check(offer.goal() == goal && offer.status().equals("OPEN"), "publish " + goal);
            tasks.accept(worker, offer.id()).join();
            now.set(card(worker, offer.id()).startsAt());
            submit(worker, goal.ruleKey(), goal.base());
            check(card(owner, offer.id()).status().equals("DONE"), "complete " + goal);
            tasks.collect(worker).join();
        }
        wallet(owner, 0, 0);
        wallet(worker, count * 5, 0);
        ledger(worker, "TASK_REWARD", count, count * 5);
    }

    private void escrow() {
        UUID owner = player("Poster", 100);
        UUID other = player("Other", 12);
        UUID request = UUID.randomUUID();
        check(
                TaskService.fee(5) == 1
                        && TaskService.fee(10) == 1
                        && TaskService.fee(11) == 2
                        && TaskService.fee(200) == 20,
                "fee rounding");
        for (int[] input : new int[][] {{0, 5}, {10001, 5}, {1, 4}, {1, 201}}) {
            tasks.publish(owner, TaskGoal.STONE, input[0], input[1], UUID.randomUUID()).join();
        }
        tasks.publish(other, TaskGoal.STONE, 1, 11, UUID.randomUUID()).join();
        check(
                mine(owner).isEmpty() && mine(other).isEmpty(),
                "invalid or underfunded postings rejected");
        wallet(other, 12, 0);
        CompletableFuture.allOf(
                        tasks.publish(owner, TaskGoal.STONE, 20, 11, request),
                        tasks.publish(owner, TaskGoal.STONE, 20, 11, request))
                .join();
        tasks.publish(owner, TaskGoal.GLASS, 99, 40, request).join();
        check(mine(owner).size() == 1, "one posting per confirmation even under retry");
        Card post = mine(owner).getFirst();
        check(
                post.own()
                        && post.goal() == TaskGoal.STONE
                        && post.target() == 20
                        && post.reward() == 11
                        && post.fee() == 2
                        && post.status().equals("OPEN"),
                "immutable posting and escrow");
        wallet(owner, 87, 0);
        ledger(owner, "TASK_POST", 1, -11);
        ledger(owner, "TASK_FEE", 1, -2);
        tasks.accept(owner, post.id()).join();
        tasks.cancel(other, post.id()).join();
        check(
                card(owner, post.id()).status().equals("OPEN"),
                "no self-assignment or third-party cancellation");
        CompletableFuture.allOf(tasks.cancel(owner, post.id()), tasks.cancel(owner, post.id()))
                .join();
        tasks.maintain().join();
        tasks.collect(owner).join();
        tasks.publish(owner, TaskGoal.STONE, 20, 11, request).join();
        check(
                mine(owner).size() == 1 && card(owner, post.id()).status().equals("CANCELLED"),
                "closed posting stays closed");
        wallet(owner, 98, 0);
        ledger(owner, "TASK_REFUND", 1, 11);
    }

    private void raceForOneOffer() {
        UUID owner = player("Client", 100);
        UUID first = player("First", 0), second = player("Second", 0);
        long id = post(owner, 20, 11);
        CompletableFuture.allOf(tasks.accept(first, id), tasks.accept(second, id)).join();
        var active = card(owner, id);
        check(
                active.status().equals("TAKEN")
                        && active.startsAt() > now.get()
                        && active.startsAt() <= now.get() + 5
                        && active.startsAt() % 5 == 0,
                "aligned worker start");
        UUID winner = active.worker().equals("First") ? first : second;
        UUID other = winner.equals(first) ? second : first;
        check(card(winner, id).assigned() && mine(other).isEmpty(), "exactly one winner");
        tasks.cancel(owner, id).join();
        tasks.abandon(other, id).join();
        now.set(active.startsAt());
        var work = new TaskProgress();
        work.record(other, STONE, now.get(), 20);
        work.record(winner, STONE, active.startsAt() - 5, 20);
        work.record(winner, "place/minecraft:stone", now.get(), 20);
        work.record(winner, "mine/minecraft:deepslate", now.get(), 20);
        work.record(winner, STONE, now.get(), 7);
        commit(work);
        check(
                card(winner, id).progress() == 7,
                "only this worker's correct actions after acceptance");
        tasks.abandon(winner, id).join();
        check(
                card(owner, id).status().equals("OPEN") && card(owner, id).progress() == 0,
                "abandon resets progress");
        tasks.accept(other, id).join();
        var resumed = card(other, id);
        now.set(resumed.startsAt());
        submit(other, STONE, 19);
        tasks.maintain().join();
        wallet(other, 0, 0);
        check(card(other, id).progress() == 19, "no inherited progress");
        db.transaction(
                        c -> {
                            var savepoint = c.setSavepoint();
                            var last = new TaskProgress();
                            last.record(other, STONE, now.get(), 1);
                            last.apply(c);
                            c.rollback(savepoint);
                            return null;
                        })
                .join();
        var reverted = card(other, id);
        check(
                reverted.progress() == 19
                        && reverted.status().equals("TAKEN")
                        && !reverted.pending(),
                "rolled back work neither completes the task nor queues a payment");
        submit(other, STONE, Long.MAX_VALUE);
        var done = card(other, id);
        check(
                done.progress() == 20 && done.status().equals("DONE") && done.pending(),
                "target capped, reserved for worker");
        submit(other, STONE, 1);
        tasks.cancel(owner, id).join();
        tasks.collect(winner).join();
        CompletableFuture.allOf(tasks.collect(other), tasks.collect(other)).join();
        tasks.maintain().join();
        wallet(owner, 87, 0);
        wallet(winner, 0, 0);
        wallet(other, 11, 0);
        ledger(other, "TASK_REWARD", 1, 11);
        ledger(owner, "TASK_REFUND", 0, 0);
        check(!card(other, id).pending(), "claim cleared after credit");
    }

    private void oneWorkerSlot() {
        UUID owner = player("Multi", 100);
        UUID worker = player("Solo", 0);
        long one = post(owner, 4, 10);
        long two = post(owner, 5, 10);
        post(owner, 6, 10);
        tasks.publish(owner, TaskGoal.STONE, 7, 10, UUID.randomUUID()).join();
        wallet(owner, 67, 0);
        check(mine(owner).size() == 3, "publisher limit before charging");
        CompletableFuture.allOf(tasks.accept(worker, one), tasks.accept(worker, two)).join();
        check(
                mine(worker).size() == 1
                        && mine(owner).stream().filter(c -> c.status().equals("TAKEN")).count()
                                == 1,
                "one worker cannot reserve two offers");
        tasks.abandon(worker, mine(worker).getFirst().id()).join();
        for (Card c : mine(owner)) tasks.cancel(owner, c.id()).join();
        tasks.maintain().join();
        wallet(owner, 97, 0);
    }

    private void systemRotation() {
        UUID a = player("Morning", 0), b = player("Noon", 0);
        List<Card> choices = daily(a);
        check(
                choices.size() == 6 && choices.stream().map(Card::goal).distinct().count() == 6,
                "six daily choices");
        check(choices.equals(daily(b)), "same offer set, separate claims");
        long day = now.get() / DAY;
        for (int oldSlot = 1; oldSlot <= 3; oldSlot++)
            tasks.accept(a, -(day * 10 + oldSlot)).join();
        var stale = TaskService.dailyCard(0, day + 1).goal().dailyId(day);
        tasks.accept(a, stale).join();
        check(
                mine(a).isEmpty() && daily(a).equals(choices),
                "legacy slot or inactive goal must not consume today's choice");
        var option =
                choices.stream().filter(c -> c.goal() == TaskGoal.STONE).findFirst().orElseThrow();
        check(
                option.reward() == 5
                        && option.fee() == 0
                        && option.target() == option.goal().base(),
                "daily template");
        long other = choices.getLast().id();
        CompletableFuture.allOf(tasks.accept(a, other), tasks.accept(a, choices.get(3).id()))
                .join();
        check(mine(a).size() == 1 && daily(a).isEmpty(), "parallel claims share one slot");
        tasks.abandon(a, mine(a).getFirst().id()).join();
        check(choices.equals(daily(a)), "abandoned daily choice released");
        CompletableFuture.allOf(tasks.accept(a, option.id()), tasks.accept(b, option.id())).join();
        Card aTask = mine(a).getFirst(), bTask = mine(b).getFirst();
        check(
                aTask.id() > 0 && bTask.id() > 0 && aTask.id() != bTask.id(),
                "per-player daily claims");
        now.set(aTask.startsAt());
        submit(a, STONE, aTask.target());
        tasks.maintain().join();
        tasks.accept(a, other).join();
        tasks.abandon(a, aTask.id()).join();
        check(
                daily(a).isEmpty()
                        && mine(a).size() == 1
                        && card(a, aTask.id()).status().equals("DONE"),
                "daily quota cannot be bypassed with an old button");
        wallet(a, 5, 5);
        ledger(a, "TASK_REWARD", 1, 5);
        now.set(option.expiresAt() + 60);
        tasks.maintain().join();
        wallet(b, 0, 0);
        check(card(b, bTask.id()).status().equals("EXPIRED"), "system timeout");
        check(
                daily(a).size() == 6
                        && daily(b).size() == 6
                        && daily(a).stream().noneMatch(choices::contains),
                "next UTC day refreshed");
        tasks.accept(a, option.id()).join();
        check(mine(a).size() == 1, "expired negative id cannot select a different daily");
        tasks.accept(a, daily(a).getFirst().id()).join();
        check(daily(a).isEmpty() && mine(a).size() == 2, "new daily quota usable");
    }

    private void expiry() {
        UUID owner = player("LatePoster", 100);
        UUID late = player("LateWorker", 0);
        UUID onTime = player("Timely", 0);
        long open = post(owner, 7, 10);
        long missed = post(owner, 8, 10);
        long kept = post(owner, 9, 10);
        tasks.accept(late, missed).join();
        tasks.accept(onTime, kept).join();
        long end = card(owner, missed).expiresAt();
        now.set(end + 59);
        tasks.accept(player("LateClaim", 0), open).join();
        tasks.cancel(owner, open).join();
        tasks.abandon(late, missed).join();
        tasks.maintain().join();
        check(
                card(owner, open).status().equals("OPEN")
                        && card(late, missed).status().equals("TAKEN"),
                "closed to edits while waiting for captured work");
        var work = new TaskProgress();
        work.record(late, STONE, end, 8);
        work.record(onTime, STONE, end - 5, 9);
        commit(work);
        check(
                card(late, missed).progress() == 0 && card(onTime, kept).status().equals("DONE"),
                "capture deadline is exclusive, prior bucket can arrive in grace period");
        now.set(end + 60);
        tasks.maintain().join();
        tasks.maintain().join();
        check(
                card(owner, open).status().equals("EXPIRED")
                        && card(owner, missed).status().equals("EXPIRED"),
                "unclaimed and claimed postings expire");
        wallet(owner, 87, 0);
        wallet(late, 0, 0);
        wallet(onTime, 10, 0);
        ledger(owner, "TASK_REFUND", 2, 20);
        ledger(onTime, "TASK_REWARD", 1, 10);
    }

    private void overflow() {
        UUID owner = player("MaxOwner", Integer.MAX_VALUE);
        UUID worker = player("MaxWorker", Integer.MAX_VALUE);
        long id = post(owner, 1, 20);
        tasks.accept(worker, id).join();
        now.set(card(worker, id).startsAt());
        submit(worker, STONE, 1);
        tasks.maintain().join();
        tasks.collect(worker).join();
        check(card(worker, id).pending(), "insufficient balance room retains worker claim");
        ledger(worker, "TASK_REWARD", 0, 0);
        adjust(worker, -20);
        now.addAndGet(301);
        tasks.maintain().join();
        tasks.collect(worker).join();
        wallet(worker, Integer.MAX_VALUE, 0);
        ledger(worker, "TASK_REWARD", 1, 20);
        long refund = post(owner, 2, 20);
        adjust(owner, 44);
        tasks.cancel(owner, refund).join();
        check(card(owner, refund).pending(), "insufficient balance room retains refund");
        ledger(owner, "TASK_REFUND", 0, 0);
        adjust(owner, -20);
        tasks.collect(owner).join();
        tasks.collect(owner).join();
        wallet(owner, Integer.MAX_VALUE, 0);
        ledger(owner, "TASK_REFUND", 1, 20);
    }

    private List<Card> daily(UUID player) {
        return tasks.board(player).join().offers().stream().filter(c -> c.id() < 0).toList();
    }

    private List<Card> mine(UUID player) {
        return tasks.board(player).join().mine();
    }

    private Card card(UUID player, long id) {
        return mine(player).stream().filter(c -> c.id() == id).findFirst().orElseThrow();
    }

    private long post(UUID owner, int target, int reward) {
        tasks.publish(owner, TaskGoal.STONE, target, reward, UUID.randomUUID()).join();
        return mine(owner).stream()
                .filter(c -> c.target() == target && c.status().equals("OPEN"))
                .findFirst()
                .orElseThrow()
                .id();
    }

    private void submit(UUID player, String key, long count) {
        var work = new TaskProgress();
        work.record(player, key, now.get(), count);
        commit(work);
    }

    private void commit(TaskProgress work) {
        db.transaction(
                        c -> {
                            work.apply(c);
                            return null;
                        })
                .join();
    }

    private UUID player(String name, int balance) {
        UUID id = UUID.randomUUID();
        accounts.registerPlayer(id, name).join();
        if (balance != 0) adjust(id, balance);
        return id;
    }

    private void adjust(UUID player, int amount) {
        check(
                db.transaction(
                                c ->
                                        EconomyLedger.change(
                                                c,
                                                player,
                                                amount,
                                                false,
                                                "EXTERNAL",
                                                "contribution:test",
                                                "task balance fixture",
                                                "fixture",
                                                UUID.randomUUID()))
                        .join()
                        .success(),
                "setup balance");
    }

    private void wallet(UUID player, int expected, int income) {
        var wallet = accounts.account(AccountTarget.byUuid(player)).join().orElseThrow();
        check(
                wallet.balance() == expected && wallet.totalIncome() == income,
                "expected balance " + expected + " and income " + income + ", saw " + wallet);
    }

    private void ledger(UUID player, String type, int count, int amount) {
        db.transaction(
                        c -> {
                            try (var q =
                                    c.prepareStatement(
                                            "SELECT COUNT(*),COALESCE(SUM(amount),0) FROM"
                                                + " contribution_transaction WHERE player_uuid=?"
                                                + " AND source='contribution:task' AND type=?")) {
                                q.setBytes(1, AccountService.uuidBytes(player));
                                q.setString(2, type);
                                try (var r = q.executeQuery()) {
                                    check(
                                            r.next()
                                                    && r.getInt(1) == count
                                                    && r.getLong(2) == amount,
                                            "expected "
                                                    + count
                                                    + " "
                                                    + type
                                                    + " rows totaling "
                                                    + amount);
                                }
                            }
                            return null;
                        })
                .join();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
