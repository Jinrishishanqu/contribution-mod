package cn.contribution.industry;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Player combat cooldowns on the server thread. No entity scans or scheduled work. */
public final class CompletedCombat {
    private static final Map<UUID, Window> WINDOWS = new HashMap<>();

    private CompletedCombat() {}

    public static void killed(
            StatisticsService service,
            ServerPlayer player,
            LivingEntity victim,
            DamageSource damage) {
        if (victim instanceof Player
                || victim instanceof AbstractVillager
                || victim instanceof OwnableEntity pet && pet.getOwnerReference() != null
                || damage.getEntity() != player
                || damage.getDirectEntity() != player
                        && !(damage.getDirectEntity() instanceof Projectile)) return;
        int tick = player.level().getServer().getTickCount();
        Window window = WINDOWS.computeIfAbsent(player.getUUID(), ignored -> new Window());
        if (window.accept(tick)) {
            service.activity(
                    player,
                    victim instanceof Enemy
                            ? "contribution:entity/kill_hostile"
                            : "contribution:entity/kill",
                    1);
        }
    }

    public static void forget(UUID id) {
        WINDOWS.remove(id);
    }

    public static void clear() {
        WINDOWS.clear();
    }

    public static boolean treatmentAllowed(UUID recipient, int tick) {
        Window window = WINDOWS.computeIfAbsent(recipient, ignored -> new Window());
        if (window.treated && tick - window.lastTreatment < 12000) return false;
        window.treated = true;
        window.lastTreatment = tick;
        return true;
    }

    /** The first direct kill opens a rolling half-second window shared by all target types. */
    static final class Window {
        private int last;
        private boolean started;
        private int lastTreatment;
        private boolean treated;

        boolean accept(int tick) {
            if (started && tick - last < 10) return false;
            started = true;
            last = tick;
            return true;
        }
    }
}
