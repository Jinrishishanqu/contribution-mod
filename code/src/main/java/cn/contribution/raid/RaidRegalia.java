package cn.contribution.raid;

import cn.contribution.raid.RaidMotion.Pose;

import com.mojang.math.Transformation;

import net.minecraft.network.chat.Component;
import net.minecraft.util.Brightness;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;

import org.joml.Vector3f;

import java.util.Objects;

/**
 * One vehicle takes hits, one immutable rig follows it. Transform metadata carries only keyframes.
 * No tick teleports, per-viewer proxy entities, client packets or spatial entity searches.
 */
final class RaidRegalia implements AutoCloseable {
    private final RaidSession session;
    private final Mob mob;
    private final RaidThreat enemy;
    private final RaidRig rig;
    private final Display.ItemDisplay[] parts;
    private Display.TextDisplay label;
    private Component title;
    private Pose current;
    private RaidMotion.Action launched = RaidMotion.Action.OPENING;
    private int retry, frameAt, hurtUntil, launchUntil;
    private float facing;
    private boolean lit, lastHit, outlined;
    private double lastX, lastZ;

    RaidRegalia(RaidSession session, Mob mob, RaidThreat enemy) {
        this.session = session;
        this.mob = mob;
        this.enemy = enemy;
        rig = RaidRig.forEnemy(enemy);
        parts = new Display.ItemDisplay[rig.bones().size()];
    }

    private boolean create() {
        for (int i = 0; i < parts.length; i++) {
            var prop = RaidArt.display(session.engine.level, rig.part(i));
            prop.addTag("contribution.raid.bone");
            prop.snapTo(mob.getX(), mob.getY(), mob.getZ(), mob.getYRot(), 0);
            prop.setViewRange(1.25f);
            prop.setWidth(5);
            prop.setHeight(3);
            prop.setPosRotInterpolationDuration(3);
            if (!session.engine.level.addFreshEntity(prop) || !prop.startRiding(mob, true, false)) {
                prop.discard();
                close();
                retry = session.elapsed + 100;
                return false;
            }
            parts[i] = prop;
        }
        // Boss cues already have a dedicated health bar. A second large, world-space title
        // can sit on top of the countdown when the player is in melee range.
        if (!enemy.boss()) {
            label = new Display.TextDisplay(EntityTypes.TEXT_DISPLAY, session.engine.level);
            label.addTag(RaidGuards.TAG);
            label.addTag("contribution.raid.caption");
            label.snapTo(mob.getX(), mob.getY(), mob.getZ(), 0, 0);
            label.setViewRange(.6f);
            label.setBillboardConstraints(Display.BillboardConstraints.VERTICAL);
            label.setBackgroundColor(0x70121920);
            label.setFlags(Display.TextDisplay.FLAG_SHADOW);
            if (!session.engine.level.addFreshEntity(label)
                    || !label.startRiding(mob, true, false)) {
                close();
                retry = session.elapsed + 100;
                return false;
            }
            float seat = (float) (mob.getPassengerRidingPosition(label).y - mob.getY());
            float top = mob.getBbWidth() * 1.48f;
            label.setTransformation(
                    new Transformation(
                            new Vector3f(0, top - seat, 0), null, new Vector3f(.89f), null));
        }
        if (mob instanceof RaidBody body) body.assembled(true);
        return true;
    }

    void struck() {
        hurtUntil = session.elapsed + 7;
    }

    void launch(RaidMotion.Action action) {
        launched = action;
        launchUntil = session.elapsed + 5;
    }

    void update(
            boolean nearby,
            boolean angry,
            RaidMotion.Action preparing,
            int windupStart,
            int fireAt,
            int recoveredAt,
            int recoverUntil,
            boolean staggered,
            boolean dash) {
        if (!mob.isAlive()) {
            close();
            return;
        }
        int now = session.elapsed;
        // Defer assembly until the root has been paired with a player. A client can otherwise
        // receive passenger references before it knows its vehicle after an arena teleport.
        if (mob instanceof RaidBody body && !body.tracked()) {
            if (parts[0] != null) close();
            body.assembled(true);
            return;
        }
        if (label != null && (label.isRemoved() || label.getVehicle() != mob)) close();
        if (parts[0] != null)
            for (var p : parts)
                if (p.getVehicle() != mob || p.isRemoved()) {
                    close();
                    break;
                }
        boolean first = parts[0] == null;
        if (first && (now < retry || !create())) return;
        boolean marked = mob instanceof RaidBody body && body.outline();
        if (first || marked != outlined) {
            for (var part : parts) part.setGlowingTag(marked);
            outlined = marked;
        }
        if (label != null && !Objects.equals(title, mob.getCustomName())) {
            title = mob.getCustomName();
            label.setText(title == null ? Component.empty() : title);
        }
        boolean hit = now < hurtUntil;
        double dx = mob.getX() - lastX, dz = mob.getZ() - lastZ;
        boolean moving = !first && dx * dx + dz * dz > .015;
        lastX = mob.getX();
        lastZ = mob.getZ();
        Pose pose;
        float progress = 0;
        // A combo can already have acquired its next mark on the impact tick.
        // Finish the previous stroke before preparing the next one.
        boolean releasing = dash || now < launchUntil;
        var action = releasing ? launched : preparing;
        if (releasing || fireAt > 0 && fireAt - now <= 5) {
            pose = Pose.STRIKE;
        } else if (fireAt > now) {
            pose = Pose.WINDUP;
            progress = (float) (now - windupStart) / Math.max(1, fireAt - windupStart - 10);
        } else if (recoverUntil > now) {
            pose = staggered ? Pose.STAGGER : Pose.RECOVER;
            progress = (float) (now - recoveredAt) / Math.max(1, recoverUntil - recoveredAt);
        } else pose = moving ? Pose.WALK : Pose.REST;
        boolean change = first || current != pose || lastHit != hit;
        float yaw = mob.getYRot();
        boolean turn = first || Math.abs(Mth.wrapDegrees(yaw - facing)) >= 4;
        if (turn) {
            for (var p : parts) p.setYRot(yaw);
            facing = yaw;
        }
        if (!change && (!nearby || now < frameAt)) return;
        int interval = pose == Pose.REST && !angry ? 15 : 5;
        int duration = first ? 0 : hit || pose == Pose.STRIKE ? 3 : interval;
        var frame = new RaidMotion(enemy, pose, progress, now, angry, action, hit);
        boolean bright = pose == Pose.WINDUP || pose == Pose.STRIKE || hit;
        for (int i = 0; i < parts.length; i++) {
            var p = parts[i];
            var bone = rig.bones().get(i);
            float seat = (float) (mob.getPassengerRidingPosition(p).y - mob.getY());
            if (p.getTransformationInterpolationDuration() != duration)
                p.setTransformationInterpolationDuration(duration);
            p.setTransformation(frame.joint(bone, i, mob.getBbWidth(), seat));
            p.setTransformationInterpolationDelay(0);
            if (first || lit != bright)
                p.setBrightnessOverride(bright ? Brightness.FULL_BRIGHT : null);
        }
        frameAt = now + interval;
        current = pose;
        lastHit = hit;
        lit = bright;
    }

    @Override
    public void close() {
        if (label != null) {
            label.discard();
            label = null;
            title = null;
        }
        for (int i = 0; i < parts.length; i++)
            if (parts[i] != null) {
                parts[i].discard();
                parts[i] = null;
            }
        if (mob.isAlive() && mob instanceof RaidBody body) body.assembled(false);
        current = null;
    }
}
