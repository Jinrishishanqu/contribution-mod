package cn.contribution.industry;

import cn.contribution.database.DatabaseService;
import cn.contribution.industry.activity.ActivityGroup;
import cn.contribution.industry.activity.ActivityRule;
import cn.contribution.industry.activity.ActivityRules;
import cn.contribution.telemetry.Telemetry;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipFile;

/** Check the exported rows from real activity transactions, including the replay fixtures. */
public final class ActivityObservationChecks {
    private ActivityObservationChecks() {}

    static void verify(DatabaseService db, UUID existing) throws IOException {
        var player = UUID.randomUUID();
        var bell = ActivityRules.event("contribution:culture/bell");
        var combat = ActivityRules.event("contribution:entity/kill_hostile");
        var mining = BuiltInIndustry.MINING_METALLURGY;
        db.transaction(
                        c -> {
                            try (var insert =
                                    c.prepareStatement(
                                            "INSERT INTO"
                                                + " stock_sector_day(game_day,industry_id,units,builders)"
                                                + " VALUES(?,?,?,1)")) {
                                for (int day = 20; day < 26; day++) {
                                    for (var industry : BuiltInIndustry.values()) {
                                        insert.setInt(1, day);
                                        insert.setString(2, "contribution:" + industry.path());
                                        insert.setInt(3, industry == mining ? 2_000 : 0);
                                        insert.addBatch();
                                    }
                                }
                                insert.executeBatch();
                            }
                            ActivityLedger.apply(
                                    c,
                                    Map.of(
                                            new ActivityLedger.Key(player, 500, bell, 26), 6_001L,
                                            new ActivityLedger.Key(player, 501, bell, 26), 6_000L,
                                            new ActivityLedger.Key(player, 502, combat, 26), 1L),
                                    "survival");
                            SectorActivity.close(c, 26);
                            SectorActivity.close(c, 26);
                            // Top three retain only named built-in rules. Recovery keys must never
                            // reach logs.
                            var inputs = new HashMap<ActivityLedger.Key, Long>();
                            long quantity = 0;
                            for (String id :
                                    List.of("andesite", "diorite", "granite", "stone", "tuff")) {
                                inputs.put(
                                        new ActivityLedger.Key(
                                                player,
                                                503,
                                                ActivityRules.byKey("mine/minecraft:" + id),
                                                27),
                                        ++quantity);
                            }
                            var unknown =
                                    new ActivityRule(
                                            "old/server_private_key",
                                            mining,
                                            ActivityGroup.BULK,
                                            1,
                                            1);
                            inputs.put(new ActivityLedger.Key(player, 503, unknown, 27), 99L);
                            ActivityLedger.apply(c, inputs, "survival");
                            ActivityLedger.apply(
                                    c,
                                    Map.of(
                                            new ActivityLedger.Key(
                                                    player,
                                                    504,
                                                    ActivityRules.byKey(
                                                            "premium/minecraft:ancient_debris"),
                                                    27),
                                            1L),
                                    "survival");
                            ActivityLedger.apply(
                                    c,
                                    Map.of(
                                            new ActivityLedger.Key(
                                                            player,
                                                            504,
                                                            ActivityRules.byKey(
                                                                    "mine/minecraft:netherrack"),
                                                            27),
                                                    2L,
                                            new ActivityLedger.Key(
                                                            player,
                                                            504,
                                                            ActivityRules.distance("elytra"),
                                                            27),
                                                    1L),
                                    "survival");
                            return null;
                        })
                .join();
        var events =
                export(
                        existing.toString(),
                        player.toString(),
                        "DayWorker",
                        "MinerTest",
                        "server_private_key");
        var health = events.get("statistics_health").getFirst();
        check(
                !health.has("player")
                        && health.get("pending_keys").getAsInt() > 0
                        && !health.get("journal_full").getAsBoolean(),
                "recovered backlog snapshot");
        var scores = events.get("activity_score");
        for (var row : scores) {
            check(
                    row.has("player")
                            && row.get("discounted_units").getAsLong()
                                    == row.get("paid_units").getAsLong()
                                            + row.get("hour_lost_units").getAsLong()
                                            + row.get("day_lost_units").getAsLong(),
                    "loss partition");
        }
        check(sum(at(scores, 200), "paid_units") == 190_000, "CSU6 replay counted once");
        check(sum(at(scores, 201), "paid_units") == 125_920, "CSU7 replay counted once");
        check(sum(at(scores, 500), "hour_lost_units") == 2, "fractional loss on capped hour");
        check(
                sum(at(scores, 502), "day_lost_units") == 40
                        && sum(at(scores, 502), "paid_units") == 0,
                "cross-industry daily loss after two hours");
        var mixed = at(scores, 503);
        check(
                mixed.size() == 4
                        && sum(mixed, "raw_points") == 114
                        && sum(mixed, "paid_units") == 2_280,
                "top details and remainder conserve scores");
        var other =
                mixed.stream()
                        .filter(row -> row.get("rule").getAsString().equals("other"))
                        .findFirst()
                        .orElseThrow();
        check(
                other.get("raw_points").getAsInt() == 102 && other.get("rules").getAsInt() == 3,
                "hidden recovery key plus two smallest rules");
        var paired = at(scores, 504);
        check(
                paired.size() == 3
                        && sum(paired, "dig_points") == 1
                        && sum(paired, "ore_points") == 249
                        && sum(paired, "paid_units") == 40
                        && paired.stream()
                                .anyMatch(
                                        row ->
                                                row.get("prospect").getAsBoolean()
                                                        && row.get("group")
                                                                .getAsString()
                                                                .equals("exploration")
                                                        && row.get("raw_points").getAsInt() == 1),
                "partial digging unlocks pending ore, incomplete travel emits nothing");
        check(
                events.get("activity_support").size() == 1
                        && sum(events.get("activity_support"), "bonus_units") == 2_000,
                "sector support paid only once");
        check(
                sum(events.get("activity_payout"), "amount") == 11,
                "payout scan and manual settlement do not overlap");
    }

    private static List<JsonObject> at(List<JsonObject> rows, long hour) {
        return rows.stream().filter(row -> row.get("epoch_hour").getAsLong() == hour).toList();
    }

    public static long sum(List<JsonObject> rows, String field) {
        return rows.stream().mapToLong(row -> row.get(field).getAsLong()).sum();
    }

    public static Map<String, List<JsonObject>> export(String... forbidden) throws IOException {
        var events = new HashMap<String, List<JsonObject>>();
        try (var zip = new ZipFile(Telemetry.export().join().toFile())) {
            for (var file :
                    zip.stream()
                            .filter(
                                    entry ->
                                            entry.getName().startsWith("events/")
                                                    && entry.getName().endsWith(".jsonl"))
                            .toList()) {
                try (var reader =
                        new BufferedReader(
                                new InputStreamReader(
                                        zip.getInputStream(file), StandardCharsets.UTF_8))) {
                    for (String line; (line = reader.readLine()) != null; ) {
                        for (String secret : forbidden)
                            check(!line.contains(secret), "unexpected private value");
                        var row = JsonParser.parseString(line).getAsJsonObject();
                        events.computeIfAbsent(
                                        row.get("kind").getAsString(), ignored -> new ArrayList<>())
                                .add(row);
                    }
                }
            }
        }
        return events;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
