package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout;
import cn.contribution.raid.world.RaidLayout.Kind;
import cn.contribution.raid.world.RaidLayout.Site;
import cn.contribution.raid.world.RaidLayout.Theme;

import java.util.List;
import java.util.SplittableRandom;
import java.util.function.Predicate;

/** Shared progress, never client-supplied. Recompute only after a relevant interaction or kill. */
final class RaidObjective {
    private final RaidLayout map;
    private final List<Site> switches, powers;
    private final Site boss, page;
    private List<Site> leads = List.of();
    private String step = "";

    RaidObjective(RaidLayout map) {
        this.map = map;
        switches = matching(s -> s.kind() == Kind.CONTROL);
        powers = matching(s -> s.kind() == Kind.POWER);
        boss = map.sites().get(map.altar(true));
        if (map.theme() == Theme.ARCHIVE) {
            var rooms = matching(s -> s.role() == RaidLayout.CacheRole.COLLECTION);
            if (rooms.size() != 6) throw new IllegalStateException("Missing archive rooms");
            page = rooms.get(new SplittableRandom(map.seed() ^ 0xAA6726L).nextInt(rooms.size()));
        } else page = null;
    }

    private List<Site> matching(Predicate<Site> filter) {
        return map.sites().values().stream().filter(filter).toList();
    }

    static String rule(Theme t) {
        return switch (t) {
            case DEPOT -> "接通东西两座配电室";
            case FROST -> "西岸通电，开启东侧供暖站";
            case FORGE -> "启动两侧冷却泵";
            case GROVE -> "登上两座树桥，接通桥上电源";
            case DUNE -> "接通一侧电源并打开同侧日轮锁";
            case REEF -> "接通一侧电源并启动对侧引潮台";
            case BLOOM -> "点亮任一巡夜灯，击败灯判";
            case ARCHIVE -> "开任一索引台，搜指定藏品桶";
        };
    }

    List<Site> next() {
        return leads;
    }

    String step() {
        return step;
    }

    boolean ready() {
        return leads.isEmpty();
    }

    boolean relevant(Site site) {
        return site == page || site.kind() == Kind.CONTROL || site.kind() == Kind.POWER;
    }

    private void need(List<Site> choices, String description) {
        leads = choices;
        step = description;
    }

    void update(RaidMission mission) {
        int on = mission.power();
        boolean west = mission.controlled(-1), east = mission.controlled(1);
        switch (map.theme()) {
            case DEPOT, GROVE -> {
                if (on != 3) {
                    need(
                            powers.stream().filter(s -> (s.value() & on) == 0).toList(),
                            on == 0 ? rule(map.theme()) : "接通" + RaidMission.need(3 ^ on));
                    return;
                }
            }
            case FROST -> {
                if ((on & 1) == 0 || !east) {
                    var sites =
                            matching(
                                    s ->
                                            s.kind() == Kind.POWER
                                                            && s.value() == 1
                                                            && (on & 1) == 0
                                                    || s.kind() == Kind.CONTROL
                                                            && s.value() > 0
                                                            && !east);
                    need(sites, sites.size() == 1 ? sites.getFirst().name() : rule(map.theme()));
                    return;
                }
            }
            case FORGE -> {
                if (!west || !east) {
                    need(
                            switches.stream().filter(s -> !mission.controlled(s.value())).toList(),
                            !west && !east
                                    ? rule(map.theme())
                                    : "启动" + (west ? "东" : "西") + "侧冷却泵");
                    return;
                }
            }
            case DUNE, REEF -> {
                boolean across = map.theme() == Theme.REEF;
                if (on == 0) {
                    if (!west && !east)
                        need(
                                matching(s -> s.kind() == Kind.POWER || s.kind() == Kind.CONTROL),
                                rule(map.theme()));
                    else if (west && east) need(powers, "接通任意一侧电源");
                    else {
                        int cost = west != across ? 1 : 2;
                        need(
                                powers.stream().filter(s -> s.value() == cost).toList(),
                                "接通" + RaidMission.need(cost));
                    }
                    return;
                }
                var valid =
                        switches.stream()
                                .filter(s -> (on & ((s.value() < 0) != across ? 1 : 2)) != 0)
                                .toList();
                if (valid.stream().noneMatch(s -> mission.controlled(s.value()))) {
                    need(
                            valid,
                            "启动"
                                    + (valid.size() == 2
                                            ? "任一" + map.theme().control()
                                            : valid.getFirst().name()));
                    return;
                }
            }
            case BLOOM -> {
                if (!west && !east) {
                    need(switches, "点亮任意巡夜灯");
                    return;
                }
                if (!mission.bossDown()) {
                    need(List.of(boss), "击败钟楼的灯判");
                    return;
                }
            }
            case ARCHIVE -> {
                if (!west && !east) {
                    need(switches, "启动任意索引台");
                    return;
                }
                if (!mission.opened(page.at())) {
                    need(List.of(page), "星页在" + page.name());
                    return;
                }
            }
        }
        need(List.of(), "已解锁");
    }
}
