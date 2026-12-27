package cn.contribution.raid;

import cn.contribution.raid.world.RaidGround;
import cn.contribution.raid.world.RaidLayout;
import cn.contribution.raid.world.RaidLayout.Spot;

import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

public final class RaidLayoutChecks {
    private static final Set<String> ids = new HashSet<>();
    private static int routes, worst;

    private static void test(RaidLayout layout, Spot entry) {
        int r = layout.radius(), width = layout.width();
        int[] distances = new int[width * width];
        Arrays.fill(distances, -1);
        int[] queue = new int[distances.length];
        int first = 0, last = 0;
        int origin = layout.offset(entry.x(), 0, entry.z());
        if (layout.material(origin + queue.length) != null
                || layout.material(origin + 2 * queue.length) != null)
            throw new AssertionError("Blocked entry " + entry);
        distances[origin] = 0;
        queue[last++] = origin;
        int[] steps = {-1, 1, -width, width};
        while (first < last) {
            int u = queue[first++];
            for (int step : steps) {
                int v = u + step;
                if (distances[v] < 0
                        && layout.material(v + queue.length) == null
                        && layout.material(v + 2 * queue.length) == null) {
                    distances[v] = distances[u] + 1;
                    queue[last++] = v;
                }
            }
        }
        for (var site : layout.sites().values()) {
            int at = layout.offset(site.at().x(), 0, site.at().z());
            if (site.kind() == RaidLayout.Kind.LOFT) {
                int x = site.at().x(), s = Integer.signum(site.at().z());
                if (distances[layout.offset(x, 0, 18 * s)] < 0)
                    throw new AssertionError("Catwalk access");
                for (int z = 17; z >= 7; z--) {
                    int h = Math.min(5, 18 - z);
                    if (layout.material(x, h, z * s) == null
                            || layout.material(x, h + 1, z * s) != null
                            || layout.material(x, h + 2, z * s) != null)
                        throw new AssertionError("Catwalk step " + z);
                }
                if (!"barrel".equals(layout.material(x, 6, 6 * s)))
                    throw new AssertionError("Loft loot");
            } else if (site.kind() == RaidLayout.Kind.EXIT) {
                if (distances[at] < 0) throw new AssertionError("Exit " + site);
                if (site.value() == 0) worst = Math.max(worst, distances[at]);
            } else {
                boolean touch = false;
                for (int s : steps) if (distances[at + s] >= 0) touch = true;
                if (!touch || layout.material(at + queue.length) == null)
                    throw new AssertionError("Site " + site + " seed=" + layout.seed());
            }
            routes++;
        }
        for (var p : layout.posts())
            if (distances[layout.offset(p.x(), 0, p.z())] < 0)
                throw new AssertionError("Guard " + p + " seed=" + layout.seed());
    }

    private static void validate(RaidLayout layout) {
        for (int i = 0; i < layout.volume(); i++) {
            String id = layout.material(i);
            if (i < layout.width() * layout.width() && id == null) throw new AssertionError("Hole");
            if (id != null && ids.add(id)) RaidGround.resolve(id);
        }
    }

    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var hub = RaidLayout.lobby();
        validate(hub);
        for (var arrival : RaidLayout.ARRIVALS) {
            test(hub, arrival);
            for (var other : RaidLayout.ARRIVALS)
                if (arrival != other && arrival.distance(other.x(), other.z()) < 2)
                    throw new AssertionError("Overlapping lobby entries");
        }
        for (var route : RaidRoute.values())
            BuiltInRegistries.ITEM
                    .getOptional(Identifier.withDefaultNamespace(route.icon))
                    .orElseThrow();
        for (var g : Goods.values())
            BuiltInRegistries.ITEM
                    .getOptional(Identifier.withDefaultNamespace(g.icon))
                    .orElseThrow(() -> new AssertionError(g.icon));
        var variants = new HashSet<Object>();
        for (var theme : RaidLayout.Theme.values())
            for (int i = 0; i < 64; i++) {
                var layout = RaidLayout.create(theme, i * 5923031L);
                variants.add(layout.zones());
                if (layout.sites().size() != 62 || layout.posts().size() != 12)
                    throw new AssertionError("Count " + layout.sites().size());
                validate(layout);
                for (var p : RaidLayout.ENTRIES) test(layout, p);
                for (var p : RaidLayout.COOPERATIVE) test(layout, p);
            }
        if (variants.size() < 45 || worst > 165)
            throw new AssertionError(variants.size() + " / " + worst);
        System.out.println(
                "Raid layout: 192 maps, "
                        + variants.size()
                        + " floor plans, "
                        + ids.size()
                        + " block types, "
                        + routes
                        + " routes, longest free exit: "
                        + worst);
    }
}
