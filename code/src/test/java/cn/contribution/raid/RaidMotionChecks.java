package cn.contribution.raid;

import cn.contribution.raid.RaidMotion.Action;
import cn.contribution.raid.RaidMotion.Pose;

import org.joml.Matrix4f;

/** Hold clock and damage state fixed. Ignore the torso's movement when testing a hinge. */
final class RaidMotionChecks {
    private RaidMotionChecks() {}

    private static Matrix4f[] pose(
            RaidThreat enemy, RaidRig rig, Pose pose, Action action, int tick) {
        var motion = new RaidMotion(enemy, pose, 1, tick, false, action, false);
        var parts = new Matrix4f[rig.bones().size()];
        for (int i = 0; i < parts.length; i++) {
            var view = motion.joint(rig.bones().get(i), i, enemy.boss() ? 1.79f : 1.2f, 1.3f);
            if (!view.getMatrix().isFinite())
                throw new AssertionError(enemy + " " + pose + " " + action);
            parts[i] = new Matrix4f(view.getMatrix());
        }
        var inverse = new Matrix4f(parts[0]).invert();
        for (int i = 1; i < parts.length; i++) parts[i].mulLocal(inverse);
        return parts;
    }

    private static float difference(Matrix4f a, Matrix4f b) {
        float largest = 0;
        for (int c = 0; c < 4; c++) {
            for (int r = 0; r < 3; r++)
                largest = Math.max(largest, Math.abs(a.get(c, r) - b.get(c, r)));
        }
        return largest;
    }

    private static float change(Matrix4f[] a, Matrix4f[] b) {
        float largest = 0;
        for (int i = 1; i < a.length; i++) largest = Math.max(largest, difference(a[i], b[i]));
        return largest;
    }

    public static void main(String[] args) {
        verify();
    }

    static void verify() {
        var heights = new java.util.TreeSet<Double>();
        for (int i = 0; i < 3; i++) {
            heights.add(RaidWarning.height(79.02, true, i));
            heights.add(RaidWarning.height(79.02, false, i));
        }
        if (heights.size() != 6
                || heights.first() <= 79
                || heights.last() >= 79.08
                || RaidWarning.height(79, true, 2) >= RaidWarning.height(79, false, 0))
            throw new AssertionError("Coincident ground markers");
        for (int i = 0; i < 7; i++) {
            float delta = RaidMotion.panelOffset(i);
            if (Math.abs(delta) > .1875f || (i == 0 && delta != 0))
                throw new AssertionError("Off-grid rig");
            for (int j = 0; j < i; j++) {
                if (Math.abs(delta - RaidMotion.panelOffset(j)) < .0625f)
                    throw new AssertionError("Joint depth");
            }
        }
        int hinges = 0, sequences = 0;
        for (var enemy : RaidThreat.values()) {
            if (enemy.boss()
                    && (enemy.opener.gesture.isBlank()
                            || enemy.finisher.gesture.isBlank()
                            || enemy.opener.gesture.equals(enemy.finisher.gesture)))
                throw new AssertionError("Missing windup guide " + enemy);
            var rig = RaidRig.forEnemy(enemy);
            var rest = pose(enemy, rig, Pose.REST, Action.OPENING, 20);
            var move = pose(enemy, rig, Pose.WALK, Action.OPENING, 20);
            var wind = pose(enemy, rig, Pose.WINDUP, Action.OPENING, 20);
            var strike = pose(enemy, rig, Pose.STRIKE, Action.OPENING, 20);
            for (int i = 1; i < rest.length; i++) {
                // Allow the sub-pixel seam bias. A rigid attachment should still fail.
                if (Math.max(
                                difference(rest[i], move[i]),
                                Math.max(
                                        difference(rest[i], wind[i]),
                                        difference(rest[i], strike[i])))
                        < .006f)
                    throw new AssertionError("Static hinge " + enemy + " " + rig.bones().get(i));
                hinges++;
            }
            for (Pose phase : new Pose[] {Pose.WINDUP, Pose.STRIKE}) {
                var opener = phase == Pose.WINDUP ? wind : strike;
                var contact = pose(enemy, rig, phase, Action.CONTACT, 20);
                if (difference(opener[0], contact[0]) < .02 && change(opener, contact) < .025)
                    throw new AssertionError("Unmarked melee " + enemy + " " + phase);
                if (!enemy.boss()) continue;
                var finish = pose(enemy, rig, phase, Action.FINISHER, 20);
                // 0.05 is roughly one voxel of travel or three degrees of rotation.
                if (change(opener, finish) < .05 || change(contact, finish) < .05)
                    throw new AssertionError("Overlapping actions " + enemy + " " + phase);
                sequences++;
            }
        }
        if (sequences != 48 || hinges != 326) throw new AssertionError(sequences + " / " + hinges);
        System.out.println(
                "RAID_MOTION_PASS "
                        + hinges
                        + " independent hinges, "
                        + sequences
                        + " differentiated boss frames, 88 contact attacks");
    }
}
