package cn.contribution.raid;

import static cn.contribution.raid.RaidRig.Joint.*;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The second named attack has its own silhouette. Add local hinge rotations and chest-space
 * translation to the base pose before the carrier turns. Reuse this joint's two transform objects.
 * The server sends no extra parts or animation packets, including on the frame a combo starts.
 */
final class RaidFinisher {
    private RaidFinisher() {}

    static void pose(
            RaidThreat enemy,
            RaidRig.Bone bone,
            float wind,
            float hit,
            Vector3f pivot,
            Quaternionf turn) {
        int s = bone.side();
        var joint = bone.motion();
        switch (enemy) {
            case FOREMAN -> {
                // Drop the bumper and cock the two push rods for the charge.
                if (joint == RAM) pivot.add(0, -1.6f * wind, 1.15f * hit);
                if (joint == PISTON) turn.rotateX(.58f * wind - .36f * hit);
            }
            case GANTRY -> {
                // The hook retracts and the two claws become a single descending press.
                if (joint == HOOK) pivot.y += 1.35f * (wind + hit);
                if (joint == PINCER) {
                    turn.rotateZ(-s * (.81f * wind - .21f * hit));
                    pivot.y += 2.0f * wind - 1.67f * hit;
                }
            }
            case DYNAMO -> {
                if (joint == MAGNET) {
                    pivot.x -= s * (2.68f * wind - 1.32f * hit);
                    turn.rotateZ(s * (.42f * wind - .65f * hit));
                }
            }
            case ADMIRAL -> {
                if (joint == HORN) turn.rotateX(-.67f * wind + .56f * hit);
                if (joint == TAIL) pivot.y += 1.45f * wind - 1.31f * hit;
                if (joint == FIN) turn.rotateZ(-s * (.49f * wind - .44f * hit));
            }
            case ICECLAW -> {
                // The return rake points both spines down parallel tracks instead of closing the
                // gap.
                if (joint == PINCER) {
                    turn.rotateY(s * (-.59f * wind + .76f * hit));
                    pivot.x += s * (1.2f * wind + .81f * hit);
                }
                if (joint == VISOR) pivot.y += wind - 1.05f * hit;
            }
            case AURORA -> {
                if (joint == SAIL) turn.rotateZ(s * (.64f * wind + .39f * hit));
                if (joint == TAIL) turn.rotateY(-.92f * wind + .71f * hit);
            }
            case SMITH -> {
                // The fire cross comes from both hammers instead of the vent.
                if (joint == HAMMER) {
                    pivot.y += 1.82f * wind - 1.5f * hit;
                    turn.rotateZ(s * (-.91f * wind + .71f * hit));
                }
                if (joint == VENT) pivot.y -= 1.33f * (wind + hit);
            }
            case CRUCIBLE -> {
                if (joint == TAIL) turn.rotateY(-1.18f * wind + .91f * hit);
                if (joint == HEAD) turn.rotateY(.44f * wind - .48f * hit);
                if (joint == HIND) pivot.y += (s > 0 ? 1 : .15f) * wind;
            }
            case BELLOWS -> {
                if (joint == BELLOWS) {
                    pivot.z += 2.4f * wind - 3.18f * hit;
                    turn.rotateX(.41f * wind - .25f * hit);
                }
                if (joint == HEAD) turn.rotateX(-.36f * wind + .41f * hit);
            }
            case WARDEN -> {
                if (joint == CROWN) {
                    pivot.y += 1.33f * wind - 1.61f * hit;
                    turn.rotateY(.92f * wind - .54f * hit);
                }
                if (joint == LEG) turn.rotateX(-.56f * wind + .35f * hit);
            }
            case POLLEN -> {
                if (joint == WING)
                    turn.rotateY(s * (1.24f * wind - .78f * hit)).rotateZ(s * .52f * wind);
                if (joint == RIBBON) pivot.y += wind - 1.45f * hit;
            }
            case SNAP -> {
                if (joint == JAW) turn.rotateX(.44f * wind - .18f * hit);
                if (joint == TONGUE) pivot.z += 1.6f * wind + 2.6f * hit;
                if (joint == PETAL) turn.rotateZ(s * (-.89f * wind + .5f * hit));
            }
            case PHARAOH -> {
                // Narrow the hood and aim the head for the single line.
                if (joint == HOOD) {
                    pivot.x -= s * (2 * wind + hit);
                    turn.rotateY(-s * (.92f * wind + .53f * hit));
                }
                if (joint == HEAD) pivot.z += 1.74f * hit;
            }
            case STINGER -> {
                if (joint == STING) turn.rotateY(1.13f * wind - .94f * hit);
                if (joint == PINCER) {
                    pivot.x += s * (-1.18f * wind + 1.78f * hit);
                    turn.rotateX(.46f * wind - .33f * hit);
                }
            }
            case SOLSTICE -> {
                if (joint == WHEEL) {
                    pivot.x += s * (1.65f * wind - .54f * hit);
                    turn.rotateZ(s * (.42f * wind - .36f * hit));
                }
                if (joint == RAM) pivot.y += 2.26f * wind - 1.8f * hit;
            }
            case REGENT -> {
                if (joint == TENDRIL) {
                    pivot.x += s * (1.18f * wind - .88f * hit);
                    turn.rotateZ(s * (-.92f * wind + .83f * hit));
                }
                if (joint == CROWN) turn.rotateX(.61f * wind - .45f * hit);
            }
            case ANGLER -> {
                if (joint == LURE) {
                    turn.rotateX(.96f * wind - .82f * hit);
                    pivot.z += 1.57f * wind - 1.64f * hit;
                }
                if (joint == JAW) turn.rotateX(-.31f * wind + .47f * hit);
            }
            case TURTLE -> {
                if (joint == CROWN) turn.rotateY(.73f * wind - .53f * hit);
                if (joint == LEG || joint == HIND) {
                    turn.rotateZ(s * (.39f * wind - .42f * hit));
                    pivot.x += s * (1.1f * wind + .66f * hit);
                }
            }
            case WATCHMAN -> {
                if (joint == LURE) pivot.y -= 2.15f * wind + 1.03f * hit;
                if (joint == WING) turn.rotateX(.54f * wind - .46f * hit).rotateZ(-s * .66f * wind);
            }
            case VIXEN -> {
                if (joint == TAIL) turn.rotateY(1.12f * wind - .93f * hit);
                if (joint == HEAD) turn.rotateY(-.42f * wind + .51f * hit);
            }
            case TAIKO -> {
                // The second hand leads on the high beat, then both sticks fall.
                if (joint == MALLET) pivot.y += (s < 0 ? .69f : 1.57f) * wind - .85f * hit;
                if (joint == DRUM) turn.rotateX(.39f * wind - .42f * hit);
            }
            case ARCHIVIST -> {
                if (joint == LEAF) turn.rotateY(s * (1.29f * wind - .84f * hit));
                if (joint == ORBIT) turn.rotateX(.76f * wind - .58f * hit);
            }
            case PALIMPSEST -> {
                if (joint == SCROLL) {
                    turn.rotateZ(s * (.73f * wind - .96f * hit));
                    pivot.x += s * (-1.07f * wind + 1.6f * hit);
                }
                if (joint == TENDRIL) turn.rotateY(s * (.67f * wind - .45f * hit));
            }
            case ASTROLABE -> {
                if (joint == ORBIT) turn.rotateZ(1.57f * (wind + hit));
                if (joint == FIN) turn.rotateX(s * (.61f * wind - .38f * hit));
            }
            default -> throw new IllegalArgumentException("Missing second attack for " + enemy);
        }
    }
}
