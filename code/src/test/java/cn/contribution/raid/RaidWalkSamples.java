package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout;
import cn.contribution.raid.world.RaidLayout.Kind;
import cn.contribution.raid.world.RaidLayout.Site;
import cn.contribution.raid.world.RaidLayout.Spot;
import cn.contribution.raid.world.RaidLayout.Theme;

import com.google.gson.Gson;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;

/**
 * Replay the actual solo suggestions. Horizontal cardinal paths only, with explicit up/down ramps
 * for canopy power platforms and surveyed upper floors. Do not price combat, open shutters or
 * shortcut across roofs.
 */
public final class RaidWalkSamples {
    private record Pin(int x, int z, String name, String kind, int value) {}

    private record Leg(String goal, List<Spot> path, int steps) {}

    private record Tour(String name, List<Leg> legs, int steps) {}

    private record Fold(Spot from, Spot to) {}

    private record Scene(
            String key,
            String title,
            String rule,
            String advice,
            long seed,
            List<Spot> drops,
            List<RaidLayout.Sector> outposts,
            List<RaidLayout.Link> streets,
            List<Fold> folds,
            List<Spot> upper,
            int width,
            int height,
            String walls,
            String bridges,
            List<Pin> landmarks,
            List<Spot> loot,
            List<Tour> tours) {}

    private final RaidLayout map;
    private final RaidRoute.Targets targets;
    private final BitSet blocked, bridges = new BitSet();
    private final int[] previous, queue, offsets;

    private RaidWalkSamples(RaidLayout map) {
        this.map = map;
        targets = new RaidRoute.Targets(map);
        blocked = new BitSet(map.plane());
        previous = new int[map.plane()];
        queue = new int[map.plane()];
        offsets = new int[] {-map.width(), 1, map.width(), -1};
        for (int i = 0; i < map.plane(); i++) {
            if (map.material(i + map.plane()) != null || map.material(i + 2 * map.plane()) != null)
                blocked.set(i);
            if (map.material(i + map.plane() * 5) != null
                    && map.material(i + map.plane() * 6) == null
                    && map.material(i + map.plane() * 7) == null) bridges.set(i);
        }
    }

    private Spot point(int n) {
        return new Spot(n % map.width() - map.radiusX(), n / map.width() - map.radiusZ());
    }

    private int cell(Spot p) {
        return map.offset(p.x(), 0, p.z());
    }

    private Leg leg(Spot from, Site to) {
        int origin = cell(from);
        boolean raised = to.raised();
        boolean fight = to.kind() == Kind.TROPHY;
        int end = cell(fight ? map.boss() : to.at());
        var goals = new BitSet(map.plane());
        var stairs =
                raised && to.surveyCache()
                        ? RaidClimbs.paths(map, to)
                        : java.util.Map.<Spot, List<Spot>>of();
        if (!stairs.isEmpty()) {
            for (var p : stairs.keySet()) goals.set(cell(p));
        } else if (raised) {
            if (map.theme() != Theme.GROVE || to.kind() != Kind.POWER) throw new AssertionError(to);
            for (int d : offsets) goals.set(end + 15 * d);
        } else if (fight || to.kind() == Kind.EXIT) goals.set(end);
        else for (int d : offsets) goals.set(end + d);
        Arrays.fill(previous, -1);
        previous[origin] = origin;
        queue[0] = origin;
        int length = 1;
        for (int i = 0; i < length; i++) {
            int pos = queue[i];
            if (goals.get(pos)) {
                var path = new ArrayList<Spot>();
                for (int cursor = pos; cursor != origin; cursor = previous[cursor])
                    path.add(point(cursor));
                path.add(from);
                Collections.reverse(path);
                if (!stairs.isEmpty()) {
                    var ramp = stairs.get(point(pos));
                    for (int n = 1; n < ramp.size(); n++) path.add(ramp.get(n));
                    for (int n = ramp.size() - 2; n >= 0; n--) path.add(ramp.get(n));
                } else if (raised) {
                    // The high platform has four guaranteed approaches. Return down the same stair.
                    int stride = (end - pos) / 15;
                    for (int n = 1; n < 15; n++) path.add(point(pos + n * stride));
                    for (int n = 13; n >= 0; n--) path.add(point(pos + n * stride));
                }
                var turns = new ArrayList<Spot>();
                for (int j = 0; j < path.size(); j++)
                    if (j == 0
                            || j + 1 == path.size()
                            || cell(path.get(j - 1)) + cell(path.get(j + 1))
                                    != 2 * cell(path.get(j))) turns.add(path.get(j));
                return new Leg(
                        fight
                                ? "击败" + RaidCast.draw(map.theme(), map.seed()).boss().title
                                : to.name(),
                        turns,
                        path.size() - 1);
            }
            for (int offset : offsets) {
                int next = pos + offset;
                if (previous[next] != -1 || blocked.get(next)) continue;
                previous[next] = pos;
                queue[length++] = next;
            }
        }
        throw new AssertionError(map.theme() + " " + map.seed() + " " + from + " -> " + to);
    }

    private Tour tour(RaidRoute route) {
        var player = new RaidMission.Pack(RaidAccount.Kit.FREE);
        var mission = new RaidMission(map);
        Spot start = map.entries(false).getFirst();
        var legs = new ArrayList<Leg>();
        int steps = 0;
        for (int i = 0; i < 6; i++) {
            Site next = route.next(targets, mission, player, 0, start.x(), start.z());
            var leg = leg(start, next);
            legs.add(leg);
            steps += leg.steps;
            if (next.kind() == Kind.EXIT) {
                if (!mission.enabled(next)
                        || route == RaidRoute.CORE && !player.core()
                        || route == RaidRoute.SURVEY && player.surveyed() != 2)
                    throw new AssertionError("Unfinished tour " + route);
                return new Tour(route.title, legs, steps);
            }
            if (next.kind() == Kind.TROPHY) {
                if (!mission.defeated(mission.cast.boss())) throw new AssertionError("Boss");
            } else if (!RaidTestLoot.pick(mission, player, next).changed())
                throw new AssertionError(next);
            start = leg.path.getLast();
        }
        throw new AssertionError("Loop " + map.theme() + " " + route);
    }

    private Scene scene(List<Tour> tours) {
        var pins = new ArrayList<Pin>();
        var barrels = new ArrayList<Spot>();
        Spot entry = map.entries(false).getFirst();
        pins.add(new Pin(entry.x(), entry.z(), "出发", "START", 0));
        for (var site : map.sites().values()) {
            var at = site.at();
            switch (site.kind()) {
                case CACHE, LOFT -> barrels.add(at);
                case POWER, EXIT, CONTROL, CORE ->
                        pins.add(
                                new Pin(
                                        at.x(),
                                        at.z(),
                                        site.name(),
                                        site.kind().name(),
                                        site.value()));
                default -> {}
            }
        }
        return new Scene(
                map.theme().name(),
                map.theme().title,
                RaidObjective.rule(map.theme()),
                map.theme().field().advice(),
                map.seed(),
                map.entries(true),
                map.outposts(),
                map.streets(),
                map.folds().entrySet().stream()
                        .filter(e -> e.getKey().z() < 0)
                        .map(e -> new Fold(e.getKey(), e.getValue()))
                        .toList(),
                map.sites().values().stream()
                        .filter(s -> s.raised() && s.surveyCache())
                        .map(Site::at)
                        .toList(),
                map.width(),
                map.depth(),
                Base64.getEncoder().encodeToString(blocked.toByteArray()),
                Base64.getEncoder().encodeToString(bridges.toByteArray()),
                pins,
                barrels,
                tours);
    }

    public static void main(String[] args) throws IOException {
        Path out = Path.of(args[0]);
        Files.createDirectories(out);
        var scenes = new ArrayList<Scene>();
        StringBuilder table = new StringBuilder("theme,seed,exit,patrol,power,core,survey\n");
        for (var theme : Theme.values()) {
            for (int i = 0; i < 64; i++) {
                long seed = 5923031L * i;
                var sample = new RaidWalkSamples(RaidLayout.create(theme, seed));
                table.append(theme).append(',').append(seed);
                var tours = new ArrayList<Tour>();
                for (var r : RaidRoute.values()) {
                    var tour = sample.tour(r);
                    tours.add(tour);
                    table.append(',').append(tour.steps);
                }
                table.append('\n');
                if (i == 1) scenes.add(sample.scene(tours));
            }
        }
        Files.writeString(out.resolve("walks.csv"), table);
        Files.writeString(out.resolve("atlas.json"), new Gson().toJson(scenes));
        System.out.println(
                "Walk samples: "
                        + scenes.size()
                        + " maps, 64 seeds, five complete itineraries per seed");
    }
}
