package cn.contribution.landmark;

import static cn.contribution.landmark.FacilityWatchStore.*;
import static cn.contribution.landmark.Landmark.*;

import cn.contribution.account.AccountService;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.*;

import com.mojang.serialization.JsonOps;

import io.netty.buffer.Unpooled;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

public final class FacilityMonitorChecks {
    private static final Point point = new Point("survival", "minecraft:overworld", -1, 100, -1);
    private static final Identifier DIM = Identifier.parse(point.dimension());

    private static void check(boolean ok, String msg) {
        if (!ok) throw new AssertionError(msg);
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        boundaries();
        denseOverlap();
        var cfg = new ServerConfig();
        cfg.database.mode = "embedded";
        var file = Files.createTempDirectory(Path.of("build"), "watch-").resolve("contribution");
        try (var db = new DatabaseService(cfg, file)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "startup");
            shared(db, db);
        }
        System.out.println("FACILITY_MONITOR_PASS");
    }

    private static void boundaries() {
        var box = Box.parse(point, "-1 100 -1|-16 100 -16");
        check(box.volume() == 256, "inclusive max");
        for (String input :
                List.of(
                        "0 0 0|16 0 0",
                        "0 0 0|0 16 0",
                        "0 0 0|0 0 16",
                        "0 0 0|15 15 1",
                        "0 0 0|-2147483648 0 0",
                        "0 -2049 0|0 0 0",
                        "1e4 1 1|3 2 1",
                        "a",
                        "0 0 0 0 0")) {
            try {
                Box.parse(point, input);
                throw new AssertionError(input);
            } catch (IllegalArgumentException expected) {
            }
        }
        var a = new Region(1, 1, true, box);
        var b = new Region(2, 2, true, new Box(point, point));
        var index = new FacilityWatchIndex(List.of(a, b));
        long pos = BlockPos.asLong(-1, 100, -1);
        check(index.at(DIM, pos).length == 2, "overlap");
        for (int x = -16; x <= -1; x++)
            for (int z = -16; z <= -1; z++)
                check(index.candidate(BlockPos.asLong(x, 100, z)), "no false negatives");
        check(index.at(DIM, BlockPos.asLong(-16, 100, -16)).length == 1, "negative boundary");
        check(index.at(DIM, BlockPos.asLong(-17, 100, -16)) == null, "outside");
        check(index.at(Identifier.parse("minecraft:the_nether"), pos) == null, "wrong dimension");
        var buffer = new FacilityMonitor.Buffer();
        var target = index.at(DIM, pos);
        for (int i = 0; i < 100000; i++)
            buffer.add(
                    target,
                    pos,
                    Blocks.AIR.defaultBlockState(),
                    Blocks.STONE.defaultBlockState(),
                    null);
        buffer.add(
                target,
                pos,
                Blocks.AIR.defaultBlockState(),
                Blocks.STONE.defaultBlockState(),
                "user");
        var batch = buffer.drain();
        check(batch.samples().size() == 132 && buffer.drain() == null, "bounded pressure");
        check(
                batch.samples().stream().filter(s -> s.merged() == 99936).count() == 2,
                "per facility totals");
        check(
                batch.samples().stream().filter(s -> "user".equals(s.actor())).count() == 2,
                "separate player quota");
    }

    private static void denseOverlap() {
        check(!FacilityWatchIndex.EMPTY.candidate(0), "inactive filter");
        var regions = new ArrayList<Region>();
        for (int i = 0; i < 128; i++)
            regions.add(new Region(i + 1, 1, true, Box.parse(point, "-1 100 -1|-16 100 -16")));
        var isolated = new Point(point.server(), "minecraft:the_nether", -1, 100, -1);
        var other = new Region(129, 1, true, new Box(isolated, isolated));
        regions.add(other);
        var index = new FacilityWatchIndex(regions);
        long pos = BlockPos.asLong(-1, 100, -1);
        var hits = index.at(DIM, pos);
        check(
                Arrays.asList(hits).equals(regions.subList(0, 128)),
                "all overlapping watches in order");
        var separate = index.at(Identifier.parse(isolated.dimension()), pos);
        check(separate.length == 1 && separate[0] == other, "separate volume");
        var buffer = new FacilityMonitor.Buffer();
        // Exhaust the shared quota, switch dimensions and replace one watched revision.
        for (int n = 0; n < 100; n++) buffer.add(hits, pos, null, null, null);
        buffer.add(hits, pos, null, null, "human");
        for (int n = 0; n < 13; n++) buffer.add(separate, pos, null, null, null);
        var replacement = new Region(1, 2, true, new Box(point, point));
        var moved = new Region[] {replacement};
        for (int n = 0; n < 5; n++) buffer.add(moved, pos, null, null, null);
        for (int n = 0; n < 7; n++) buffer.add(hits, pos, null, null, null);
        var totals = new HashMap<Region, Long>();
        int player = 0;
        for (var s : buffer.drain().samples()) {
            if (s.actor() != null) player++;
            else totals.merge(s.area(), Math.max(1L, s.merged()), Long::sum);
        }
        check(player == 128, "auto overflow cannot consume player quota");
        for (Region hit : hits) check(totals.get(hit) == 107, "exact count per watch");
        check(totals.get(other) == 13 && totals.get(replacement) == 5, "separate revisions");
        buffer.add(hits, pos, null, null, null);
        var fresh = buffer.drain();
        check(
                fresh.samples().size() == 128
                        && fresh.samples().stream().allMatch(s -> s.merged() == 0),
                "reset on drain");
    }

    private static String wire(Dialog d) {
        var json = Dialog.DIRECT_CODEC.encodeStart(JsonOps.INSTANCE, d).getOrThrow();
        Dialog.DIRECT_CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        var buf = Unpooled.buffer();
        try {
            Dialog.CONTEXT_FREE_STREAM_CODEC.encode(buf, d);
            Dialog.CONTEXT_FREE_STREAM_CODEC.decode(buf);
        } finally {
            buf.release();
        }
        return json.toString();
    }

    public static void shared(DatabaseService db, DatabaseService other) {
        var cfg = new ServerConfig();
        var s = new FacilityWatchStore(db);
        var t = new FacilityWatchStore(other);
        var d = new LandmarkService(db, cfg);
        var a = new Player(UUID.randomUUID(), false);
        var b = new Player(UUID.randomUUID(), false);
        var visitor = new Player(UUID.randomUUID(), false);
        var accounts = new AccountService(db, cfg.serverId);
        String seed = UUID.randomUUID().toString().substring(0, 8);
        accounts.registerPlayer(a.id(), "A" + seed).join();
        accounts.registerPlayer(b.id(), "B" + seed).join();
        var data = new Details(seed, "机器", "开放", point, 1, "", "", "", "");
        var receipt = d.save(a, UUID.randomUUID(), 0, 0, data, "B" + seed).join();
        check(receipt.ok(), "create facility");
        long id = receipt.id();
        String at = "-1 100 -1|-1 100 -1";
        check(!t.change(visitor, id, 1, 0, at).join().ok(), "permission");
        var left = s.change(a, id, 1, 0, at);
        var right = t.change(b, id, 1, 0, at);
        CompletableFuture.allOf(left, right).join();
        check(left.join().ok() != right.join().ok(), "one winner");
        var v = t.view(visitor, id, "all", 1, 0).join();
        check(v.rows().size() == 1 && v.region().box().volume() == 1, "history");
        check(
                wire(FacilityMonitorCommands.dialog(v, a, "all", 1, 0, true)).contains("watcharea"),
                "edit form");
        check(
                !wire(FacilityMonitorCommands.dialog(v, visitor, "all", 1, 0, false))
                        .contains("/facility area "),
                "public page");
        var r = v.region();
        check(
                db.transaction(
                                c ->
                                        active(c, point.server()).contains(r)
                                                && !active(c, "other").contains(r))
                        .join(),
                "node filter");
        var off = Blocks.STONE_BUTTON.defaultBlockState();
        var on = off.setValue(BlockStateProperties.POWERED, true);
        long pos = BlockPos.asLong(-1, 100, -1);
        var buffer = new FacilityMonitor.Buffer();
        var hits = new Region[] {r};
        buffer.add(hits, pos, off, on, "A" + seed);
        buffer.add(hits, pos, on, off, null);
        var batch = buffer.drain();
        s.append(batch).join();
        t.append(batch).join();
        v = t.view(visitor, id, "all", 1, 0).join();
        check(
                v.rows().size() == 3
                        && v.rows().get(0).kind().equals("auto")
                        && v.rows().get(1).name().equals("A" + seed),
                "idempotent order");
        var row = v.rows().get(1);
        check(
                row.before().contains("powered=false") && row.after().contains("powered=true"),
                "button");
        var detail = t.view(visitor, id, "player", 1, row.id()).join();
        check(
                wire(FacilityMonitorCommands.dialog(detail, visitor, "player", 1, row.id(), false))
                        .contains("powered=true"),
                "event detail");
        check(s.change(a, id, 1, 1, "0 100 0|15 100 15").join().ok(), "relocate");
        buffer.add(hits, pos, off, on, null);
        s.append(buffer.drain()).join();
        check(t.view(visitor, id, "auto", 1, 0).join().rows().size() == 1, "stale previous window");
        check(d.archive(a, id, 1, false).join().ok(), "archive");
        check(!t.change(b, id, 2, 3, at).join().ok(), "read-only");
        check(t.view(visitor, id, "area", 1, 0).join().rows().size() == 3, "visible archive");
        check(d.archive(a, id, 2, true).join().ok(), "restore");
        check(t.view(b, id, "all", 1, 0).join().region().revision() == 4, "resume");
        check(s.change(a, id, 3, 4, null).join().ok(), "off");
        check(d.delete(a, id, 3).join().ok(), "delete");
        t.append(batch).join();
        check(t.view(visitor, id, "all", 1, 0).join() == null, "no resurrection");
        check(
                db.transaction(
                                c -> {
                                    try (var q =
                                            c.prepareStatement(
                                                    "SELECT COUNT(*) FROM facility_watch_log WHERE"
                                                            + " landmark_id=?")) {
                                        q.setLong(1, id);
                                        try (var rows = q.executeQuery()) {
                                            rows.next();
                                            return rows.getLong(1) == 0;
                                        }
                                    }
                                })
                        .join(),
                "delete cascade");
        System.out.println("SHARED_FACILITY_WATCH_PASS");
    }
}
