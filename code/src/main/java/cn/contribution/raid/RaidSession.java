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
import net.minecraft.world.effect.MobEffects;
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
        int fieldSlot = -1, nextSpring, parryUntil, silencedUntil;
        final java.util.EnumMap<Goods, Integer> cooldown = new java.util.EnumMap<>(Goods.class);
        final RaidOutfit outfit = new RaidOutfit();
        int wardUntil, deflectUntil, nextFold;
        final RaidWeaponState weapon = new RaidWeaponState();
        int maneuvers, counters;
        final RaidEncounters encounters;
        net.minecraft.world.phys.Vec3 anchor;
        int lastUse = -20;
        int nextWork, folds;
        int messageUntil;

        Runner(ServerPlayer player, RaidAccount.Kit kit, Spot entry, RaidCast cast) {
            encounters =
                    cn.contribution.telemetry.Telemetry.enabled() ? new RaidEncounters(cast) : null;
            this.player = player;
            this.entry = entry;
            bag = new RaidMission.Pack(kit);
        }
    }

    final RaidEngine engine;
    final RaidRun run;
    final RaidGround ground;
    final RaidMission mission;
    final RaidPowers powers = new RaidPowers(this);
    final RaidToolbelt belt = new RaidToolbelt(this);
    final RaidFieldworks fieldworks = new RaidFieldworks(this);
    final RaidContainers containers = new RaidContainers(this);
    final Map<UUID, Runner> runners = new LinkedHashMap<>();
    final RaidGuards guards;
    final RaidCombat combat = new RaidCombat(this);
    final RaidWeapons weapons = new RaidWeapons(this);
    final RaidRoute.Targets targets;
    private final RaidRoute.Guidance guidance;
    private final String mode;
    final ServerBossEvent timer;
    private List<Runner> roster = List.of();
    int elapsed, preparing;
    private int lastProgress = -1, lastAdvance;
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
            Spot entry = ground.layout().entries(run.contested()).get(runners.size());
            runners.put(
                    player.getUUID(),
                    new Runner(player, kits.get(player.getUUID()), entry, mission.cast));
        }
    }

    void constructionFailed(RuntimeException failure) {
        ContributionMod.LOGGER.error("Raid construction failed", failure);
        abort("场地装配中断");
    }

    void tick() {
        if (!live) {
            preparing++;
            if (!ground.ready()) {
                int progress = ground.progress();
                if (progress != lastProgress) {
                    lastAdvance = preparing;
                    lastProgress = progress;
                }
                if (preparing - lastAdvance > 20 * 120 || preparing > 20 * 300) {
                    abort("地图准备超时");
                    return;
                }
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
        fieldworks.tick();
        powers.tick();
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
                "Raid ready theme={} ticks={} writes={} players={} {}",
                run.theme(),
                preparing,
                ground.changes(),
                runners.size(),
                ground.constructionStats());
        ground.open();
        updateCoreSign();
        roster = List.copyOf(runners.values());
        live = true;
        for (var m : runners.values()) {
            ServerPlayer p = m.player;
            RaidGear.restore(p);
            RaidGear.give(p, run.id(), m.bag.kit());
            m.outfit.wear(m);
            teleport(m);
            timer.addPlayer(p);
            m.initialRoute = engine.console.route(p);
            follow(m, m.initialRoute);
            message(m, run.contested() ? "争夺已开启 · 可以互相攻击" : "右键搜桶 · 指南针选目标 · 绿环 15 秒，通电 10 秒");
        }
        guards.start();
        var cast = mission.cast;
        String report =
                "本场首领「"
                        + cast.boss().title
                        + "」 · 西电 "
                        + cast.west().title
                        + " · 东电 "
                        + cast.east().title
                        + " · 在场地简报查看应对方法";
        for (var m : runners.values()) RaidEngine.tell(m.player, report);
        refresh();
    }

    void teleport(Runner m) {
        var at = ground.pos(m.entry, 1);
        float yaw = (float) Math.toDegrees(Math.atan2(m.entry.x(), -m.entry.z()));
        RaidEngine.move(m.player, engine, at, yaw);
    }

    void updateCoreSign() {
        if (mission.coreReady() && !mission.offline()) {
            var pos = ground.pos(ground.layout().centre(), 1);
            if (!engine.level.getBlockState(pos).is(net.minecraft.world.level.block.Blocks.BARREL))
                ground.replace(ground.layout().centre(), 1, "barrel");
        }
        ground.relabel(
                ground.layout().centre(),
                "停机核心 · " + mission.step(),
                mission.coreReady()
                        ? net.minecraft.ChatFormatting.GREEN
                        : net.minecraft.ChatFormatting.LIGHT_PURPLE);
    }

    void updateTrophySign(boolean boss) {
        var at = ground.layout().altar(boss);
        boolean claimed = mission.opened(at);
        var guard = boss ? mission.cast.boss() : mission.cast.west();
        ground.relabel(
                at,
                claimed
                        ? "已领取 · " + guard.relic.title
                        : !boss && mission.elitesDown() < 2
                                ? "精英遗物 · " + mission.elitesDown() + "/2"
                                : "可领取 · " + guard.relic.title,
                claimed ? net.minecraft.ChatFormatting.GRAY : net.minecraft.ChatFormatting.GOLD);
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
        if (left <= 90) timer.setColor(BossEvent.BossBarColor.RED);
        else if (left <= 300) timer.setColor(BossEvent.BossBarColor.YELLOW);
    }

    private void tickPlayer(Runner m) {
        var p = m.player;
        if (p.level() != engine.level || !ground.contains(p.getX(), p.getY(), p.getZ())) {
            end(p.getUUID(), Report.lost(Outcome.ABANDONED, "离开行动区域 · 本次行动失败"));
            return;
        }
        double x = p.getX() - ground.x() - .5, z = p.getZ() - ground.z() - .5;
        Site gate = null;
        for (var e : targets.exits())
            if (Math.abs(e.at().x() - x) <= 1.5
                    && Math.abs(e.at().z() - z) <= 1.5
                    && p.getY() <= RaidGround.FLOOR + 1.1
                    && p.onGround()) gate = e;
        int before = m.bag.evacuation();
        if (mission.evacuate(m.bag, gate, gate != null)) {
            containers.reconcile(m);
            end(p.getUUID(), m.bag.extract());
            return;
        }
        if (before > 0 && m.bag.evacuation() == 0)
            message(m, m.bag.grace() > 0 ? "撤离存根生效 · 回到原绿垫可续接" : "已离开绿垫 · 撤离中断");
        if (elapsed % 10 == 0) {
            environment(p);
            m.outfit.tick(this, m);
        }
        if (elapsed % 10 == 0 && p.onGround() && p.getY() < RaidGround.FLOOR + 1.2) {
            var spot = p.blockPosition();
            var anchor = ground.layout().theme().field().landmark();
            int dx = spot.getX() - ground.x() - anchor.x(),
                    dz = spot.getZ() - ground.z() - anchor.z();
            if (Math.abs(dz) <= 20 && Math.abs(dx) >= 17 && Math.abs(dx) <= 22) {
                boolean on = mission.controlled(dx);
                if (ground.layout().theme() == RaidLayout.Theme.DEPOT && on && Math.abs(dx) <= 19)
                    RaidCombat.effect(p, net.minecraft.world.effect.MobEffects.SPEED, 22, 2);
            }
        }
        if (elapsed % 5 != 0) return;
        if (gate != null) {
            RaidEngine.overlay(
                    p,
                    mission.enabled(gate)
                            ? "撤离读秒  "
                                    + ((RaidMission.holdTicks(gate) - m.bag.evacuation() + 19) / 20)
                                    + " 秒 · 留在绿垫上"
                            : "尚未供电 · 前往"
                                    + RaidMission.need(gate.value())
                                    + "或"
                                    + ground.layout().exit(0).name());
        } else if (m.bag.grace() > 0) {
            RaidEngine.overlay(p, "存根保留进度 · 还可离开 " + ((m.bag.grace() + 19) / 20) + " 秒，回原绿垫续接");
        } else if (elapsed >= m.messageUntil && elapsed % 10 == 0) {
            var dest = point(m, x, z);
            boolean escape = dest.kind() == Kind.EXIT;
            var next = escape ? ground.layout().egress().turn(dest.value(), x, z) : dest.at();
            boolean urgent = mission.retreat(elapsed, x, z);
            var distance =
                    escape
                            ? "约" + mission.walking(dest, x, z) + " 格"
                            : (int) Math.ceil(dest.at().distance(x, z)) + " 米";
            RaidEngine.overlay(
                    p,
                    (urgent ? "尽快撤离" : ground.layout().region(x, z))
                            + "  ·  "
                            + m.bag.size()
                            + "/"
                            + m.bag.kit().capacity()
                            + "  ·  "
                            + (m.route == RaidRoute.SURVEY && !escape
                                    ? "寻珍 "
                                            + Math.min(RaidRoute.SURVEY_GOAL, m.bag.surveyed())
                                            + "/"
                                            + RaidRoute.SURVEY_GOAL
                                            + " "
                                    : "")
                            + (dest.kind() == Kind.TROPHY
                                            && !mission.bossDown()
                                            && dest.value() == 1
                                    ? "击败" + mission.cast.boss().title
                                    : dest.name())
                            + " "
                            + bearing(next.x() - x, next.z() - z, p.getYRot())
                            + " "
                            + distance);
        }
    }

    private void environment(ServerPlayer p) {
        int x = p.blockPosition().getX() - ground.x(), z = p.blockPosition().getZ() - ground.z();
        if (x == 0) return;
        boolean enabled = mission.controlled(x);
        switch (ground.layout().theme()) {
            case DEPOT -> {
                if (enabled
                        && p.onGround()
                        && p.getY() < RaidGround.FLOOR + 1.2
                        && "yellow_terracotta".equals(ground.layout().material(x, 0, z)))
                    RaidCombat.effect(p, MobEffects.SPEED, 22, 2);
            }
            case FROST -> {
                if (!enabled
                        && p.onGround()
                        && p.getY() < RaidGround.FLOOR + 1.2
                        && "blue_ice".equals(ground.layout().material(x, 0, z)))
                    RaidCombat.effect(p, MobEffects.SLOWNESS, 18, 0);
            }
            case GROVE -> {
                if (enabled) {
                    RaidCombat.effect(p, MobEffects.JUMP_BOOST, 25, 1);
                    RaidCombat.effect(p, MobEffects.SLOW_FALLING, 50, 0);
                }
            }
            case BLOOM -> {
                if (enabled && elapsed % 80 == 0)
                    for (var mob : guards.units())
                        if (mob.isAlive()
                                && mob.distanceToSqr(p) <= 14 * 14
                                && (mob.getX() - ground.x() - .5) * x > 0)
                            RaidCombat.effect(mob, MobEffects.GLOWING, 35, 0);
            }
            case REEF -> {
                if (p.onGround()
                        && p.getY() < RaidGround.FLOOR + 1.2
                        && "cyan_stained_glass".equals(ground.layout().material(x, 0, z)))
                    RaidCombat.effect(
                            p,
                            enabled ? MobEffects.SPEED : MobEffects.SLOWNESS,
                            18,
                            enabled ? 2 : 0);
            }
            default -> {}
        }
    }

    void follow(Runner m, RaidRoute route) {
        if (runners.get(m.player.getUUID()) != m) return;
        guidance.release(m.bag);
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
        if (mission.retreat(elapsed, x, z)) {
            // Latch the return trip to prevent an oscillation as distance falls on the way home.
            if (destination != null && !mission.enabled(destination))
                destination = m.waypoint = null;
            m.route = RaidRoute.EXIT;
            guidance.release(m.bag);
        }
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
                        || !stack.is(net.minecraft.world.item.Items.PAPER)
                        || !RaidGear.key(stack, run.id()).equals("guide")) continue;
                var pos =
                        net.minecraft.core.GlobalPos.of(
                                engine.level.dimension(),
                                ground.pos(destination.at(), Math.max(1, destination.height())));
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

    private void fold(Runner m, Spot source, Spot target) {
        var p = m.player;
        var pad = ground.pos(source, 1);
        if (!p.isShiftKeyDown()
                || !p.onGround()
                || p.isPassenger()
                || p.isVehicle()
                || !p.blockPosition().equals(pad)) {
            message(m, "站到紫砖上，潜行右键前往" + ground.layout().region(target.x(), target.z()));
            return;
        }
        if (elapsed < m.nextFold) {
            message(m, "折页还需 " + ((m.nextFold - elapsed + 19) / 20) + " 秒");
            return;
        }
        var dest = ground.pos(target, 1);
        var bounds = new net.minecraft.world.phys.AABB(dest).expandTowards(0, 1, 0);
        var level = engine.level;
        if (level.getBlockCollisions(p, bounds).iterator().hasNext()
                || !level.getEntities(p, bounds, o -> o instanceof LivingEntity && o.isAlive())
                        .isEmpty()) {
            message(m, "对面书台被占用，稍后再试");
            return;
        }
        m.bag.cancel();
        RaidEngine.move(p, engine, dest, p.getYRot());
        m.folds++;
        m.nextFold = elapsed + 400;
        message(m, "折页抵达" + ground.layout().region(target.x(), target.z()) + " · 20 秒后可再用");
    }

    boolean block(ServerPlayer player, BlockPos pos) {
        if (!live || !player.isWithinBlockInteractionRange(pos, 0)) return false;
        var m = runners.get(player.getUUID());
        if (m == null || player != m.player) return false;
        var at = new Spot(pos.getX() - ground.x(), pos.getZ() - ground.z());
        int y = pos.getY() - RaidGround.FLOOR;
        if (y == 0 && ground.layout().theme() == RaidLayout.Theme.ARCHIVE) {
            var dest = ground.layout().folds().get(at);
            if (dest != null) {
                if (elapsed - m.lastUse >= 4) {
                    m.lastUse = elapsed;
                    fold(m, at, dest);
                }
                return true;
            }
        }
        var site = ground.layout().sites().get(at);
        if (site == null) return false;
        boolean indexLamp =
                site.kind() == Kind.CACHE
                        && ground.layout().theme() == RaidLayout.Theme.ARCHIVE
                        && mission.controlled(at.x());
        if (!(indexLamp && y == site.height() + 1)
                && y != site.height()
                && !(site.kind() == Kind.SHUTTER && y == 2)) return false;
        if (elapsed - m.lastUse < 4) return true;
        m.lastUse = elapsed;
        if (site.kind() == Kind.SHUTTER) {
            if (belt.held(m) == Goods.CUTTER)
                combat.use(m, InteractionHand.MAIN_HAND, Goods.CUTTER);
            else message(m, "红树木封板 · 手持第 8 格拆障短斧，长按左键");
            return true;
        }
        if (mission.buried(site) && belt.held(m) == Goods.BORER) {
            fieldworks.assay(m, site);
            return true;
        }
        if (RaidCache.searchable(site)) {
            containers.open(m, site);
            return true;
        }
        var result = mission.interact(m.bag, site);
        message(m, result.text());
        if (result.changed()) {
            switch (site.kind()) {
                case CONTROL -> {
                    ground.replace(at, 1, "verdant_froglight");
                    ground.relabel(at, site.name() + " · 已启动", net.minecraft.ChatFormatting.GREEN);
                    if (ground.layout().theme() == RaidLayout.Theme.ARCHIVE) {
                        for (var bin : ground.layout().sites().values())
                            if (bin.kind() == Kind.CACHE
                                    && bin.at().x() * site.value() > 0
                                    && !mission.opened(bin.at()))
                                ground.replace(bin.at(), bin.height() + 1, "lantern");
                    }
                    if (ground.layout().theme() == RaidLayout.Theme.DUNE) {
                        for (var seal : ground.layout().seals())
                            if (seal.x() * site.value() > 0 || seal.x() == 0)
                                for (int h = 1; h <= 3; h++) ground.replace(seal, h, null);
                        for (int dz = -1; dz <= 1; dz++)
                            for (int dy = 1; dy <= 3; dy++)
                                ground.replace(
                                        ground.layout().local(20 * site.value(), dz), dy, null);
                    }
                    if (ground.layout().theme() == RaidLayout.Theme.FORGE) {
                        for (int i = -3; i <= 3; i++)
                            for (int k = -1; k <= 1; k++)
                                ground.replace(
                                        ground.layout()
                                                .local(
                                                        16 * site.value() + i,
                                                        -6 * site.value() + k),
                                        0,
                                        "polished_basalt");
                    }
                    for (var member : runners.values())
                        if (member != m) message(member, result.text());
                }
                case POWER -> {
                    ground.replace(at, site.height(), "verdant_froglight");
                    var gate = ground.layout().exit(site.value());
                    ground.relabel(at, site.name() + " · 已接通", net.minecraft.ChatFormatting.GREEN);
                    ground.relabel(
                            gate.at(), gate.name() + " · 可撤离", net.minecraft.ChatFormatting.GREEN);
                    for (var member : runners.values())
                        if (member != m) message(member, result.text());
                    refresh();
                }
                default -> {}
            }
            progress(m, site);
        }
        return true;
    }

    void looted(Runner member, Site site, boolean claimed, RaidMission.Find result) {
        message(member, result.text());
        if (claimed) {
            switch (site.kind()) {
                case TROPHY -> updateTrophySign(site.value() == 1);
                case CORE -> {
                    ground.replace(site.at(), 0, "verdant_froglight");
                    for (var other : roster) if (other != member) message(other, "停机核心已被取走");
                    refresh();
                }
                case CACHE -> {
                    if (ground.layout().theme() == RaidLayout.Theme.ARCHIVE
                            && mission.controlled(site.at().x()))
                        ground.replace(site.at(), site.height() + 1, null);
                }
                default -> {}
            }
            progress(member, site);
        } else refreshGuides(member);
    }

    private void progress(Runner member, Site site) {
        if (site.kind() != Kind.SHUTTER) refreshGuides(member);
        if (site.kind() == Kind.CORE
                || site.kind() == Kind.POWER
                || site.kind() == Kind.CONTROL
                || site.role() == RaidLayout.CacheRole.COLLECTION) updateCoreSign();
        guards.alert(member, site);
    }

    private void refreshGuides(Runner member) {
        if (member.route != RaidRoute.SURVEY && member.bag.size() > 0) guidance.release(member.bag);
        for (var other : roster) {
            var p = other.player;
            point(other, p.getX() - ground.x() - .5, p.getZ() - ground.z() - .5);
        }
    }

    boolean item(ServerPlayer player, InteractionHand hand) {
        if (!live
                || hand != InteractionHand.MAIN_HAND
                || player.containerMenu != player.inventoryMenu) return true;
        var m = runners.get(player.getUUID());
        var stack = player.getItemInHand(hand);
        String key = RaidGear.key(stack, run.id());
        var weapon = m.bag.kit().weapon();
        if (key.equals("bow") || (weapon != null && weapon.ranged() && key.equals(weapon.key())))
            return false;
        if (elapsed - m.lastUse < 4) return true;
        m.lastUse = elapsed;
        if (weapon != null && key.equals(weapon.key())) weapons.use(m, weapon);
        else if (key.equals("guide")) {
            if (player.isShiftKeyDown() && RaidOutfit.manual(m.bag.kit().armor()))
                m.outfit.activate(this, m);
            else engine.show(player, false);
        } else if (key.equals("first_aid") && !m.aid) {
            if (!RaidOutfit.canAid(this, m)) {
                message(m, "生命已满");
                return true;
            }
            m.aid = true;
            RaidOutfit.aid(this, m);
            player.setItemInHand(hand, ItemStack.EMPTY);
            message(m, "已使用应急药包");
        } else {
            var supply = belt.held(m);
            if (supply != null) combat.use(m, hand, supply);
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
        guards.removeViewer(member.player);
        powers.leave(member);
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
                this, member.player, report, RaidObservation.capture(member, elapsed, mission));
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
        fieldworks.close();
        containers.close();
        ground.close();
    }
}
