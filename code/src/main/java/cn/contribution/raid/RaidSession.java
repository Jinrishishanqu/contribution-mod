package cn.contribution.raid;

import cn.contribution.ContributionMod;
import cn.contribution.raid.RaidRun.Outcome;
import cn.contribution.raid.RaidRun.Report;
import cn.contribution.raid.world.RaidGround;
import cn.contribution.raid.world.RaidLayout;
import cn.contribution.raid.world.RaidLayout.Kind;
import cn.contribution.raid.world.RaidLayout.Site;
import cn.contribution.raid.world.RaidLayout.Spot;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** One arena from map preparation through its last player's settlement. Server thread only. */
final class RaidSession implements AutoCloseable {
    static final class Runner {
        final ServerPlayer player;
        final RaidMission.Pack bag;
        final Spot entry;
        boolean aid;
        Site waypoint, compass;
        RaidRoute route, initialRoute;
        int nextProc, hiddenUntil;
        int lastUse = -20;
        int messageUntil;

        Runner(ServerPlayer player, RaidAccount.Kit kit, Spot entry) {
            this.player = player;
            this.entry = entry;
            bag = new RaidMission.Pack(kit);
        }
    }

    final RaidEngine engine;
    final RaidRun run;
    final RaidGround ground;
    final RaidMission mission;
    final Map<UUID, Runner> runners = new LinkedHashMap<>();
    final RaidGuards guards;
    final RaidCombat combat = new RaidCombat(this);
    final RaidRoute.Targets targets;
    private final RaidRoute.Guidance guidance;
    private final String mode;
    final ServerBossEvent timer;
    private List<Runner> roster = List.of();
    int elapsed, preparing;
    boolean live, closed;

    RaidSession(
            RaidEngine engine,
            RaidRun run,
            RaidGround ground,
            List<ServerPlayer> party,
            Map<UUID, RaidAccount.Kit> kits) {
        this.engine = engine;
        this.run = run;
        this.ground = ground;
        mission = new RaidMission(ground.layout());
        guards = new RaidGuards(this);
        timer =
                new ServerBossEvent(
                        run.id(),
                        Component.literal("正在调度"),
                        BossEvent.BossBarColor.BLUE,
                        BossEvent.BossBarOverlay.PROGRESS);
        targets = new RaidRoute.Targets(ground.layout());
        guidance = new RaidRoute.Guidance(!run.contested() && party.size() > 1);
        mode = run.contested() ? "争夺" : party.size() > 1 ? "合作" : "单人";
        for (var player : party) {
            Spot entry =
                    (run.contested() ? RaidLayout.ENTRIES : RaidLayout.COOPERATIVE)
                            .get(runners.size());
            runners.put(player.getUUID(), new Runner(player, kits.get(player.getUUID()), entry));
        }
    }

    void constructionFailed(RuntimeException failure) {
        ContributionMod.LOGGER.error("Raid construction failed", failure);
        abort("场地装配中断");
    }

    void tick() {
        if (!live) {
            if (++preparing > 20 * 120) {
                abort("地图准备超时");
                return;
            }
            if (!ground.ready()) {
                if (preparing % 10 == 1)
                    for (var m : runners.values())
                        RaidEngine.overlay(
                                m.player,
                                "准备 "
                                        + ground.layout().theme().title
                                        + " · "
                                        + ground.progress()
                                        + "%");
                return;
            }
            begin();
            return;
        }
        elapsed++;
        if (elapsed >= RaidMission.LIMIT) {
            for (var id : List.copyOf(runners.keySet()))
                end(id, Report.lost(Outcome.TIMEOUT, "超时 · 携行物资与带入配装遗失"));
            return;
        }
        if (elapsed % 20 == 0) refresh();
        for (var m : roster) tickPlayer(m);
        if (!closed) guards.tick();
    }

    private void begin() {
        if (runners.values().stream()
                .anyMatch(m -> !engine.online(m.player) || !RaidGear.empty(m.player))) {
            abort("队员已离开或背包不为空");
            return;
        }
        ContributionMod.LOGGER.info(
                "Raid ready theme={} ticks={} writes={} players={}",
                run.theme(),
                preparing,
                ground.changes(),
                runners.size());
        ground.open();
        roster = List.copyOf(runners.values());
        live = true;
        for (var m : runners.values()) {
            ServerPlayer p = m.player;
            RaidGear.restore(p);
            RaidGear.give(p, run.id(), m.bag.kit());
            combat.wear(m);
            teleport(m);
            timer.addPlayer(p);
            m.initialRoute = engine.console.route(p);
            follow(m, m.initialRoute);
            message(m, run.contested() ? "争夺已开启 · 可以互相攻击" : "右键搜桶 · 指南针选目标 · 绿垫站定 5 秒");
        }
        guards.start();
        refresh();
    }

    void teleport(Runner m) {
        var at = ground.pos(m.entry, 1);
        float yaw = (float) Math.toDegrees(Math.atan2(m.entry.x(), -m.entry.z()));
        RaidEngine.move(m.player, engine, at, yaw);
    }

    private void refresh() {
        int left = (RaidMission.LIMIT - elapsed + 19) / 20;
        String name =
                ground.layout().theme().title
                        + "  ·  "
                        + left / 60
                        + ":"
                        + (left % 60 < 10 ? "0" : "")
                        + left % 60
                        + "  ·  "
                        + mission.grid()
                        + "  ·  "
                        + mode;
        timer.setName(Component.literal(name));
        timer.setProgress(left / (float) (RaidMission.LIMIT / 20));
        if (left <= 60) timer.setColor(BossEvent.BossBarColor.RED);
    }

    private void tickPlayer(Runner m) {
        var p = m.player;
        if (p.level() != engine.level || !ground.contains(p.getX(), p.getY(), p.getZ())) {
            end(p.getUUID(), Report.lost(Outcome.ABANDONED, "离开行动区域 · 本次行动失败"));
            return;
        }
        double x = p.getX() - ground.x() - .5, z = p.getZ() - ground.z() - .5;
        Site gate = null;
        if (Math.abs(x) > 46 || Math.abs(z) > 46)
            for (var e : targets.exits())
                if (Math.abs(e.at().x() - x) <= 1.5
                        && Math.abs(e.at().z() - z) <= 1.5
                        && p.getY() <= RaidGround.FLOOR + 1.1
                        && p.onGround()) gate = e;
        int before = m.bag.evacuation();
        if (mission.evacuate(m.bag, gate, gate != null)) {
            end(p.getUUID(), m.bag.extract());
            return;
        }
        if (before > 0 && m.bag.evacuation() == 0) message(m, "已离开绿垫 · 撤离中断");
        if (elapsed % 10 == 0 && p.onGround() && p.getY() < RaidGround.FLOOR + 1.2) {
            var spot = p.blockPosition();
            int dx = spot.getX() - ground.x(), dz = spot.getZ() - ground.z();
            if (Math.abs(dz) <= 20 && Math.abs(dx) >= 17 && Math.abs(dx) <= 22) {
                boolean on = mission.controlled(dx);
                if (ground.layout().theme() == RaidLayout.Theme.DEPOT && on && Math.abs(dx) <= 19)
                    RaidCombat.effect(p, net.minecraft.world.effect.MobEffects.SPEED, 22, 2);
                if (ground.layout().theme() == RaidLayout.Theme.FROST && !on)
                    RaidCombat.effect(p, net.minecraft.world.effect.MobEffects.SLOWNESS, 14, 0);
            }
        }
        if (elapsed % 5 != 0) return;
        if (gate != null) {
            RaidEngine.overlay(
                    p,
                    mission.enabled(gate)
                            ? "撤离读秒  "
                                    + ((RaidMission.EVAC_TICKS - m.bag.evacuation() + 19) / 20)
                                    + " 秒 · 留在绿垫上"
                            : "尚未供电 · 前往" + RaidMission.need(gate.value()) + "或南门");
        } else if (elapsed >= m.messageUntil && elapsed % 10 == 0) {
            var dest = point(m, x, z);
            RaidEngine.overlay(
                    p,
                    ground.layout().region(x, z)
                            + "  ·  "
                            + m.bag.size()
                            + "/"
                            + m.bag.kit().capacity()
                            + "  ·  "
                            + (dest.kind() == Kind.EXIT ? dest.name().substring(0, 2) : dest.name())
                            + " "
                            + bearing(dest.at().x() - x, dest.at().z() - z, p.getYRot())
                            + " "
                            + (int) Math.ceil(dest.at().distance(x, z))
                            + " 米");
        }
    }

    void follow(Runner m, RaidRoute route) {
        if (runners.get(m.player.getUUID()) != m) return;
        m.route = route;
        track(m, null);
    }

    void navigate(Runner m, Site target) {
        m.route = RaidRoute.EXIT;
        guidance.release(m.bag);
        track(m, target);
    }

    private void track(Runner m, Site target) {
        if (runners.get(m.player.getUUID()) != m) return;
        m.waypoint = target;
        point(m, m.player.getX() - ground.x() - .5, m.player.getZ() - ground.z() - .5);
        m.messageUntil = 0;
    }

    private Site point(Runner m, double x, double z) {
        Site destination = m.waypoint;
        if (destination != null && mission.opened(destination.at())) {
            m.waypoint = null;
            destination = null;
        }
        if (destination == null)
            destination = guidance.next(m.route, targets, mission, m.bag, elapsed, x, z);
        if (m.compass != destination) {
            var inventory = m.player.getInventory();
            for (int i = 0; i < inventory.getContainerSize(); i++) {
                var stack = inventory.getItem(i);
                if (stack.isEmpty()
                        || !stack.is(net.minecraft.world.item.Items.COMPASS)
                        || !RaidGear.key(stack, run.id()).equals("guide")) continue;
                var pos =
                        net.minecraft.core.GlobalPos.of(
                                engine.level.dimension(), ground.pos(destination.at(), 1));
                stack.set(
                        net.minecraft.core.component.DataComponents.LODESTONE_TRACKER,
                        new net.minecraft.world.item.component.LodestoneTracker(
                                java.util.Optional.of(pos), false));
                m.compass = destination;
                break;
            }
        }
        return destination;
    }

    static String bearing(double dx, double dz, float yaw) {
        double angle = Math.toDegrees(Math.atan2(-dx, dz)) - yaw;
        return switch (Math.floorMod((int) Math.round(angle / 45), 8)) {
            case 0 -> "↑";
            case 1 -> "↗";
            case 2 -> "→";
            case 3 -> "↘";
            case 4 -> "↓";
            case 5 -> "↙";
            case 6 -> "←";
            default -> "↖";
        };
    }

    boolean block(ServerPlayer player, BlockPos pos) {
        if (!live || !player.isWithinBlockInteractionRange(pos, 0)) return false;
        var m = runners.get(player.getUUID());
        if (m == null || player != m.player) return false;
        var at = new Spot(pos.getX() - ground.x(), pos.getZ() - ground.z());
        var site = ground.layout().sites().get(at);
        if (site == null) return false;
        int y = pos.getY() - RaidGround.FLOOR;
        if (y != (site.kind() == Kind.EXIT ? 0 : site.kind() == Kind.LOFT ? 6 : 1)
                && !(site.kind() == Kind.SHUTTER && y == 2)) return false;
        if (elapsed - m.lastUse < 4) return true;
        m.lastUse = elapsed;
        var result = mission.interact(m.bag, site);
        message(m, result.text());
        if (result.changed()) {
            switch (site.kind()) {
                case CACHE, LOFT -> ground.replace(at, y, "stripped_spruce_log");
                case CONTROL -> {
                    ground.replace(at, 1, "verdant_froglight");
                    if (ground.layout().theme() == RaidLayout.Theme.FORGE) {
                        for (int b : new int[] {-1, 1}) {
                            for (int x = 17; x <= 21; x++)
                                for (int z = 6; z <= 7; z++)
                                    ground.replace(
                                            new Spot(site.value() * x, z * b),
                                            0,
                                            "polished_basalt");
                            for (int z = 12; z <= 20; z++)
                                ground.replace(
                                        new Spot(6 * site.value(), z * b), 0, "polished_basalt");
                        }
                    }
                    for (var member : runners.values())
                        if (member != m) message(member, result.text());
                }
                case SHUTTER -> {
                    ground.replace(at, 1, null);
                    ground.replace(at, 2, null);
                }
                case POWER, CORE -> {
                    ground.replace(at, 1, "verdant_froglight");
                    for (var member : runners.values())
                        if (member != m) message(member, result.text());
                    refresh();
                }
                default -> {}
            }
            // Update even while the overlay still shows a find or a power message. A teammate
            // may have just opened a suggested (never reserved) chest.
            if (site.kind() != Kind.SHUTTER && site.kind() != Kind.CONTROL) {
                if (m.bag.size() > 0) guidance.release(m.bag);
                for (var member : roster) {
                    var p = member.player;
                    point(member, p.getX() - ground.x() - .5, p.getZ() - ground.z() - .5);
                }
            }
            guards.alert(m, site);
        }
        return true;
    }

    boolean item(ServerPlayer player, InteractionHand hand) {
        if (!live) return true;
        var m = runners.get(player.getUUID());
        var stack = player.getItemInHand(hand);
        String key = RaidGear.key(stack, run.id());
        if (key.equals("bow")
                || key.equals(Goods.ECHO.key())
                || key.equals(Goods.BLOOM.key())
                || key.equals(Goods.RAIL.key())) return false;
        if (elapsed - m.lastUse < 4) return true;
        m.lastUse = elapsed;
        if (key.equals("guide")) engine.show(player, false);
        else if (key.equals("first_aid") && !m.aid) {
            if (player.getHealth() >= player.getMaxHealth()) {
                message(m, "生命已满");
                return true;
            }
            m.aid = true;
            player.heal(6);
            player.setItemInHand(hand, ItemStack.EMPTY);
            message(m, "已使用应急药包");
        } else {
            for (var supply : m.bag.kit().items())
                if (supply.type == Goods.Type.TOOL && supply.key().equals(key)) {
                    combat.use(m, hand, supply);
                    break;
                }
        }
        return true;
    }

    void message(Runner m, String text) {
        RaidEngine.overlay(m.player, text);
        m.messageUntil = elapsed + 50;
    }

    void killed(ServerPlayer player, LivingEntity victim) {
        var m = runners.get(player.getUUID());
        if (m != null && guards.killed(victim)) {
            m.bag.killed();
            message(m, "击倒守卫 · 本局 " + m.bag.kills() + " · 撤离后结算");
        }
    }

    void end(UUID id, Report report) {
        var member = runners.remove(id);
        if (member == null) return;
        roster = List.copyOf(runners.values());
        timer.removePlayer(member.player);
        guidance.release(member.bag);
        if (!run.contested()
                && !runners.isEmpty()
                && report.outcome() != Outcome.INTERRUPTED
                && report.outcome() != Outcome.TIMEOUT) {
            String status =
                    switch (report.outcome()) {
                        case EXTRACTED -> "已撤离";
                        case DEAD -> "已阵亡";
                        default -> "已离场";
                    };
            String text =
                    "队友 "
                            + member.player.getGameProfile().name()
                            + " "
                            + status
                            + " · 场内还剩 "
                            + runners.size()
                            + " 人";
            for (var other : roster) RaidEngine.tell(other.player, text);
        }
        engine.finish(
                this,
                member.player,
                report,
                RaidObservation.capture(member.initialRoute, elapsed, member.bag));
        if (runners.isEmpty()) close();
    }

    void abort(String why) {
        for (var id : List.copyOf(runners.keySet()))
            end(id, Report.lost(Outcome.INTERRUPTED, why + " · 装备已退回"));
        close();
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        timer.removeAllPlayers();
        guards.close();
        ground.close();
    }
}
