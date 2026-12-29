package cn.contribution.raid;

/** Horizontal geometry in blocks relative to a facing, crouching defender. */
final class RaidFormation {
    static final double SPRINT = 30;

    private RaidFormation() {}

    static boolean covers(
            double fx, double fz, double ex, double ez, double dx, double dz, boolean self) {
        double distance = ex * ex + ez * ez;
        double facing = fx * ex + fz * ez;
        if (distance < .01 || facing <= 0 || 4 * facing * facing < distance) return false;
        if (self) return true;
        double behind = -(fx * dx + fz * dz);
        return behind > 0 && dx * dx + dz * dz <= 9 && Math.abs(fx * dz - fz * dx) <= 1.25;
    }

    static float transfer(float owner, float health, float max, boolean cooperative) {
        if (!cooperative || owner <= 6 || health <= 0) return 0;
        return Math.max(0, Math.min(Math.min(4, owner - 6), max - health));
    }

    /** Every half second. Don't turn a teleport, a launch pad or a fall into stored distance. */
    static double stride(double old, double squared, double dy, boolean grounded) {
        if (!grounded || squared < .04 || squared > 16 || Math.abs(dy) > 1.25) return old;
        return Math.min(SPRINT, old + Math.sqrt(squared));
    }
}
