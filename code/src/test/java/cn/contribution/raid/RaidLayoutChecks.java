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
    private static final java.util.Map<RaidLayout.Site, java.util.Set<Spot>> stairs =
            new java.util.HashMap<>();

    private static void test(RaidLayout layout, Spot entry) {
        int width = layout.width();
        int[] distances = new int[layout.plane()];
        Arrays.fill(distances, -1);
        int[] queue = new int[distances.length];
        int first = 0, last = 0;
        int origin = layout.offset(entry.x(), 0, entry.z());
        if (layout.material(origin + queue.length) != null
                || layout.material(origin + 2 * queue.length) != null)
            throw new AssertionError("Blocked entry " + layout.theme() + " " + entry);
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
            if (site.raised() && site.surveyCache()) {
                var approaches =
                        stairs.computeIfAbsent(site, s -> RaidClimbs.paths(layout, s).keySet());
                if (approaches.stream()
                        .noneMatch(p -> distances[layout.offset(p.x(), 0, p.z())] >= 0))
                    throw new AssertionError("Unreachable stair " + layout.theme() + " " + site);
            } else if (site.kind() == RaidLayout.Kind.LOFT || site.raised()) {
                if (switch (layout.theme()) {
                    case GROVE, DUNE, REEF, BLOOM, ARCHIVE, FROST, FORGE -> true;
                    default -> false;
                }) {
                    checkClimb(layout, site, distances);
                    routes++;
                    continue;
                }
                int dz = layout.theme().field().landmark().z();
                int x = site.at().x(), s = Integer.signum(site.at().z() - dz);
                if (distances[layout.offset(x, 0, dz + 18 * s)] < 0)
                    throw new AssertionError("Catwalk access");
                for (int z = 17; z >= 7; z--) {
                    int h = Math.min(5, 18 - z);
                    if (layout.material(x, h, dz + z * s) == null
                            || layout.material(x, h + 1, dz + z * s) != null
                            || layout.material(x, h + 2, dz + z * s) != null)
                        throw new AssertionError("Catwalk step " + z);
                }
                if (!"barrel".equals(layout.material(x, 6, dz + 6 * s)))
                    throw new AssertionError("Loft loot");
            } else if (site.kind() == RaidLayout.Kind.EXIT) {
                if (distances[at] < 0) throw new AssertionError("Exit " + site);
                if (site.value() == 0) worst = Math.max(worst, distances[at]);
            } else {
                boolean touch = false;
                for (int s : steps) if (distances[at + s] >= 0) touch = true;
                if (!touch || layout.material(at + queue.length) == null)
                    throw new AssertionError(
                            "Site " + layout.theme() + " " + site + " seed=" + layout.seed());
            }
            routes++;
        }
        for (var p : layout.posts())
            if (distances[layout.offset(p.x(), 0, p.z())] < 0)
                throw new AssertionError(
                        "Guard " + layout.theme() + " " + p + " seed=" + layout.seed());
    }

    private static void checkClimb(RaidLayout map, RaidLayout.Site site, int[] ground) {
        var t = map.theme();
        boolean across =
                t == RaidLayout.Theme.GROVE
                        || t == RaidLayout.Theme.DUNE
                        || t == RaidLayout.Theme.FROST
                        || t == RaidLayout.Theme.FORGE;
        int radius =
                switch (t) {
                    case GROVE -> 32;
                    case DUNE -> 19;
                    case REEF -> 17;
                    case BLOOM -> 30;
                    case ARCHIVE -> 23;
                    case FROST -> 17;
                    case FORGE -> 30;
                    default -> throw new AssertionError();
                };
        int x = site.at().x(), z = site.at().z();
        if (!(site.kind() == RaidLayout.Kind.POWER ? "lodestone" : "barrel")
                .equals(map.material(x, 6, z))) throw new AssertionError("missing upper cache");
        var anchor = t.field().landmark();
        int origin = across ? anchor.x() + (t == RaidLayout.Theme.FROST ? 6 : 0) : anchor.z();
        if (site.raised()) {
            if (t != RaidLayout.Theme.GROVE) throw new AssertionError("Unknown climb");
            origin = x;
            radius = 14;
        }
        int target = (across ? x : z) - origin;
        int step = target == 0 ? 1 : Integer.signum(target);
        for (int k = radius + 1; k > Math.abs(target); k--) {
            int dx = across ? origin + k * step : x, dz = across ? z : origin + k * step;
            int h = Math.min(5, radius + 1 - k);
            if (h == 0 && ground[map.offset(dx, 0, dz)] < 0
                    || map.material(dx, h, dz) == null
                    || map.material(dx, h + 1, dz) != null
                    || map.material(dx, h + 2, dz) != null
                    || map.material(dx, h + 3, dz) != null)
                throw new AssertionError(
                        "Climb " + t + " seed " + map.seed() + " " + dx + "/" + h + "/" + dz);
        }
    }

    private static void validate(RaidLayout layout) {
        for (int i = 0; i < layout.volume(); i++) {
            String id = layout.material(i);
            if (i < layout.plane() && id == null) throw new AssertionError("Hole");
            if (id != null && ids.add(id)) RaidGround.resolve(id);
        }
    }

    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var hub = RaidLayout.lobby();
        validate(hub);
        cn.contribution.raid.world.RaidPrintChecks.verify(hub);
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
        for (var threat : RaidThreat.values()) {
            for (String gear : java.util.List.of(RaidArt.face(threat)))
                BuiltInRegistries.ITEM
                        .getOptional(Identifier.withDefaultNamespace(gear))
                        .orElseThrow(() -> new AssertionError(gear));
        }
        var variants = new HashSet<Object>();
        for (var theme : RaidLayout.Theme.values()) {
            var starts = new HashSet<Spot>();
            var walkable = new HashSet<Integer>();
            for (int i = 0; i < 64; i++) {
                var layout = RaidLayout.create(theme, i * 5923031L);
                if (i < 4) cn.contribution.raid.world.RaidPrintChecks.verify(layout);
                if (layout.width() < 256
                        || layout.depth() < 256
                        || layout.width() > 512
                        || layout.depth() > 512
                        || (layout.width() + 1) != theme.field().chunksX() * 16
                        || layout.depth() + 1 != theme.field().chunksZ() * 16)
                    throw new AssertionError("Bounds " + theme);
                variants.add(layout.zones());
                int shape = 1;
                for (int k = layout.plane(); k < layout.plane() * 3; k++)
                    shape = shape * 31 + (layout.material(k) == null ? 1 : 0);
                walkable.add(shape);
                starts.add(layout.entries(false).getFirst());
                if (layout.material(layout.boss().x(), 1, layout.boss().z()) != null
                        || layout.material(layout.boss().x(), 2, layout.boss().z()) != null)
                    throw new AssertionError("Boss spawn");
                for (var s : layout.sites().values()) {
                    if (s.kind() == RaidLayout.Kind.EXIT)
                        for (int x = -1; x <= 1; x++)
                            for (int z = -1; z <= 1; z++)
                                if (!"emerald_block"
                                                .equals(
                                                        layout.material(
                                                                s.at().x() + x, 0, s.at().z() + z))
                                        || layout.material(s.at().x() + x, 1, s.at().z() + z)
                                                != null
                                        || layout.material(s.at().x() + x, 2, s.at().z() + z)
                                                != null)
                                    throw new AssertionError("Gate obstruction " + theme);
                }
                if (layout.sites().size() != 116
                        || layout.pads().size() != 20
                        || layout.posts().size() != 12
                        || layout.outposts().size() != 12)
                    throw new AssertionError("Count " + layout.sites().size());
                stairs.clear();
                RaidStructureChecks.verify(layout);
                RaidClimbs.districts(layout);
                validate(layout);
                for (var p : layout.entries(true)) test(layout, p);
                for (var p : layout.entries(false)) test(layout, p);
            }
            System.out.println("Raid paths " + theme + " collision masks=" + walkable.size());
            if (starts.size() != 6) throw new AssertionError("Missing approach " + theme);
            if (walkable.size() < 16) throw new AssertionError("Repetitive routes " + theme);
        }
        cn.contribution.raid.world.RaidPrintChecks.report();
        RaidStructureChecks.report();
        if (variants.size() < 45 || worst > 540)
            throw new AssertionError(variants.size() + " / " + worst);
        System.out.println(
                "Raid layout: 512 maps, "
                        + variants.size()
                        + " floor plans, "
                        + ids.size()
                        + " block types, "
                        + routes
                        + " routes, longest free exit: "
                        + worst);
    }
}
