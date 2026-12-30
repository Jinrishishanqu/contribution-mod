package cn.contribution.raid;

import com.mojang.math.Transformation;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Analytic keyframes, evaluated at most four times a second by the server. Display entities do the
 * interpolation. The origin is the centre of the chest. All translations up to the last step are in
 * the rig's own pixels. Neither timing nor apparent motion changes a hit volume.
 */
final class RaidMotion {
    enum Action {
        OPENING,
        FINISHER,
        CONTACT
    }

    enum Pose {
        REST,
        WALK,
        WINDUP,
        STRIKE,
        STAGGER,
        RECOVER
    }

    private final RaidThreat foe;
    private final float wind, hit, hurt, rest, beat, swing, step, phase;
    private final boolean second;
    private final Quaternionf torso;
    private final Vector3f shift;

    RaidMotion(
            RaidThreat foe,
            Pose pose,
            float progress,
            int clock,
            boolean fast,
            Action action,
            boolean hurtNow) {
        this.foe = foe;
        second = action == Action.FINISHER;
        boolean bite = action == Action.CONTACT;
        float t = Math.clamp(progress, 0f, 1f);
        wind = pose == Pose.WINDUP ? (.30f + .70f * t * (2 - t)) * (bite ? .37f : 1) : 0;
        hit = pose == Pose.STRIKE ? (1 - t * .25f) * (bite ? .45f : 1) : 0;
        hurt = pose == Pose.STAGGER ? 1 - t * .65f : hurtNow ? .62f : 0;
        rest = pose == Pose.RECOVER ? 1 - t : 0;
        phase = clock * (fast ? .20f : .15f);
        beat = (float) Math.sin(phase);
        swing = (float) Math.sin(phase * .5f);
        step = pose == Pose.WALK ? (float) Math.sin(clock * .29f) : 0;
        float pitch = -.11f * wind + .18f * hit + .22f * hurt + .08f * rest;
        float roll = .022f * step + .11f * hurt;
        float height = .28f * swing - .8f * hurt - .28f * rest;
        float surge = -1.1f * wind + 1.8f * hit - 1.2f * hurt;
        float turn = 0;
        switch (foe.habit) {
            case TUSK -> {
                pitch += .23f * wind - .44f * hit;
                height += -.72f * wind + .78f * hit;
                surge += 1.15f * hit;
            }
            case SURF -> {
                roll += wind * (.32f + .14f * beat) - .30f * hit;
                height += 1.55f * wind + .58f * beat + 2.2f * hit;
                pitch -= .37f * hit;
            }
            case LID -> {
                height -= .32f * wind;
                pitch *= .25f;
                surge *= .35f;
            }
            case SPOOL -> {
                height += 1.2f * wind - .68f * hit;
                turn = .18f * wind * beat;
            }
            case WICK -> {
                roll += wind * .23f * swing;
                turn = -.21f * wind + .32f * hit;
            }
            case BURROW, SAND -> {
                height -= wind * 3.0f;
                pitch -= .32f * hit;
            }
            case DIVE, SKATE -> {
                height += 2.9f * wind;
                pitch += .36f * hit;
                roll += .20f * wind;
            }
            case SCISSOR -> {
                turn += .35f * wind - .32f * hit;
                roll += .10f * step;
            }
            case DRUM, QUAKE -> height += 2.0f * wind - .45f * hit;
            case ECLIPTIC -> roll += (second ? -.19f : .19f) * wind;
            case MIRAGE, HUNT, SCOUT, FLARE -> {
                height += .42f * beat - .8f * wind;
                turn += .24f * wind;
            }
            case WHEEL, CRASH, PISTON, RUSH -> {
                pitch *= .38f;
                surge -= .65f * wind;
            }
            case POLAR, REFLECT, TRACE, STILL, SPORE, GAZE -> height += .72f * swing + 1.25f * wind;
            case KILN, POOL -> {
                pitch += .16f * wind - .34f * hit;
                turn = .16f * beat * wind;
            }
            case HINGE, PLATE, SHIELD, SENTINEL -> height -= .45f * wind;
            case BREAKER -> height += second ? 2 * wind : -1.4f * wind;
            default -> {}
        }
        if (bite) {
            // The 15-tick close attack is a compact, low shoulder lunge, independent
            // of whichever area spell was used most recently.
            float load = pose == Pose.WINDUP ? 1 : 0;
            float lunge = pose == Pose.STRIKE ? 1 : 0;
            height -= load * .64f;
            pitch = load * .13f + lunge * .23f;
            surge = -load * .56f + lunge * 2.7f;
        }
        torso = new Quaternionf().rotationYXZ(turn, pitch, roll);
        shift = new Vector3f(0, 8 + height, surge);
    }

    static float panelOffset(int index) {
        int layer = (index + 1) / 2;
        return (index % 2 == 0 ? -layer : layer) / 16f;
    }

    Transformation joint(RaidRig.Bone bone, int index, float width, float seat) {
        int side = bone.side();
        float x = 0, y = 0, z = 0, rx = 0, ry = 0, rz = 0;
        boolean alternate = second && foe.boss();
        switch (bone.motion()) {
            case CORE -> {}
            case HEAD -> {
                rx = -.15f * wind + .26f * hit + .15f * hurt + .055f * swing;
                ry = .08f * beat * (1 - wind);
                z = .5f * step + 1.1f * hit;
                if (foe == RaidThreat.QUARTZ) {
                    rx += .55f * wind - .68f * hit;
                    y = -.9f * wind + 1.18f * hit;
                }
                if (foe == RaidThreat.TURTLE) z -= wind * (second ? 1 : 3);
                if (foe == RaidThreat.WATCHMAN || foe == RaidThreat.OWL)
                    ry += .52f * swing * (1 - wind);
            }
            case EAR -> rz = side * (.08f * beat - .3f * wind + .48f * hit);
            case HIND, LEG -> {
                float wave = (bone.motion() == RaidRig.Joint.HIND ? -1 : 1) * side * step;
                rx = .40f * wave - .08f * wind;
                y = .7f * Math.max(0, wave);
                z = .38f * wave - .50f * hit;
                if (foe == RaidThreat.SPINDLE) {
                    ry = side * (.62f * wind - .73f * hit);
                    x = side * (-1.55f * wind + 1.1f * hit);
                    rz = side * (.29f * wind * beat - .15f * hit);
                } else if (foe.body == RaidThreat.Body.SPIDER)
                    rz = side * (.25f * wind + .1f * wave);
            }
            case TREAD -> {
                z = side * .54f * step;
                y = .2f * beat * wind;
            }
            case WHEEL -> rx = phase * .5f + wind * 2.5f + hit * 4;
            case FIN, WING, SAIL -> {
                float strength =
                        bone.motion() == RaidRig.Joint.FIN
                                ? .20f
                                : bone.motion() == RaidRig.Joint.SAIL ? .28f : .48f;
                rz = side * (strength * beat * (1 - wind) + .57f * wind - .66f * hit - .35f * hurt);
                ry = side * (.45f * wind - .28f * hit);
                if (foe == RaidThreat.SCANBUG) {
                    // Fan housings stay almost horizontal. Their tilt follows the beam.
                    rz = side * (.08f * beat + .18f * wind - .15f * hit);
                    ry = side * (.16f * wind - .18f * hit);
                    rx = .16f * wind;
                } else if (foe == RaidThreat.OWL) {
                    ry = side * (.70f * (1 - wind) - .29f * wind + .67f * hit);
                    rz = side * (.12f * beat + .16f * wind - .30f * hit);
                } else if (foe == RaidThreat.SPARKBOX) {
                    rz = side * (.14f * beat + .38f * wind - .34f * hit);
                    ry = side * (-.6f * wind + .16f * hit);
                }
                if (foe == RaidThreat.SKATE) {
                    rz += side * (.34f * wind - .3f * hit);
                    y = side * .65f * (wind - hit);
                }
                if (foe == RaidThreat.POLLEN || foe == RaidThreat.DANCER) {
                    ry = side * (.35f * swing - .95f * wind + .27f * hit);
                    rz *= .55f;
                }
            }
            case RIBBON, SCROLL -> {
                ry = side * (.34f * swing + .65f * wind - .52f * hit);
                rx = .24f * beat + .58f * wind;
                if (foe == RaidThreat.SARCOPHAGUS) {
                    x = side * (1.6f * wind - .7f * hit);
                    rz = side * (.40f * wind - .48f * hit);
                }
            }
            case TAIL -> {
                ry = .33f * beat + .44f * wind - .52f * hit;
                rx = .14f * swing + .55f * wind - .22f * hit;
                if (foe == RaidThreat.VIXEN) {
                    ry = .20f * beat;
                    rx = .24f * wind - .32f * hit;
                    rz = .28f * swing + .35f * wind;
                }
            }
            case HORN -> {
                z = -1.4f * wind + 3 * hit;
                rx = -.28f * wind + .12f * hit;
            }
            case HOOD -> {
                if (foe == RaidThreat.GLASS) {
                    // Separate both eyelids, exposing the rotating bezel and fixed pupil.
                    x = side * (-1.8f + 3.1f * wind + 1.6f * hit + .5f * hurt);
                    ry = side * (.34f * wind - .18f * hit);
                } else {
                    float flare = foe == RaidThreat.PHARAOH ? .55f : .37f;
                    rz = -side * (.09f + .31f * wind - .23f * hit - .17f * hurt);
                    ry = side * (.14f * swing + flare * wind - .22f * hit);
                    x = side * (1.36f * wind - .45f * hurt);
                }
            }
            case UPPER ->
                    rx =
                            foe == RaidThreat.SARCOPHAGUS
                                    ? -.07f
                                            - 1.14f * wind
                                            + .07f * hit
                                            + .05f * beat * (1 - wind)
                                            + .08f * hurt
                                    : -.15f - .6f * wind + .12f * hit + .07f * beat + .14f * hurt;
            case JAW -> {
                rx = .12f + .5f * wind - .12f * hit + .08f * swing;
                y = -.6f * wind;
            }
            case TONGUE -> {
                z = 4.5f * hit - 2 * wind;
                ry = .2f * beat;
            }
            case CROWN -> {
                rx = -.18f * wind + .48f * hit + .22f * hurt;
                rz = .07f * swing;
                y = .36f * wind;
            }
            case VISOR -> {
                rx = -.55f * wind + .21f * hit + .22f * hurt;
                y = .44f * wind;
            }
            case TENDRIL, PETAL -> {
                rz = side * (.23f * beat + .56f * wind - .23f * hit - .28f * hurt);
                rx = .18f * swing - .6f * hit;
                z = 1.4f * hit;
            }
            case LURE -> {
                rz = .17f * swing;
                rx = .24f * beat - .5f * wind + .55f * hit;
                y = 1.1f * wind;
            }
            case LEAF -> {
                ry = side * (.18f * beat - .55f * wind + .48f * hit);
                rz = side * (.12f * swing + .35f * wind);
            }
            case STING -> {
                rx = .17f * swing - .45f * wind + .66f * hit;
                ry = .26f * beat * (1 - wind);
                z = 2.2f * hit;
            }
            case MAGNET -> {
                x = side * (2.1f * wind - 2 * hit);
                rx = (alternate ? 1 : -1) * side * (2.1f * wind + .2f * swing);
            }
            case SPIN ->
                    rz =
                            switch (foe) {
                                case COMPASSBUG ->
                                        .33f * swing * (1 - wind) + .82f * wind - .67f * hit;
                                case SPINDLE -> phase * .22f + 2.6f * wind - .52f * hurt;
                                case GLASS -> .12f * beat + .74f * wind - .3f * hit;
                                default -> phase * .48f + wind * 2.4f + hit * 3;
                            };
            case ORBIT -> {
                ry =
                        foe == RaidThreat.ASTROLABE
                                ? .12f * swing * (1 - wind)
                                : phase * .47f + 1.45f * wind;
                rz = .2f * swing;
            }
            case VANE -> rx = side * (phase * .5f + 1.8f * wind);
            case VENT -> {
                y = wind * 1.65f + hit * 2.28f + .12f * beat;
                rz = side * .32f * wind;
                if (foe == RaidThreat.WAX) {
                    y += .7f * swing * wind - 1.55f * hurt;
                    x = 1.35f * beat * wind;
                    rz = -.38f * wind * beat;
                }
            }
            case BELLOWS -> {
                z = 1.9f * hit - 1.32f * wind + .23f * beat;
                rx = -.16f * wind + .24f * hit;
            }
            case PINCER -> {
                ry = side * (.43f * wind - .55f * hit + .07f * swing);
                rz = side * (.29f * wind - .28f * hurt);
                rx = -.26f * wind + .12f * hit;
                z = 1.8f * hit;
            }
            case RAM -> {
                z = 2.45f * hit - 1.28f * wind;
                rx = -.17f * wind + .06f * hit;
            }
            case PISTON -> {
                if (foe == RaidThreat.URCHIN) {
                    rz = side * (.70f * wind - .17f * hit);
                    y = 1.44f * wind - .56f * hit;
                    x = side * (1.52f * hit - .44f * wind);
                } else {
                    z = 3.1f * hit - 1.5f * wind + side * .65f * step;
                    rx = -.22f * wind;
                }
            }
            case WINCH, HOOK -> {
                // Both parts share the same hinge travel; only the chain plunges on impact.
                y = 1.25f * wind - 1.4f * hit;
                z = hit * 1.25f;
                if (bone.motion() == RaidRig.Joint.HOOK) {
                    y += 1.2f * wind - 2.3f * hit;
                    rz = .21f * swing * (1 - wind);
                }
            }
            case PRESS -> y = 2.45f * wind - 3.48f * hit + .24f * beat;
            case HAMMER -> {
                rx = -.72f * wind + .47f * hit + .12f * step;
                rz = side * .27f * wind;
            }
            case DRUM -> {
                z = hit * .48f - .55f * wind;
                rx = .05f * swing - .17f * hit;
            }
            case MALLET -> {
                float active = side == 0 || (alternate ? side < 0 : side > 0) ? 1 : .44f;
                rz = side * active * (-.54f * wind + .92f * hit);
                rx = active * (.25f * wind + .65f * hit) + .15f * beat;
                y = 1.6f * wind - 2.5f * hit;
                z = hit * 1.2f;
            }
        }
        // ItemDisplay NONE rotates a model by 180 degrees. -Z in the modelling tool is +Z here.
        float unit = width / 16;
        var pivot = new Vector3f(bone.x() + x, bone.y() + y - 8, -bone.z() + z);
        var turn = new Quaternionf(torso).rotateYXZ(ry, rx, rz);
        if (alternate && (wind > 0 || hit > 0))
            RaidFinisher.pose(foe, bone, wind, hit, pivot, turn);
        // Separate touching panels in the local frame, including as the torso rolls.
        // At most three sixteenths of one model texel. Keep the core exactly centred.
        float offset = panelOffset(index);
        pivot.add(offset, offset, offset);
        torso.transform(pivot);
        pivot.add(shift).mul(unit).add(0, -seat, 0);
        return new Transformation(pivot, turn, new Vector3f(width), null);
    }
}
