package cn.contribution.raid;

import com.mojang.math.Transformation;

import net.minecraft.util.Brightness;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Mob;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Locale;

/**
 * Two non-colliding crests are passengers of a boss, so the real mob owns movement and damage.
 * Metadata changes only on pose transitions and meaningful turns; the client interpolates.
 */
final class RaidRegalia implements AutoCloseable {
    enum Pose {
        IDLE,
        READY,
        EXPOSED,
        SURGE
    }

    private final RaidSession session;
    private final Mob mob;
    private final RaidThreat enemy;
    private final Display.ItemDisplay[] parts = new Display.ItemDisplay[2];
    private Pose current;
    private float facing;
    private int retry;

    RaidRegalia(RaidSession session, Mob mob, RaidThreat enemy) {
        this.session = session;
        this.mob = mob;
        this.enemy = enemy;
    }

    private boolean create() {
        var base = "crest_" + enemy.theme.name().toLowerCase(Locale.ROOT);
        for (int i = 0; i < parts.length; i++) {
            var prop = RaidArt.display(session.engine.level, base + (i == 0 ? "_left" : "_right"));
            prop.snapTo(mob.getX(), mob.getY(), mob.getZ(), 0, 0);
            prop.setViewRange(.8f);
            prop.setTransformationInterpolationDuration(5);
            prop.setPosRotInterpolationDuration(4);
            if (!session.engine.level.addFreshEntity(prop) || !prop.startRiding(mob, true, false)) {
                prop.discard();
                close();
                retry = session.elapsed + 100;
                return false;
            }
            parts[i] = prop;
        }
        return true;
    }

    void update(boolean nearby, Pose pose) {
        if (!nearby || !mob.isAlive()) {
            if (current != null) close();
            return;
        }
        if (current != null && (parts[0].getVehicle() != mob || parts[1].getVehicle() != mob))
            close();
        if (current == null && (session.elapsed < retry || !create())) return;
        float yaw = mob.yBodyRot;
        if (current == pose && Math.abs(Mth.wrapDegrees(yaw - facing)) < 6) return;
        boolean change = current != pose;
        for (int i = 0; i < parts.length; i++) {
            var prop = parts[i];
            prop.setYRot(yaw);
            if (!change) continue;
            int sign = i == 0 ? -1 : 1;
            float pivot = (float) (mob.getPassengerRidingPosition(prop).y - mob.getY());
            float x = pose == Pose.READY ? .96f : pose == Pose.SURGE ? .84f : .69f;
            float y =
                    switch (pose) {
                        case IDLE -> 1.49f;
                        case READY -> 1.98f;
                        case EXPOSED -> 1.12f;
                        case SURGE -> 1.69f;
                    };
            float z = pose == Pose.EXPOSED ? .18f : -.27f;
            float roll =
                    switch (pose) {
                        case IDLE -> .22f;
                        case READY -> .72f;
                        case EXPOSED -> -.36f;
                        case SURGE -> .45f;
                    };
            if (enemy == RaidThreat.WATCHMAN) roll *= .35f;
            float scale = pose == Pose.READY ? 1.12f : .91f;
            var offset = new Vector3f(sign * x, y - pivot, z);
            var rot = new Quaternionf().rotationZ(-sign * roll);
            prop.setTransformation(new Transformation(offset, rot, new Vector3f(scale), null));
            prop.setTransformationInterpolationDelay(0);
            prop.setBrightnessOverride(pose == Pose.READY ? Brightness.FULL_BRIGHT : null);
        }
        current = pose;
        facing = yaw;
    }

    @Override
    public void close() {
        for (int i = 0; i < parts.length; i++)
            if (parts[i] != null) {
                parts[i].discard();
                parts[i] = null;
            }
        current = null;
    }
}
