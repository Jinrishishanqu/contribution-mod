package cn.contribution.landmark;

import static cn.contribution.landmark.FacilityWatchStore.*;

import cn.contribution.ContributionMod;
import cn.contribution.account.AccountService;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The game thread owns capture, scopes and buffer swaps. JDBC and building the position index run
 * on the database executor. Never look up a chunk while recording a state change.
 */
public final class FacilityMonitor implements AutoCloseable {
    private static final AtomicLong generation = new AtomicLong();
    private static volatile FacilityMonitor active;
    private final DatabaseService db;
    private final String node;
    final FacilityWatchStore store;
    private final Thread owner;
    private FacilityWatchIndex index = FacilityWatchIndex.EMPTY;
    private long requested = -1;
    private CompletableFuture<FacilityWatchIndex> loading;
    private CompletableFuture<Void> writing;
    private Batch retry;
    private Scope scope;
    private int lastFailure;
    private int nextRefresh;
    private final Buffer pending = new Buffer();

    public FacilityMonitor(DatabaseService db, String node) {
        this.db = db;
        this.node = node;
        store = new FacilityWatchStore(db);
        owner = Thread.currentThread();
    }

    public static void changed() {
        generation.incrementAndGet();
    }

    // No callback objects, stringification, stream traversal or boxed position keys on misses.
    public static void block(Level level, BlockPos p, BlockState before, BlockState after) {
        FacilityMonitor m = active;
        if (m == null || !(level instanceof ServerLevel) || Thread.currentThread() != m.owner)
            return;
        var pos = p.asLong();
        if (!m.index.candidate(pos)) return;
        var slots = m.index.at(level.dimension().identifier(), pos);
        if (slots == null) return;
        var action = m.scope;
        String player = null;
        if (action != null && action.level == level && action.pos == pos) {
            player = action.name;
            action.seen = true;
        }
        m.pending.add(slots, pos, before, after, player);
    }

    // Scoped attribution never leaks to neighbouring redstone, delayed ticks or another world.
    public static Scope begin(ServerPlayer player, Level level, BlockPos p) {
        var m = active;
        if (m == null || Thread.currentThread() != m.owner || !(level instanceof ServerLevel))
            return null;
        long pos = p.asLong();
        if (!m.index.candidate(pos)) return null;
        var hits = m.index.at(level.dimension().identifier(), pos);
        if (hits == null) return null;
        var current = new Scope(m, m.scope, level, pos, player.getGameProfile().name(), hits);
        m.scope = current;
        return current;
    }

    public static final class Scope implements AutoCloseable {
        final FacilityMonitor monitor;
        final Scope outer;
        final Level level;
        final long pos;
        final String name;
        final Region[] hits;
        boolean seen;

        Scope(FacilityMonitor m, Scope parent, Level level, long pos, String name, Region[] slots) {
            this.monitor = m;
            this.outer = parent;
            this.level = level;
            this.pos = pos;
            this.name = name;
            this.hits = slots;
        }

        public void completedUse(BlockPos p) {
            if (!seen && level.hasChunkAt(p)) {
                var state = level.getBlockState(p);
                monitor.pending.add(hits, pos, state, state, name);
            }
        }

        @Override
        public void close() {
            monitor.scope = outer;
            if (outer != null && seen && outer.level == level && outer.pos == pos)
                outer.seen = true;
        }
    }

    record Sample(
            Region area,
            long pos,
            long ms,
            BlockState before,
            BlockState after,
            String actor,
            long merged) {
        private static String describe(BlockState state) {
            String s = state.toString();
            if (s.startsWith("Block{")) {
                int end = s.indexOf('}');
                if (end >= 6) s = s.substring(6, end) + s.substring(end + 1);
            }
            return s.length() > 1024 ? s.substring(0, 1023) + "…" : s;
        }

        Row row() {
            boolean player = actor != null;
            if (merged > 0)
                return new Row(
                        0,
                        area.revision(),
                        ms,
                        player ? "player" : "auto",
                        player ? "玩家交互汇总" : "自动变化汇总",
                        area.box().coords(),
                        "超出逐条记录预算",
                        "合并 " + merged + " 次，未保留逐条明细");
            var lo = area.box().min();
            String xyz = BlockPos.getX(pos) + " " + BlockPos.getY(pos) + " " + BlockPos.getZ(pos);
            String a = describe(before);
            return new Row(
                    0,
                    area.revision(),
                    ms,
                    player ? "player" : "auto",
                    player ? actor : "自动 / 来源未知",
                    lo.realm() + " · " + xyz,
                    a,
                    before == after ? "状态未变化" : describe(after));
        }
    }

    record Batch(byte[] key, List<Sample> samples) {}

    private static final class Counter {
        int actions, changes;
        long extraActions, extraChanges;
    }

    static final class Buffer {
        static final int PER_REGION = 64, PER_NODE = 256;
        private final Map<Region, Counter> counters = new LinkedHashMap<>();
        private List<Sample> events = new ArrayList<>();
        private int actions, changes;
        // One immutable hit array identifies the complete fan-out, including revisions.
        // After every target has run out of automatic slots, count repeated changes once.
        private Region[] saturated;
        private long repeated;

        private void flushRepeated() {
            if (repeated != 0) {
                for (Region r : saturated) counters.get(r).extraChanges += repeated;
                repeated = 0;
            }
            saturated = null;
        }

        void add(Region[] hits, long pos, BlockState before, BlockState after, String actor) {
            if (actor == null && hits == saturated) {
                repeated++;
                return;
            }
            boolean allSuppressed = actor == null;
            for (Region r : hits) {
                var counter = counters.computeIfAbsent(r, k -> new Counter());
                if (actor != null) {
                    if (actions >= PER_NODE || counter.actions >= PER_REGION) {
                        counter.extraActions++;
                        continue;
                    }
                    counter.actions++;
                    actions++;
                } else {
                    if (changes >= PER_NODE || counter.changes >= PER_REGION) {
                        counter.extraChanges++;
                        continue;
                    }
                    allSuppressed = false;
                    counter.changes++;
                    changes++;
                }
                events.add(new Sample(r, pos, System.currentTimeMillis(), before, after, actor, 0));
            }
            if (allSuppressed) {
                flushRepeated();
                saturated = hits;
            }
        }

        Batch drain() {
            if (events.isEmpty()) return null;
            flushRepeated();
            long now = System.currentTimeMillis();
            counters.forEach(
                    (r, c) -> {
                        if (c.extraChanges > 0)
                            events.add(new Sample(r, 0, now, null, null, null, c.extraChanges));
                        if (c.extraActions > 0)
                            events.add(new Sample(r, 0, now, null, null, "", c.extraActions));
                    });
            var batch = new Batch(AccountService.uuidBytes(UUID.randomUUID()), events);
            counters.clear();
            actions = 0;
            changes = 0;
            events = new ArrayList<>();
            return batch;
        }
    }

    public void tick(int tick) {
        if (loading != null && loading.isDone()) {
            try {
                index = loading.join();
                active = index.regions.isEmpty() ? null : this;
            } catch (CompletionException e) {
                warn(tick, e);
                nextRefresh = tick + 100;
            }
            loading = null;
        }
        if (db.state() != DatabaseState.AVAILABLE) return;
        long current = generation.get();
        if (loading == null && (requested != current || tick >= nextRefresh)) {
            requested = current;
            nextRefresh = tick + 100;
            var prior = index;
            loading =
                    db.transaction(
                            c -> {
                                var list = FacilityWatchStore.active(c, node);
                                return list.equals(prior.regions)
                                        ? prior
                                        : new FacilityWatchIndex(list);
                            });
        }
        if (tick % 40 == 0) {
            if (writing != null) {
                if (!writing.isDone()) return;
                try {
                    writing.join();
                    retry = null;
                } catch (CompletionException e) {
                    warn(tick, e);
                }
                writing = null;
            }
            if (retry == null) retry = pending.drain();
            if (retry != null) writing = store.append(retry);
        }
    }

    private void warn(int tick, Throwable t) {
        if (lastFailure == 0 || tick - lastFailure >= 1200) {
            lastFailure = tick;
            ContributionMod.LOGGER.warn("Facility watch sync delayed", t);
        }
    }

    @Override
    public void close() {
        if (active == this) active = null;
        try {
            if (retry != null) {
                if (writing != null)
                    try {
                        writing.join();
                        retry = null;
                    } catch (CompletionException ignored) {
                    }
                if (retry != null) store.append(retry).join();
            }
            var batch = pending.drain();
            if (batch != null) store.append(batch).join();
        } catch (CompletionException e) {
            ContributionMod.LOGGER.error(
                    "Could not persist pending facility watch changes at shutdown", e);
        }
    }
}
