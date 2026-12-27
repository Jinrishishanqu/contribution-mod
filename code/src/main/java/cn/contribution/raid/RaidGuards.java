package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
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

import java.util.ArrayList;
import java.util.List;

final class RaidGuards implements AutoCloseable {
    static final String TAG = cn.contribution.raid.world.RaidGround.TAG;
    private final List<Mob> units = new ArrayList<>();
    private final RaidSession session;
    private int limit;
    private RaidOverseer overseer;

    private enum Role {
        PATROL,
        MARKSMAN,
        OVERSEER
    }

    RaidGuards(RaidSession session) {
        this.session = session;
    }

    void start() {
        int count = session.runners.size();
        limit = 10 + count * 2;
        var posts = session.ground.layout().posts();
        for (int k = 0; k < Math.min(posts.size(), 5 + count * 2); k++) {
            // Vary patrols without exposing a sniper at the first spawn or the free exit.
            boolean ranged =
                    k >= 2 && k < 8 && Math.floorMod(k + session.ground.layout().seed(), 3) == 0;
            spawn(posts.get(k), ranged ? Role.MARKSMAN : Role.PATROL);
        }
        spawn(new RaidLayout.Spot(0, -4), Role.OVERSEER);
    }

    private static void equip(Mob mob, EquipmentSlot slot, ItemStack item) {
        if (item.isDamageableItem()) item.set(DataComponents.UNBREAKABLE, Unit.INSTANCE);
        mob.setItemSlot(slot, item);
        mob.setDropChance(slot, 0);
    }

    private void spawn(RaidLayout.Spot at, Role role) {
        if (units.size() >= limit) return;
        var level = session.engine.level;
        var theme = session.ground.layout().theme();
        boolean heavy = role == Role.OVERSEER, ranged = role == Role.MARKSMAN;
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
        mob.setPersistenceRequired();
        mob.setCanPickUpLoot(false);
        mob.setCustomName(
                Component.literal(heavy ? RaidOverseer.NAME : ranged ? "高压哨兵" : "巡检员")
                        .withStyle(heavy ? ChatFormatting.RED : ChatFormatting.GOLD));
        equip(
                mob,
                EquipmentSlot.HEAD,
                new ItemStack(
                        heavy
                                ? Items.NETHERITE_HELMET
                                : ranged ? Items.CHAINMAIL_HELMET : Items.IRON_HELMET));
        equip(
                mob,
                EquipmentSlot.MAINHAND,
                new ItemStack(heavy ? Items.STONE_AXE : ranged ? Items.BOW : Items.STICK));
        var vest = new ItemStack(Items.LEATHER_CHESTPLATE);
        vest.set(
                DataComponents.DYED_COLOR,
                new DyedItemColor(
                        switch (theme) {
                            case DEPOT -> 0xE78A18;
                            case FROST -> 0x3F89BD;
                            case FORGE -> 0xAB331F;
                        }));
        equip(mob, EquipmentSlot.CHEST, vest);
        mob.getAttribute(Attributes.MAX_HEALTH)
                .setBaseValue(heavy ? 34 + (session.runners.size() - 1) * 6 : ranged ? 12 : 14);
        mob.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(heavy ? .20 : .245);
        if (!ranged) mob.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(heavy ? 2 : 3);
        mob.getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(18);
        mob.setHealth(mob.getMaxHealth());
        if (level.addFreshEntity(mob)) {
            units.add(mob);
            if (heavy) overseer = new RaidOverseer(session, mob);
        }
    }

    void alert(RaidSession.Runner runner, RaidLayout.Site site) {
        if (site.kind() != RaidLayout.Kind.POWER
                && site.kind() != RaidLayout.Kind.CORE
                && site.value() != 2) return;
        var point = site.at();
        spawn(
                new RaidLayout.Spot(point.x() < 0 ? -18 : 18, point.z() >= 0 ? 12 : -12),
                Role.PATROL);
        for (var unit : units)
            if (unit.distanceToSqr(runner.player) <= 23 * 23) unit.setTarget(runner.player);
    }

    boolean killed(LivingEntity victim) {
        return units.remove(victim);
    }

    List<Mob> units() {
        return units;
    }

    void tick() {
        if (overseer != null) overseer.tick();
        if (session.closed || session.elapsed % 20 != 0) return;
        units.removeIf(unit -> !unit.isAlive());
        for (var u : units) {
            if (!session.ground.contains(u.getX(), u.getY(), u.getZ())) {
                u.discard();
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

    @Override
    public void close() {
        units.forEach(Mob::discard);
        units.clear();
    }
}
