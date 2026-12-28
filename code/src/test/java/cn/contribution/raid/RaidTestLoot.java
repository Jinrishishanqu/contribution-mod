package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout.Site;

/** Simulates actually transferring the original item. Opening a barrel alone is worth nothing. */
final class RaidTestLoot {
    private RaidTestLoot() {}

    static RaidMission.Find pick(RaidMission mission, RaidMission.Pack pack, Site site) {
        if (!RaidCache.searchable(site)) return mission.interact(pack, site);
        RaidCache barrel = mission.search(site, 0);
        if (barrel == null) return new RaidMission.Find(false, mission.lockReason(site));
        int source = barrel.primary();
        while (barrel.reveal(1000) >= 0) {}
        return mission.transfer(pack, barrel, source, barrel.destination(pack, source));
    }
}
