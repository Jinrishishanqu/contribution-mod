package cn.contribution.raid;

import cn.contribution.raid.RaidAccount.Kit;
import cn.contribution.raid.RaidRun.Outcome;
import cn.contribution.raid.RaidRun.Report;
import cn.contribution.telemetry.Telemetry;

import java.util.UUID;

/** A bounded snapshot for the same transaction as the receipt. Never retain a player or world. */
record RaidObservation(
        String guide, int ticks, int kills, int stations, boolean core, int carried, int value) {
    static final RaidObservation UNAVAILABLE = new RaidObservation("UNKNOWN", 0, 0, 0, false, 0, 0);

    static RaidObservation capture(RaidRoute initial, int elapsed, RaidMission.Pack bag) {
        if (initial == null || !Telemetry.enabled()) return UNAVAILABLE;
        return new RaidObservation(
                initial.name(),
                elapsed,
                bag.kills(),
                bag.stations(),
                bag.core(),
                bag.size(),
                bag.value());
    }

    void settled(
            UUID player,
            String theme,
            int party,
            boolean contested,
            Kit kit,
            Report report,
            int earned,
            int balance) {
        if (!Telemetry.enabled()) return;
        int lost = 0;
        boolean extracted = report.outcome() == Outcome.EXTRACTED;
        for (Goods item : kit.items()) {
            if (report.outcome() != Outcome.INTERRUPTED
                    && (!extracted || report.used().contains(item))) {
                lost += item.price;
            }
        }
        // No coordinates, seed, run id, search terms or localized receipt text. Use the fields of
        // the already locked row so crash recovery is represented without extra database reads.
        Telemetry.committed(
                "raid_result",
                player,
                "theme",
                switch (theme) {
                    case "depot", "forge", "frost", "grove", "dune", "reef", "bloom", "archive" ->
                            theme;
                    default -> "other";
                },
                "party",
                party,
                "contested",
                contested,
                "guide",
                guide,
                "outcome",
                report.outcome().name(),
                "ticks",
                ticks,
                "kills",
                kills,
                "stations",
                stations,
                "core",
                core,
                "equipped",
                kit.weapon() != null || kit.armor() != null,
                "kit_value",
                kit.replacementCost(),
                "lost_value",
                lost,
                "carried",
                extracted ? report.cargo().size() : carried,
                "cargo_value",
                extracted ? report.value() : value,
                "earned",
                earned,
                "first_bonus",
                earned - report.reward(),
                "credits",
                balance);
    }
}
