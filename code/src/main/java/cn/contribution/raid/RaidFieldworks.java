package cn.contribution.raid;

import cn.contribution.raid.RaidSession.Runner;
import cn.contribution.raid.world.RaidGround;
import cn.contribution.raid.world.RaidLayout.Kind;
import cn.contribution.raid.world.RaidLayout.Site;
import cn.contribution.raid.world.RaidLayout.Spot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.pattern.BlockInWorld;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Positions are part of the generated plan, never supplied by a player or inferred from block ID
 * alone.
 */
final class RaidFieldworks implements AutoCloseable {
    private record Installed(
            Spot pad, BlockPos bottom, Goods tool, String material, int until, Runner owner) {
        int height() {
            return tool == Goods.SCREEN ? 2 : 1;
        }
    }

    private final RaidSession game;
    private final List<Installed> placed = new ArrayList<>();

    RaidFieldworks(RaidSession game) {
        this.game = game;
    }

    private boolean visible(ServerPlayer p, BlockPos pos) {
        if (!game.live
                || p.level() != game.engine.level
                || p.gameMode() != GameType.ADVENTURE
                || !p.isAlive()
                || p.containerMenu != p.inventoryMenu
                || !p.isWithinBlockInteractionRange(pos, 0)) return false;
        var hit =
                game.engine.level.clip(
                        new ClipContext(
                                p.getEyePosition(),
                                Vec3.atCenterOf(pos),
                                ClipContext.Block.OUTLINE,
                                ClipContext.Fluid.NONE,
                                p));
        return hit.getType() == HitResult.Type.BLOCK && pos.equals(hit.getBlockPos());
    }

    /** Called on completion of real mining. Always suppress vanilla destruction and item drops. */
    void mine(ServerPlayer p, BlockPos pos) {
        var m = game.runners.get(p.getUUID());
        if (m == null || m.player != p || !visible(p, pos)) return;
        var ground = game.ground;
        var point = new Spot(pos.getX() - ground.x(), pos.getZ() - ground.z());
        Site site = ground.layout().sites().get(point);
        int h = pos.getY() - RaidGround.FLOOR;
        if (site == null || game.mission.opened(point) || h < 1 || h > 2) return;
        var state = p.level().getBlockState(pos);
        var tool = p.getMainHandItem();
        if (!tool.canBreakBlockInAdventureMode(new BlockInWorld(p.level(), pos, false))) return;
        if (site.kind() == Kind.SHUTTER
                && state.is(Blocks.MANGROVE_PLANKS)
                && RaidEquipment.AXE.equals(RaidGear.key(tool, game.run.id()))) {
            if (remove(m, site)) game.message(m, "拆开封板 · 通道已开");
        } else if (site.kind() == Kind.SEAM
                && h == 1
                && state.is(Blocks.DEEPSLATE_COPPER_ORE)
                && game.mission.buried(site)
                && game.belt.spend(m, Goods.BORER)) {
            excavate(m, site, RaidMission.Mining.PICK);
        }
    }

    void assay(Runner m, Site site) {
        var pos = game.ground.pos(site.at(), 1);
        if (!visible(m.player, pos)
                || !game.engine.level.getBlockState(pos).is(Blocks.DEEPSLATE_COPPER_ORE)) return;
        Goods mineral = game.mission.assay(site);
        if (mineral != null)
            game.message(m, "鉴定 · " + mineral.title + " · 可售 " + mineral.sale + " · 长按左键保留副格");
    }

    Runnable pressureDrill(Runner m) {
        for (var site : game.ground.layout().sites().values()) {
            if (!game.mission.buried(site)) continue;
            var pos = game.ground.pos(site.at(), 1);
            if (!visible(m.player, pos)
                    || !game.engine.level.getBlockState(pos).is(Blocks.DEEPSLATE_COPPER_ORE))
                continue;
            return () -> {
                excavate(m, site, RaidMission.Mining.PRESSURE);
                RaidCombat.effect(m.player, net.minecraft.world.effect.MobEffects.GLOWING, 120, 0);
            };
        }
        game.message(m, "走到可见的深层铜矿旁 · 零件未消耗");
        return null;
    }

    private void excavate(Runner m, Site site, RaidMission.Mining method) {
        if (!game.mission.dig(site, method)) throw new IllegalStateException("Vein already opened");
        game.ground.replace(site.at(), 1, "barrel");
        boolean rough = method == RaidMission.Mining.PRESSURE;
        if (rough) game.guards.investigate(m, true);
        game.navigate(m, site);
        game.message(m, rough ? "液压破矿 · 副格损毁，发光 6 秒 · 开桶取矿" : "精采完成 · 开桶取矿和额外物资");
    }

    boolean remove(Runner m, Site site) {
        if (site.kind() != Kind.SHUTTER || !game.mission.interact(m.bag, site).changed())
            return false;
        game.ground.replace(site.at(), 1, null);
        game.ground.replace(site.at(), 2, null);
        game.guards.investigate(m, true);
        return true;
    }

    boolean install(ServerPlayer p, BlockHitResult hit) {
        if (!game.live) return false;
        var m = game.runners.get(p.getUUID());
        if (m == null || m.player != p) return false;
        var item = game.belt.held(m);
        if (item == null || !item.installable()) return false;
        var pos = hit.getBlockPos();
        if (pos.getY() != RaidGround.FLOOR || hit.getDirection() != Direction.UP) return false;
        var pad = new Spot(pos.getX() - game.ground.x(), pos.getZ() - game.ground.z());
        var level = game.engine.level;
        if (!game.ground.layout().pads().contains(pad)
                || !level.getBlockState(pos).is(Blocks.CHISELED_COPPER.waxed().unaffected())
                || !visible(p, pos)
                || !p.getMainHandItem()
                        .canPlaceOnBlockInAdventureMode(new BlockInWorld(level, pos, false))) {
            game.message(m, "只能装在有錾纹的铜座顶面 · 未消耗");
            return true;
        }
        var bottom = pos.above();
        if (!level.isEmptyBlock(bottom)
                || !level.isEmptyBlock(bottom.above())
                || !level.getEntities(
                                (net.minecraft.world.entity.Entity) null,
                                new AABB(bottom).expandTowards(0, 1, 0),
                                e ->
                                        e instanceof net.minecraft.world.entity.LivingEntity
                                                && e.isAlive())
                        .isEmpty()
                || placed.stream().anyMatch(v -> v.pad.equals(pad))) {
            game.message(m, "铜座被占用 · 未消耗");
            return true;
        }
        var installed =
                switch (item) {
                    case SCREEN ->
                            new Installed(pad, bottom, item, "tinted_glass", game.elapsed + 480, m);
                    case UPDRAFT ->
                            new Installed(pad, bottom, item, "slime_block", game.elapsed + 600, m);
                    case BIVOUAC ->
                            new Installed(pad, bottom, item, "shroomlight", game.elapsed + 400, m);
                    default -> throw new IllegalStateException();
                };
        if (!game.belt.spend(m, item)) return true;
        placed.add(installed);
        for (int h = 1; h <= installed.height(); h++)
            game.ground.replace(pad, h, installed.material);
        game.message(
                m, "已部署" + item.title + " · " + (installed.until - game.elapsed) / 20 + " 秒后收回");
        return true;
    }

    void tick() {
        if (placed.isEmpty()) return;
        int now = game.elapsed;
        for (int i = placed.size() - 1; i >= 0; i--) {
            var device = placed.get(i);
            if (now >= device.until) {
                clear(device);
                placed.remove(i);
                continue;
            }
            if (device.tool == Goods.SCREEN) continue;
            boolean lamp = device.tool == Goods.BIVOUAC;
            if (lamp && (device.until - now) % 40 != 1) continue;
            var at = Vec3.atBottomCenterOf(device.bottom.above());
            for (var m : game.runners.values()) {
                var p = m.player;
                if (lamp) {
                    if (game.run.contested() && m != device.owner) continue;
                    if (p.distanceToSqr(at) > 36 || p.getHealth() >= p.getMaxHealth()) continue;
                    if (game.engine
                                    .level
                                    .clip(
                                            new ClipContext(
                                                    at.add(0, .1, 0),
                                                    p.getEyePosition(),
                                                    ClipContext.Block.COLLIDER,
                                                    ClipContext.Fluid.NONE,
                                                    p))
                                    .getType()
                            == HitResult.Type.MISS) p.heal(1);
                } else if (now >= m.nextSpring
                        && p.onGround()
                        && !p.isShiftKeyDown()
                        && p.distanceToSqr(at) < .58) {
                    m.nextSpring = now + 25;
                    p.setDeltaMovement(p.getDeltaMovement().x, 1.04, p.getDeltaMovement().z);
                    p.syncVelocity = true;
                    RaidCombat.effect(p, MobEffects.SLOW_FALLING, 78, 0);
                }
            }
            if (lamp || now % 20 == 0)
                game.engine.level.sendParticles(
                        lamp ? ParticleTypes.HAPPY_VILLAGER : ParticleTypes.CLOUD,
                        at.x,
                        at.y + .2,
                        at.z,
                        5,
                        .35,
                        .2,
                        .35,
                        .025);
        }
    }

    private void clear(Installed device) {
        var expected =
                switch (device.tool) {
                    case SCREEN -> Blocks.TINTED_GLASS;
                    case BIVOUAC -> Blocks.SHROOMLIGHT;
                    case UPDRAFT -> Blocks.SLIME_BLOCK;
                    default -> throw new IllegalStateException();
                };
        for (int h = 1; h <= device.height(); h++) {
            if (game.engine.level.getBlockState(device.bottom.above(h - 1)).is(expected))
                game.ground.replace(device.pad, h, null);
        }
    }

    @Override
    public void close() {
        placed.forEach(this::clear);
        placed.clear();
    }
}
