package smoke;

import cn.contribution.raid.RaidEngine;
import cn.contribution.raid.world.RaidConstruction;
import cn.contribution.raid.world.RaidGround;
import cn.contribution.raid.world.RaidLayout;
import cn.contribution.raid.world.RaidLayout.Spot;
import cn.contribution.raid.world.RaidLayout.Theme;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Loaded only by the disposable Fabric GameTestServer. No players, real chunks and block entities.
 */
public final class ArenaGameTest {
    @GameTest(maxTicks = 80000)
    public void recycle(GameTestHelper context) {
        if (RaidEngine.current() != null) context.fail("Unmarked worlds must not enable the raid");
        new Trial(context).tick();
    }

    private static final class Trial {
        final GameTestHelper test;
        final ServerLevel level;
        final List<Long> samples = new ArrayList<>();
        final boolean allSlots = Boolean.getBoolean("smoke.allSlots");
        final RaidConstruction construction = new RaidConstruction();
        final RaidGround hub;
        RaidGround area, neighbour, third, fourth;
        final long[] firstWrite = new long[4];
        final long[] complete = new long[4];
        int phase;
        Entity stale, bystander;
        Spot cache, core, obstacle;
        final Spot edge=new Spot(171,171);

        Trial(GameTestHelper test) {
            this.test = test;
            level = test.getLevel();
            hub = new RaidGround(level, 0, RaidLayout.lobby());
            area = submit(1, Theme.DEPOT, 5101);
            neighbour = submit(2, Theme.FROST, 5102);
            if (allSlots) {
                third = submit(3, Theme.FORGE, 5103);
                fourth = submit(4, Theme.GROVE, 5104);
            }
        }

        private RaidGround submit(int slot, Theme theme, int seed) {
            var ground = new RaidGround(level, slot, RaidLayout.create(theme, seed));
            construction.submit(
                    ground,
                    thrown -> {
                        throw thrown;
                    });
            return ground;
        }

        private int total() {
            return hub.changes()
                    + area.changes()
                    + neighbour.changes()
                    + (allSlots ? third.changes() + fourth.changes() : 0);
        }

        private boolean observe(int index, RaidGround ground) {
            if (firstWrite[index] == 0 && ground.changes() > 0) firstWrite[index] = test.getTick();
            if (complete[index] == 0 && ground.ready()) complete[index] = test.getTick();
            return ground.ready();
        }

        private void concurrentRestart() {
            neighbour.close();
            third.close();
            fourth.close();
            java.util.Arrays.fill(firstWrite, 0);
            java.util.Arrays.fill(complete, 0);
            neighbour = submit(2, Theme.REEF, 5202);
            third = submit(3, Theme.DUNE, 5203);
            fourth = submit(4, Theme.BLOOM, 5204);
        }

        private Entity marker(boolean managed) {
            var label = new Display.TextDisplay(EntityTypes.TEXT_DISPLAY, level);
            label.snapTo(area.x() + .5, RaidGround.FLOOR + 3, area.z() + .5, 0, 0);
            if (managed) label.addTag(RaidGround.TAG);
            if (!level.addFreshEntity(label)) test.fail("Marker was not added");
            return label;
        }

        void tick() {
            try {
                int before = total();
                var begin = System.nanoTime();
                long deadline = begin + RaidConstruction.budget(level.getServer().getAverageTickTimeNanos());
                hub.advance(deadline);
                construction.advance(deadline);
                long elapsed = System.nanoTime() - begin;
                boolean writes = total() != before;
                if (writes) {
                    samples.add(elapsed);
                    if (elapsed >= 9_000_000L)
                        System.out.println("ARENA_OUTLIER ns=" + elapsed + " epochEndMs="
                                + System.currentTimeMillis() + " gameTick=" + test.getTick()
                                + " changes=" + (total() - before));
                }
                boolean done = observe(0, area) & observe(1, neighbour);
                if (allSlots) done &= observe(2, third) & observe(3, fourth);
                if (done && hub.ready()) {
                    System.out.println(
                            "ARENA_STEP phase="
                                    + phase
                                    + " t="
                                    + test.getTick()
                                    + " writes="
                                    + area.changes()
                                    + "/"
                                    + neighbour.changes()
                                    + "/"
                                    + hub.changes());
                    if (allSlots && phase < 2) {
                        System.out.println(
                                "ARENA_FAIR phase="
                                        + phase
                                        + " start="
                                        + java.util.Arrays.toString(firstWrite)
                                        + " ready="
                                        + java.util.Arrays.toString(complete));
                        // Warm chunk tickets allow all four fields to start before the first
                        // finishes.
                        if (phase == 1
                                && java.util.Arrays.stream(firstWrite).max().getAsLong()
                                        >= java.util.Arrays.stream(complete).min().getAsLong())
                            test.fail("An arena starved while others recycled");
                    }
                    area.open();
                    if (phase == 0) {
                        hub.open();
                        hub.replace(new Spot(0, 4), 0, "emerald_block");
                    }
                    if (phase == 0 || allSlots && phase == 1) {
                        if (!level.getBlockState(neighbour.pos(neighbour.layout().centre(), 1)).is(Blocks.CRYING_OBSIDIAN))
                            test.fail("Second arena didn't reset");
                        neighbour.open();
                        neighbour.replace(neighbour.layout().centre(), 1, "diamond_block");
                        if (allSlots) {
                            for (var other : List.of(third, fourth)) {
                                if (!level.getBlockState(other.pos(other.layout().centre(), 1))
                                        .is(Blocks.CRYING_OBSIDIAN))
                                    test.fail("Additional arena didn't reset");
                                other.open();
                                other.replace(other.layout().centre(), 1, "gold_block");
                            }
                        }
                    }
                    verify();
                    if (phase == 2) {
                        Collections.sort(samples);
                        System.out.println(
                                "ARENA_RESET_PASS writeTicks="
                                        + samples.size()
                                        + " p50ns="
                                        + samples.get(samples.size() / 2)
                                        + " p95ns="
                                        + samples.get(samples.size() * 95 / 100)
                                        + " maxns="
                                        + samples.getLast());
                        close();
                        test.succeed();
                        return;
                    }
                    if(phase==1){
                        area.replace(edge,1,"barrel");
                        area.replace(edge,18,"diamond_block");
                    }
                    area.replace(obstacle, 2, "iron_block");
                    area.replace(cache, 1, "stripped_spruce_log");
                    area.replace(core, 1, "verdant_froglight");
                    area.close();
                    // Stale managed and unrelated objects emulate a save after an interrupted run.
                    if (bystander == null) bystander = marker(false);
                    stale = marker(true);
                    phase++;
                    if (allSlots && phase == 1) concurrentRestart();
                    area = submit(1, phase == 1 ? Theme.DUNE : Theme.ARCHIVE, 5102 + phase);
                }
                // The GameTestServer advances thousands of ticks per second. Allow its chunk
                // workers real CPU time while waiting for ticket futures.
                if (!writes) java.util.concurrent.locks.LockSupport.parkNanos(1_000_000L);
                if (test.getTick() > 79000) test.fail("Arena load timeout " + area.progress());
                test.runAfterDelay(1, this::tick);
            } catch (RuntimeException ex) {
                close();
                throw ex;
            }
        }

        void verify() {
            core=area.layout().centre();
            cache=area.layout().sites().values().stream().filter(RaidLayout.Site::patrolCache).findFirst().orElseThrow().at();
            obstacle=area.layout().entries(false).getFirst();
            if (phase == 2 && !level.getBlockState(area.pos(edge, -1)).is(Blocks.BARRIER))
                test.fail("Expected invisible subfloor under retiring column");
            if(phase==2&&(!level.getBlockState(area.pos(edge,0)).isAir()
                    || !level.getBlockState(area.pos(edge,1)).isAir()
                    || level.getBlockEntity(area.pos(edge,1))!=null
                    || !level.getBlockState(area.pos(edge,18)).isAir()))
                test.fail("Old field outside the smaller footprint wasn't fully cleared");
            for(var site:area.layout().sites().values()){
                var at=site.at();
                var actual=level.getBlockState(area.pos(at,site.height()));
                var expected=RaidGround.resolve(area.layout().material(at.x(),site.height(),at.z()));
                if(actual!=expected)test.fail("Mismatched site "+site+" "+actual+" "+expected);
            }
            var map=area.layout();
            for(int x=-map.radiusX();x<=map.radiusX();x+=8)for(int z=-map.radiusZ();z<=map.radiusZ();z+=8){
                for(int y=0;y<RaidLayout.HEIGHT;y++){
                    var id=map.material(x,y,z);
                    var actual=level.getBlockState(area.pos(new Spot(x,z),y));
                    if(id==null?!actual.isAir():RaidGround.resolve(id)!=actual)
                        test.fail("Terrain mismatch "+map.theme()+" "+x+" "+y+" "+z+" "+actual+" expected "+id);
                }
            }
            if (!level.getBlockState(area.pos(cache, 1)).is(Blocks.BARREL)
                    || level.getBlockEntity(area.pos(cache, 1)) == null
                    || !level.getBlockState(area.pos(core, 1)).is(Blocks.CRYING_OBSIDIAN)
                    || !level.getBlockState(area.pos(obstacle, 2)).isAir())
                test.fail(Component.literal("Arena state was not restored"));
            if (!level.getBlockState(neighbour.pos(neighbour.layout().centre(), 1)).is(Blocks.DIAMOND_BLOCK)
                    || !level.getBlockState(hub.pos(new Spot(0, 4), 0)).is(Blocks.EMERALD_BLOCK))
                test.fail("Recycled the wrong slot");
            if (allSlots
                    && (!level.getBlockState(third.pos(third.layout().centre(), 1)).is(Blocks.GOLD_BLOCK)
                            || !level.getBlockState(fourth.pos(fourth.layout().centre(), 1)).is(Blocks.GOLD_BLOCK)))
                test.fail("Overwrote an additional arena");
            if (phase > 0 && (!stale.isRemoved() || bystander.isRemoved()))
                test.fail("Stale entity filtering failed");
        }

        void close() {
            area.close();
            neighbour.close();
            hub.close();
            if (allSlots) {
                third.close();
                fourth.close();
            }
            if (bystander != null) bystander.discard();
        }
    }
}
