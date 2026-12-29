package cn.contribution.raid;

import java.util.UUID;

/** One equipped weapon for the entire deployment. A missed hit never enters this state machine. */
final class RaidWeaponState {
    private UUID marked;
    private int expires, available, charge;
    private int ready;

    boolean cooling(int now) {
        return now < available;
    }

    int seconds(int now) {
        return Math.max(0, (available - now + 19) / 20);
    }

    void cool(int now, int ticks) {
        available = now + ticks;
        charge = 0;
        marked = null;
        ready = 0;
    }

    /** Return the old mark, then mark this victim for a switch or a consecutive hit. */
    UUID mark(UUID victim, int now, int duration) {
        UUID old = now < expires ? marked : null;
        marked = victim;
        expires = now + duration;
        return old;
    }

    /** Same-target pairs cannot overlap. The last hit of one pair is not the first of another. */
    boolean pair(UUID victim, int now, int duration) {
        if (!victim.equals(mark(victim, now, duration))) return false;
        marked = null;
        return true;
    }

    /** The first hit starts a window. More hits cannot maintain a stored cast forever. */
    int heat(int now) {
        if (cooling(now)) return 0;
        if (now >= ready) {
            charge = 0;
            ready = now + 120;
        }
        if (charge < 2) {
            charge++;
            if (charge == 2) ready = now + 120;
        }
        return charge;
    }

    void armStep(int now) {
        if (!cooling(now)) ready = now + 60;
    }

    boolean armed(int now, Goods weapon) {
        return !cooling(now)
                && now < ready
                && (weapon == Goods.GALE || weapon == Goods.FORGE && charge == 2);
    }

    String hint(int now, Goods weapon) {
        if (cooling(now)) return "还需 " + seconds(now) + " 秒";
        if (weapon == Goods.GALE) return armed(now, weapon) ? "右键后跃" : "命中后 3 秒内右键后跃";
        if (weapon == Goods.FORGE)
            return armed(now, weapon) ? "右键喷焰" : "炉温 " + (now < ready ? charge : 0) + "/2 · 连击守卫蓄热";
        return "右键钩回普通守卫";
    }
}
