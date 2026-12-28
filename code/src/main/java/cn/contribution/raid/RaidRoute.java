package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout;
import cn.contribution.raid.world.RaidLayout.Kind;
import cn.contribution.raid.world.RaidLayout.Site;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Personal directions only. An optional route never gates an exit, reserves loot or pays a reward.
 */
enum RaidRoute {
    EXIT("最近出口", "emerald_block", "直达可用绿垫", "默认 · 自由探索，随时撤离"),
    PATROL("外围巡检", "barrel", "搜一件物资后撤离", "优先找外围箱，合作时尽量分开指引"),
    POWER("接通一侧", "lodestone", "配电一次后撤离", "新开出口可用，注意增援"),
    CORE("停机取证", "crying_obsidian", "按本图条件解锁核心", "按指引完成机关或战斗后取证"),
    SURVEY("聚落寻珍", "spyglass", "从两处聚落各取藏匣主格", "拿走标注「聚落原件」的物品。周边有矿藏和铜座");

    static final int SURVEY_GOAL = 2;
    final String title, icon, objective, hint;

    RaidRoute(String title, String icon, String objective, String hint) {
        this.title = title;
        this.icon = icon;
        this.objective = objective;
        this.hint = hint;
    }

    record Targets(
            List<Site> exits,
            List<Site> patrol,
            List<Site> outdoor,
            List<Site> ordinary,
            List<Site> survey,
            List<Site> power,
            List<Site> core) {
        Targets(RaidLayout map) {
            this(
                    map.sites().values().stream().filter(s -> s.kind() == Kind.EXIT).toList(),
                    map.sites().values().stream().filter(Site::patrolCache).toList(),
                    map.sites().values().stream().filter(Site::outdoorCache).toList(),
                    map.sites().values().stream()
                            .filter(s -> s.kind() == Kind.CACHE && s.value() == 0)
                            .toList(),
                    map.sites().values().stream().filter(Site::surveyCache).toList(),
                    map.sites().values().stream().filter(s -> s.kind() == Kind.POWER).toList(),
                    map.sites().values().stream().filter(s -> s.kind() == Kind.CORE).toList());
        }
    }

    Site next(
            Targets targets,
            RaidMission mission,
            RaidMission.Pack pack,
            int elapsed,
            double x,
            double z) {
        if (this != EXIT && !pack.full() && !mission.retreat(elapsed, x, z)) {
            var candidates =
                    switch (this) {
                        case PATROL -> pack.size() == 0 ? targets.patrol : List.<Site>of();
                        case SURVEY ->
                                pack.surveyed() < SURVEY_GOAL ? targets.survey : List.<Site>of();
                        case POWER -> mission.power() == 0 ? targets.power : List.<Site>of();
                        case CORE -> mission.coreReady() ? targets.core : mission.leads();
                        case EXIT -> List.<Site>of();
                    };
            Site next = closest(candidates, mission, x, z);
            if (next == null && this == PATROL && pack.size() == 0) {
                next = closest(targets.outdoor(), mission, x, z);
                if (next == null) next = closest(targets.ordinary(), mission, x, z);
            }
            if (next != null) return next;
        }
        var gate = closest(targets.exits, mission, x, z);
        if (gate == null) throw new IllegalStateException("No available exit");
        return gate;
    }

    /** Suggestions are local to one co-op team and never reserve a container or reveal a rival. */
    static final class Guidance {
        private final Map<RaidMission.Pack, Site> assigned;

        Guidance(boolean cooperate) {
            assigned = cooperate ? new IdentityHashMap<>(6) : null;
        }

        void release(RaidMission.Pack pack) {
            if (assigned != null) assigned.remove(pack);
        }

        Site next(
                RaidRoute route,
                Targets targets,
                RaidMission mission,
                RaidMission.Pack pack,
                int elapsed,
                double x,
                double z) {
            if (assigned != null) {
                boolean scouting = route == SURVEY && pack.surveyed() < SURVEY_GOAL && !pack.full();
                if ((route == PATROL && pack.size() == 0 || scouting)
                        && !mission.retreat(elapsed, x, z)) {
                    Site previous = assigned.get(pack);
                    if (previous != null
                            && previous.surveyCache() == scouting
                            && !mission.opened(previous.at())) return previous;
                    release(pack);
                    // Each landing has a pair of nearby bins. Rank the remaining ordinary
                    // caches together so the third player can take a local outpost instead of
                    // crossing the map to somebody else's landing.
                    Site site =
                            closest(
                                    scouting ? targets.survey() : targets.ordinary(),
                                    mission,
                                    x,
                                    z,
                                    assigned);
                    if (site != null) {
                        assigned.put(pack, site);
                        return site;
                    }
                } else {
                    release(pack);
                }
            }
            return route.next(targets, mission, pack, elapsed, x, z);
        }
    }

    private static Site closest(List<Site> sites, RaidMission mission, double x, double z) {
        return closest(sites, mission, x, z, null);
    }

    private static Site closest(
            List<Site> sites,
            RaidMission mission,
            double x,
            double z,
            Map<RaidMission.Pack, Site> assigned) {
        Site selected = null;
        double best = Double.POSITIVE_INFINITY;
        for (var site : sites) {
            if (site.kind() == Kind.EXIT ? !mission.enabled(site) : mission.opened(site.at()))
                continue;
            if (assigned != null && assigned.containsValue(site)) continue;
            double dx = x - site.at().x(), dz = z - site.at().z();
            double distance =
                    site.kind() == Kind.EXIT ? mission.walking(site, x, z) : dx * dx + dz * dz;
            if (distance < best) {
                best = distance;
                selected = site;
            }
        }
        return selected;
    }
}
