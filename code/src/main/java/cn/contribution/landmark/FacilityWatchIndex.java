package cn.contribution.landmark;

import cn.contribution.landmark.FacilityWatchStore.Region;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Built on the database worker, then published as a single snapshot. Position arrays belong
 * exclusively to this snapshot; capture code reads them without copying or modifying them.
 */
final class FacilityWatchIndex {
    static final FacilityWatchIndex EMPTY = new FacilityWatchIndex(List.of());
    final List<Region> regions;
    private final Map<Identifier, Long2ObjectOpenHashMap<Region[]>> dimensions = new HashMap<>();
    private final long[] filter;

    FacilityWatchIndex(List<Region> regions) {
        this.regions = List.copyOf(regions);
        filter = regions.isEmpty() ? null : new long[4096];
        var groups = new HashMap<Identifier, List<Region>>();
        for (Region r : regions)
            groups.computeIfAbsent(
                            Identifier.parse(r.box().min().dimension()), key -> new ArrayList<>())
                    .add(r);
        groups.forEach((dimension, group) -> dimensions.put(dimension, build(group)));
    }

    // One pass per covered cell. Only overlapping cells need a growable list. Repeatedly
    // copying the previous array on each hit makes densely shared controls quadratic.
    private Long2ObjectOpenHashMap<Region[]> build(List<Region> group) {
        // The first box is a lower bound on distinct positions, even for perfect overlap.
        var cells = new Long2ObjectOpenHashMap<Region[]>(group.getFirst().box().volume());
        Long2ObjectOpenHashMap<List<Region>> overlap = null;
        for (Region r : group) {
            var lo = r.box().min();
            var hi = r.box().max();
            Region[] one = {r};
            for (int x = lo.x(); x <= hi.x(); x++)
                for (int y = lo.y(); y <= hi.y(); y++)
                    for (int z = lo.z(); z <= hi.z(); z++) {
                        long key = BlockPos.asLong(x, y, z);
                        int h = hash(key);
                        filter[h >>> 6] |= 1L << h;
                        var first = cells.putIfAbsent(key, one);
                        if (first == null) continue;
                        if (overlap == null) overlap = new Long2ObjectOpenHashMap<>();
                        var list = overlap.get(key);
                        if (list == null) {
                            list = new ArrayList<>(2);
                            list.add(first[0]);
                            overlap.put(key, list);
                        }
                        list.add(r);
                    }
        }
        if (overlap == null) return cells;
        for (var entry : overlap.long2ObjectEntrySet())
            cells.put(entry.getLongKey(), entry.getValue().toArray(Region[]::new));
        return cells;
    }

    // The 32 KiB rejection filter can admit false positives. Always check the dimension
    // and full packed position before recording any event.
    private static int hash(long key) {
        return (int) ((key * 0x9E3779B97F4A7C15L) >>> 46);
    }

    boolean candidate(long key) {
        int h = hash(key);
        return filter != null && (filter[h >>> 6] & (1L << h)) != 0;
    }

    Region[] at(Identifier dimension, long pos) {
        var map = dimensions.get(dimension);
        return map == null ? null : map.get(pos);
    }
}
