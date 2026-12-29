package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout.Kind;
import cn.contribution.raid.world.RaidLayout.Site;

import java.util.Arrays;
import java.util.List;
import java.util.SplittableRandom;

/**
 * One server-owned manifest per visited container. Slot numbers below 27 are the barrel. The rest
 * are the player's main inventory except the issued arrows and hotbar.
 */
final class RaidCache {
    static final int SLOTS = 27;
    static final int PRIMARY = 10;
    private static final int[] SEARCH = {PRIMARY, 12, 14, 16};
    private static final List<Goods> TOOLS =
            Arrays.stream(Goods.values()).filter(g -> g.type == Goods.Type.TOOL).toList();
    private static final List<Goods> EQUIPMENT =
            Arrays.stream(Goods.values())
                    .filter(g -> g.type == Goods.Type.ARMOR || g.type == Goods.Type.WEAPON)
                    .toList();

    final Site site;
    private final Goods[] contents = new Goods[SLOTS];
    private int primary = PRIMARY;
    private int waiting, discovered;
    private final int firstOpen;

    RaidCache(Site site, Goods first, long seed, int tick) {
        this(site, first, seed, tick, true);
    }

    RaidCache(Site site, Goods first, long seed, int tick, boolean intact) {
        this.site = site;
        firstOpen = tick;
        contents[PRIMARY] = first;
        if (site.kind() == Kind.CACHE || site.kind() == Kind.LOFT) {
            var spot = site.at();
            var random =
                    new SplittableRandom(
                            seed
                                    ^ ((long) spot.x() << 32)
                                    ^ Integer.toUnsignedLong(spot.z())
                                    ^ 0x67FE93A12CL);
            int tier = site.value();
            // A free choice between parts and supplies. The original item never rerolls.
            contents[12] =
                    random.nextInt(100) < 12 + tier * 18
                            ? sideTool(random, first)
                            : different(random, 0);
            if (tier >= 1 || random.nextInt(5) == 0)
                contents[14] = different(random, tier == 2 ? 1 : 0);
            if (tier == 2 && random.nextInt(6) == 0)
                contents[16] = EQUIPMENT.get(random.nextInt(EQUIPMENT.size()));
        }
        if (site.kind() == Kind.SEAM && intact) {
            // The mineral and a side find share the same finite inventory.
            var random =
                    new SplittableRandom(
                            seed + 0x1B95F0AL + ((long) site.at().x() << 32) + site.at().z());
            contents[12] = random.nextInt(4) == 0 ? sideTool(random, first) : different(random, 0);
        }
        for (int slot : SEARCH) if (contents[slot] != null) waiting++;
    }

    static int estimate(Site site, Goods first, long seed) {
        // A disposable projection, never registered in the world's visited inventories.
        var preview = new RaidCache(site, first, seed, 0);
        int sale = 0;
        for (int slot : SEARCH)
            if (preview.contents[slot] != null) sale += preview.contents[slot].sale;
        return sale;
    }

    private static Goods sideTool(SplittableRandom random, Goods first) {
        int skip = TOOLS.indexOf(first);
        int index = random.nextInt(TOOLS.size() - (skip < 0 ? 0 : 1));
        return TOOLS.get(skip >= 0 && index >= skip ? index + 1 : index);
    }

    private Goods different(SplittableRandom random, int tier) {
        // The first find keeps the published table. Side finds are distinct choices.
        for (int i = 0; i < 8; i++) {
            var g = RaidMission.loot(random.nextLong(), site.at(), tier);
            if (g != contents[PRIMARY] && g != contents[12]) return g;
        }
        return RaidMission.distinctPart(tier, contents[PRIMARY], contents[12]);
    }

    static boolean searchable(Site site) {
        return switch (site.kind()) {
            case CACHE, LOFT, TROPHY, CORE, SEAM -> true;
            default -> false;
        };
    }

    /** Reveal immediately, then at 0.65s intervals. No work until someone actually visits. */
    int reveal(int tick) {
        if (discovered >= waiting || tick - firstOpen < discovered * 13) return -1;
        return SEARCH[discovered++];
    }

    boolean pending() {
        return discovered < waiting;
    }

    int primary() {
        return primary;
    }

    boolean valid(int index) {
        if (index < 0 || index >= SLOTS + RaidMission.Pack.SLOTS) return false;
        for (int i = discovered; i < waiting; i++) if (SEARCH[i] == index) return false;
        return true;
    }

    Goods stored(int slot) {
        return contents[slot];
    }

    Goods item(RaidMission.Pack bag, int index) {
        return index < SLOTS ? contents[index] : bag.item(index - SLOTS);
    }

    int destination(RaidMission.Pack bag, int from) {
        if (!valid(from) || item(bag, from) == null) return -1;
        if (from < SLOTS && bag.full()) return -1;
        int lower = from < SLOTS ? SLOTS : 0;
        int upper = lower == 0 ? SLOTS : SLOTS + RaidMission.Pack.SLOTS;
        for (int k = lower; k < upper; k++) if (valid(k) && item(bag, k) == null) return k;
        return -1;
    }

    private void put(RaidMission.Pack bag, int index, Goods item) {
        if (index < SLOTS) contents[index] = item;
        else bag.set(index - SLOTS, item);
    }

    boolean exchange(RaidMission.Pack bag, int from, int to) {
        if (from == to || !valid(from) || !valid(to)) return false;
        var source = item(bag, from);
        var target = item(bag, to);
        if (source == null || (from < SLOTS && to >= SLOTS && target == null && bag.full()))
            return false;
        if (primary == from) primary = to < SLOTS ? to : -1;
        else if (primary == to) primary = from < SLOTS ? from : -1;
        put(bag, from, target);
        put(bag, to, source);
        return true;
    }
}
