package cn.contribution.raid;

import cn.contribution.telemetry.Telemetry;

import java.util.UUID;

/** Three fixed tallies per runner when local diagnostics are on. No per-tick event emission. */
final class RaidEncounters {
    private static final class Tally {
        boolean near;
        int targets, exposed, counters;
    }

    private final Tally boss = new Tally(), west = new Tally(), east = new Tally();
    private final RaidCast cast;

    RaidEncounters(RaidCast cast) {
        this.cast = cast;
    }

    private Tally forEnemy(RaidThreat foe) {
        if (foe == cast.boss()) return boss;
        if (foe == cast.west()) return west;
        if (foe == cast.east()) return east;
        throw new IllegalArgumentException("Foreign raid encounter");
    }

    void approach(RaidThreat foe) {
        forEnemy(foe).near = true;
    }

    void target(RaidThreat foe) {
        forEnemy(foe).targets++;
    }

    void expose(RaidThreat foe) {
        // Record an unprotected attack attempt before damage can synchronously end the run.
        // Hurt immunity and armor may still change the actual health loss.
        forEnemy(foe).exposed++;
    }

    void counter(RaidThreat foe) {
        forEnemy(foe).counters++;
    }

    private record Contact(
            String key, boolean near, int targets, int exposed, int counters, boolean down) {
        Contact(RaidThreat foe, Tally tally, RaidMission mission) {
            this(
                    foe.key(),
                    tally.near,
                    tally.targets,
                    tally.exposed,
                    tally.counters,
                    mission.down(foe));
        }
    }

    Snapshot freeze(RaidMission mission) {
        return new Snapshot(
                new Contact(cast.boss(), boss, mission),
                new Contact(cast.west(), west, mission),
                new Contact(cast.east(), east, mission));
    }

    /** An immutable personal exit snapshot. No world, player, position, seed or run identifier. */
    record Snapshot(Contact boss, Contact west, Contact east) {
        void settled(
                UUID player, String theme, int party, boolean contested, RaidRun.Outcome outcome) {
            if (outcome == RaidRun.Outcome.INTERRUPTED) return;
            // raid_result already uses all 24 event fields. Keep it backward compatible.
            Telemetry.committed(
                    "raid_encounter",
                    player,
                    "theme",
                    theme,
                    "party",
                    party,
                    "contested",
                    contested,
                    "outcome",
                    outcome.name(),
                    "boss",
                    boss.key(),
                    "boss_near",
                    boss.near(),
                    "boss_targets",
                    boss.targets(),
                    "boss_exposed",
                    boss.exposed(),
                    "boss_counters",
                    boss.counters(),
                    "boss_down",
                    boss.down(),
                    "west",
                    west.key(),
                    "west_near",
                    west.near(),
                    "west_targets",
                    west.targets(),
                    "west_exposed",
                    west.exposed(),
                    "west_counters",
                    west.counters(),
                    "west_down",
                    west.down(),
                    "east",
                    east.key(),
                    "east_near",
                    east.near(),
                    "east_targets",
                    east.targets(),
                    "east_exposed",
                    east.exposed(),
                    "east_counters",
                    east.counters(),
                    "east_down",
                    east.down());
        }
    }
}
