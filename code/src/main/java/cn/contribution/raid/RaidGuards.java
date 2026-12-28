package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.equipment.trim.ArmorTrim;
import net.minecraft.world.item.equipment.trim.TrimMaterials;
import net.minecraft.world.item.equipment.trim.TrimPatterns;

import java.util.ArrayList;
import java.util.List;

final class RaidGuards implements AutoCloseable {
    static final String TAG = cn.contribution.raid.world.RaidGround.TAG;
    private final List<Mob> units = new ArrayList<>();
    private final RaidSession session;
    private int limit;
    private final List<RaidOverseer> officers = new ArrayList<>(3);

    private enum Role {
        PATROL,
        MARKSMAN,
        ELITE,
        OVERSEER
    }

    RaidGuards(RaidSession session) {
        this.session = session;
    }

    void start() {
        int count = session.runners.size();
        limit = 10 + count * 2;
        var map = session.ground.layout();
        for (int i = 0; i < 2; i++) spawn(map.posts().get(i), Role.ELITE);
        var homes = map.patrols(count);
        for (int i = 0; i < homes.size(); i++) {
            boolean ranged = i == 1 || i >= 3 && Math.floorMod(i + map.seed(), 3) == 0;
            spawn(homes.get(i), ranged ? Role.MARKSMAN : Role.PATROL);
        }
        spawn(map.boss(), Role.OVERSEER);
    }

    private static void equip(Mob mob, EquipmentSlot slot, ItemStack item) {
        if (item.isDamageableItem()) item.set(DataComponents.UNBREAKABLE, Unit.INSTANCE);
        mob.setItemSlot(slot, item);
        mob.setDropChance(slot, 0);
    }

    private static ArmorTrim livery(Mob mob, RaidThreat enemy) {
        var motif =
                switch (enemy.theme) {
                    case DEPOT -> TrimPatterns.SENTRY;
                    case FROST -> TrimPatterns.COAST;
                    case FORGE -> TrimPatterns.RIB;
                    case GROVE -> TrimPatterns.WILD;
                    case DUNE -> TrimPatterns.DUNE;
                    case REEF -> TrimPatterns.TIDE;
                    case BLOOM -> TrimPatterns.FLOW;
                    case ARCHIVE -> TrimPatterns.EYE;
                };
        var metal =
                enemy.boss()
                        ? switch (enemy.theme) {
                            case FROST, REEF -> TrimMaterials.DIAMOND;
                            case GROVE -> TrimMaterials.EMERALD;
                            case FORGE -> TrimMaterials.RESIN;
                            case DUNE -> TrimMaterials.LAPIS;
                            default -> TrimMaterials.GOLD;
                        }
                        : TrimMaterials.QUARTZ;
        var lookup = mob.registryAccess();
        return new ArmorTrim(
                lookup.lookupOrThrow(Registries.TRIM_MATERIAL).getOrThrow(metal),
                lookup.lookupOrThrow(Registries.TRIM_PATTERN).getOrThrow(motif));
    }

    private void spawn(RaidLayout.Spot at, Role role) {
        if (units.size() >= limit) return;
        var level = session.engine.level;
        var theme = session.ground.layout().theme();
        boolean heavy = role == Role.OVERSEER;
        RaidThreat enemy =
                heavy
                        ? RaidThreat.boss(theme)
                        : role == Role.ELITE ? RaidThreat.elite(theme) : null;
        boolean ranged = enemy != null ? enemy.ranged() : role == Role.MARKSMAN;
        Mob mob =
                ranged
                        ? (theme == RaidLayout.Theme.FROST
                                        ? EntityTypes.STRAY
                                        : EntityTypes.SKELETON)
                                .create(level, EntitySpawnReason.EVENT)
                        : EntityTypes.HUSK.create(level, EntitySpawnReason.EVENT);
        if (mob == null) return;
        var pos = session.ground.pos(at, 1);
        mob.snapTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5, 0, 0);
        mob.addTag(TAG);
        if (enemy != null) mob.addTag(heavy ? "contribution.raid.boss" : "contribution.raid.elite");
        mob.setPersistenceRequired();
        mob.setCanPickUpLoot(false);
        mob.setCustomName(
                Component.literal(enemy != null ? enemy.title : ranged ? "高压哨兵" : "巡检员")
                        .withStyle(heavy ? ChatFormatting.RED : ChatFormatting.GOLD));
        var head =
                enemy != null
                        ? RaidArt.mask(enemy)
                        : new ItemStack(ranged ? Items.CHAINMAIL_HELMET : Items.IRON_HELMET);
        var trim = enemy == null ? null : livery(mob, enemy);
        equip(mob, EquipmentSlot.HEAD, head);
        equip(
                mob,
                EquipmentSlot.MAINHAND,
                enemy != null
                        ? RaidGear.icon(enemy.weapon)
                        : new ItemStack(ranged ? Items.BOW : Items.STICK));
        if (enemy != null) {
            mob.getAttribute(Attributes.SCALE).setBaseValue(heavy ? 1.19 : 1.04);
            mob.setCustomNameVisible(true);
            var legs = new ItemStack(Items.LEATHER_LEGGINGS);
            legs.set(DataComponents.DYED_COLOR, new DyedItemColor(heavy ? 0x383141 : 0x443824));
            legs.set(DataComponents.TRIM, trim);
            mob.setHomeTo(pos, heavy ? 13 : 11);
            equip(mob, EquipmentSlot.LEGS, legs);
            if (heavy)
                equip(
                        mob,
                        EquipmentSlot.OFFHAND,
                        RaidGear.icon(enemy == RaidThreat.PHARAOH ? "clock" : enemy.relic.icon));
        }
        var vest = new ItemStack(Items.LEATHER_CHESTPLATE);
        vest.set(
                DataComponents.DYED_COLOR,
                new DyedItemColor(
                        enemy != null
                                ? enemy.color
                                : switch (theme) {
                                    case DEPOT -> 0xE78A18;
                                    case FROST -> 0x3F89BD;
                                    case FORGE -> 0xAB331F;
                                    case GROVE -> 0x55932E;
                                    case DUNE -> 0xD99F44;
                                    case REEF -> 0x1CBAB1;
                                    case BLOOM -> 0xAB2757;
                                    case ARCHIVE -> 0x553CA3;
                                }));
        if (trim != null) vest.set(DataComponents.TRIM, trim);
        equip(mob, EquipmentSlot.CHEST, vest);
        mob.getAttribute(Attributes.MAX_HEALTH)
                .setBaseValue(enemy != null ? enemy.hp(session.runners.size()) : ranged ? 12 : 14);
        mob.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(heavy ? .20 : .245);
        if (!ranged) mob.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(heavy ? 2 : 3);
        mob.getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(18);
        mob.setHealth(mob.getMaxHealth());
        if (level.addFreshEntity(mob)) {
            units.add(mob);
            if (enemy != null) officers.add(new RaidOverseer(session, mob, enemy));
        }
    }

    void alert(RaidSession.Runner runner, RaidLayout.Site site) {
        if (site.kind() != RaidLayout.Kind.POWER
                && site.kind() != RaidLayout.Kind.CORE
                && !(site.kind() == RaidLayout.Kind.CACHE && site.value() == 2)) return;
        var point = site.at();
        spawn(session.ground.layout().reinforcement(point), Role.PATROL);
        for (var unit : units)
            if (unit.distanceToSqr(runner.player) <= 23 * 23) unit.setTarget(runner.player);
    }

    boolean accepts(LivingEntity victim, ServerPlayer player, boolean projectile) {
        if (!units.contains(victim)) return false;
        if (projectile)
            for (var officer : officers)
                if (officer.mob == victim && officer.blocksArrow(player)) return false;
        return true;
    }

    void pressure(LivingEntity victim, float damage) {
        for (var officer : officers) if (officer.mob == victim) officer.struck(damage);
    }

    // Only a first opening or a loud tool creates a sound. No repeated path
    // requests per viewer, and a blocked guard goes to the last heard position.
    private int nextSound;

    void investigate(RaidSession.Runner runner, boolean loud) {
        var p = runner.player;
        if (session.elapsed < nextSound || session.combat.hidden(p)) return;
        nextSound = session.elapsed + 20;
        int range = loud ? 20 : p.isShiftKeyDown() ? 4 : 10;
        int sent = 0;
        for (var mob : units) {
            if (!mob.isAlive()
                    || mob.isNoAi()
                    || named(mob)
                    || mob.getTarget() != null
                    || mob.distanceToSqr(p) > range * range
                    || session.combat.distraction(mob) != null) continue;
            if (mob.hasLineOfSight(p)) mob.setTarget(p);
            else mob.getNavigation().moveTo(p.getX(), p.getY(), p.getZ(), 1.12);
            if (++sent >= 2) break;
        }
    }

    boolean interrupt(LivingEntity victim) {
        for (var officer : officers) if (officer.mob == victim) return officer.interrupt();
        return false;
    }

    boolean named(LivingEntity victim) {
        for (var officer : officers) if (officer.mob == victim) return true;
        return false;
    }

    boolean killed(LivingEntity victim) {
        if (!units.remove(victim)) return false;
        for (var officer : officers)
            if (officer.mob == victim) {
                var enemy = officer.enemy;
                officer.close();
                boolean ready = session.mission.defeated(enemy);
                if (ready) {
                    var loot = session.ground.layout().altar(enemy.boss());
                    session.ground.replace(loot, 0, "ochre_froglight");
                    session.ground.replace(loot, 1, "barrel");
                }
                session.updateTrophySign(enemy.boss());
                if (enemy.boss()) session.updateCoreSign();
                String result =
                        ready
                                ? "核心区"
                                        + (enemy.boss() ? "西" : "东")
                                        + "台可取「"
                                        + enemy.relic.title
                                        + "」 · 全场一份"
                                : "精英 1/2 · 再击败另一名解锁遗物";
                for (var runner : session.runners.values())
                    RaidEngine.tell(runner.player, enemy.title + " 已倒下 · " + result);
                break;
            }
        return true;
    }

    List<Mob> units() {
        return units;
    }

    void tick() {
        for (var officer : officers) {
            if (session.closed) return;
            if (officer.mob.isDeadOrDying()) killed(officer.mob);
            else officer.tick();
        }
        if (session.closed || session.elapsed % 20 != 0) return;
        units.removeIf(unit -> !unit.isAlive());
        for (var u : units) {
            if (!session.ground.contains(u.getX(), u.getY(), u.getZ())) {
                u.discard();
                continue;
            }
            if (u.isNoAi() || session.powers.frozen(u)) continue;
            if (u.hasHome() && !u.isWithinHome() && !u.isNoAi()) {
                u.setTarget(null);
                var home = u.getHomePosition();
                if (u.getNavigation().isDone() || session.elapsed % 60 == 0)
                    u.getNavigation().moveTo(home.getX() + .5, home.getY(), home.getZ() + .5, 1.15);
                continue;
            }
            var lure = session.combat.distraction(u);
            if (lure != null) {
                u.setTarget(null);
                u.getNavigation().moveTo(lure.x, lure.y, lure.z, 1.18);
                continue;
            }
            if (u.getTarget() instanceof ServerPlayer p && session.combat.hidden(p))
                u.setTarget(null);
            if (u.getTarget() instanceof ServerPlayer p && session.runners.containsKey(p.getUUID()))
                continue;
            ServerPlayer closest = null;
            double best = 15 * 15;
            for (var m : session.runners.values()) {
                if (session.combat.hidden(m.player)) continue;
                double d = m.player.distanceToSqr(u);
                if (d < best && u.hasLineOfSight(m.player)) {
                    best = d;
                    closest = m.player;
                }
            }
            if (closest != null) u.setTarget(closest);
        }
    }

    void removeViewer(ServerPlayer player) {
        for (var officer : officers) officer.removeViewer(player);
    }

    @Override
    public void close() {
        officers.forEach(RaidOverseer::close);
        units.forEach(Mob::discard);
        units.clear();
    }
}
