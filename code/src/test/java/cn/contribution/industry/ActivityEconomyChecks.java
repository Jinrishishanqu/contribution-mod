package cn.contribution.industry;

import cn.contribution.industry.ActivityLedger.Progress;
import cn.contribution.industry.activity.ActivityRule;
import cn.contribution.industry.activity.ActivityRules;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/**
 * Reference scenarios for economy simulations. Quantities are completed actions that already passed
 * capture filters. Check exact persisted units before whole-credit payouts or support.
 */
final class ActivityEconomyChecks {
    private static final ActivityRule STONE = rule("mine/minecraft:stone");
    private static final ActivityRule NETHER = rule("mine/minecraft:netherrack");
    private static final ActivityRule DEBRIS = rule("premium/minecraft:ancient_debris");
    private static final ActivityRule BELL = ActivityRules.event("contribution:culture/bell");
    private static final long HOUR = 500_000;

    private ActivityEconomyChecks() {}

    static void verify() {
        if (ActivityLedger.UNITS_PER_CREDIT != 20_000) {
            throw new AssertionError("Update the simulation's credit conversion");
        }
        excavation();
        receipts();
        prospecting();
        redstone();
        marginalRates();
        sharedKills();
        upgradeLegacyLedger();
        caps(BELL, 6_000, 2, 1_500, 3_000);
        caps(STONE, 21_000, 4, 9_000, 18_000);
        caps(rule("place/minecraft:redstone_wire"), 7_000, 20, 16_000, 40_000);
        caps(ActivityRules.event("contribution:explore/structure"), 140, 500, 8_000, 20_000);
    }

    private static ActivityReceipt receipt(Progress state, long hour) {
        return state.receipt(
                hour,
                0,
                DevelopmentRewardService.total(java.math.BigDecimal.ZERO, 0, state.earned),
                0);
    }

    private static void receipts() {
        var miner = new Progress();
        miner.accept(HOUR, DEBRIS, 4);
        miner.accept(HOUR, NETHER, 1);
        var waiting = receipt(reload(miner), HOUR);
        if (waiting.pointsToNext().intValueExact() != 996
                || waiting.nether().awaitingExcavation() != 996
                || waiting.nether().blocksNeeded() != 1991
                || waiting.stone().availableForOre() != 0)
            throw new AssertionError("Unpaired ore should retain odd excavation blocks");
        var later = receipt(miner, HOUR + 1);
        if (later.hourUnits() != 0 || later.dayUnits() != 80 || later.nether().blocksNeeded() != 0)
            throw new AssertionError("New hour clears pairing, preserving the daily budget");
        miner.accept(HOUR, NETHER, 1999);
        var matched = receipt(miner, HOUR);
        if (matched.hourUnits() != 22500
                || matched.nether().matched() != 996
                || matched.nether().availableForOre() != 4
                || matched.pointsToNext().intValueExact() != 875
                || matched.pendingCredits() != 1)
            throw new AssertionError("Inspecting a future hour must not mutate the ledger");
        var interaction = new Progress();
        interaction.accept(HOUR, BELL, 1000);
        var group = receipt(interaction, HOUR).allowances().getFirst();
        if (group.fullUnitsLeft() != 0 || group.hourCapped() || group.discountedPercent() != 10)
            throw new AssertionError("Discount begins before the cap");
        interaction.accept(HOUR, BELL, 5000);
        interaction.accept(HOUR + 1, BELL, 6000);
        if (!receipt(interaction, HOUR + 1).allowances().getFirst().hourCapped()
                || !receipt(interaction, HOUR + 2).allowances().getFirst().dayCapped()
                || receipt(interaction, HOUR + 2).allowances().getFirst().fullUnitsLeft() != 0
                || receipt(interaction, (HOUR / 24 + 1) * 24).dayUnits() != 0)
            throw new AssertionError("Hour and UTC day limits are independent");
    }

    private static void excavation() {
        var stone = new Progress();
        stone.accept(HOUR, STONE, 16_000);
        expect(stone, 160_000, "16,000 stone in one hour");
        var nether = new Progress();
        nether.accept(HOUR, NETHER, 15);
        expect(nether, 0, "incomplete batch");
        nether = reload(nether);
        nether.accept(HOUR + 1, NETHER, 15_985);
        expect(nether, 20_000, "16,000 netherrack with a partial batch across hours");
        nether.accept(HOUR + 1, STONE, 16_000);
        expect(nether, 164_000, "netherrack and stone share the bulk allowance");
    }

    private static void prospecting() {
        var oreFirst = new Progress();
        oreFirst.accept(HOUR, DEBRIS, 1);
        expect(oreFirst, 20, "unpaired ancient debris only pays the base");
        oreFirst = reload(oreFirst);
        oreFirst.accept(HOUR, NETHER, 497);
        expect(oreFirst, 5_600, "one block below full prospecting credit");
        oreFirst.accept(HOUR, NETHER, 1);
        expect(oreFirst, 5_620, "31 bulk points, one ore base, and 249 exploration points");

        var diggingFirst = new Progress();
        diggingFirst.accept(HOUR, NETHER, 498);
        diggingFirst = reload(diggingFirst);
        diggingFirst.accept(HOUR, DEBRIS, 1);
        expect(diggingFirst, oreFirst.earned, "pairing is independent of batch order");
        diggingFirst.accept(HOUR, DEBRIS, 1);
        expect(diggingFirst, 5_640, "a second ore cannot reuse the same excavation");

        var separated = new Progress();
        separated.accept(HOUR + 1, DEBRIS, 1);
        separated.accept(HOUR, NETHER, 498);
        separated.accept(HOUR + 1, STONE, 498);
        expect(separated, 10_600, "neither an older hour nor overworld stone funds nether ore");
        separated.accept(HOUR, DEBRIS, 1);
        expect(separated, 15_600, "late ore pairs only with its own recorded hour");

        var repeated = new Progress();
        repeated.accept(HOUR, NETHER, 12_000);
        repeated.accept(HOUR, DEBRIS, 25);
        expect(repeated, 135_500, "24 ores plus a partial bonus reach the 6,000-point ceiling");
        repeated = reload(repeated);
        repeated.accept(HOUR, NETHER, 16);
        repeated.accept(HOUR, DEBRIS, 1);
        expect(repeated, 135_540, "more excavation and ore add only base points after the cap");
    }

    private static void redstone() {
        var build = new Progress();
        for (String item : new String[] {"repeater", "comparator", "piston", "observer"}) {
            build.accept(HOUR, rule("craft/minecraft:" + item), 16);
            build.accept(HOUR, rule("place/minecraft:" + item), 16);
        }
        build.accept(HOUR, rule("place/minecraft:redstone_wire"), 64);
        build.accept(HOUR, ActivityRules.event("contribution:tech/repeater"), 16);
        build.accept(HOUR, ActivityRules.event("contribution:tech/comparator"), 16);
        build.accept(HOUR, rule("place/minecraft:hopper"), 8);
        expect(
                build,
                22_400,
                "a small circuit with crafted parts, wiring, adjustments and hoppers");
        if (build.raw[BuiltInIndustry.TECHNOLOGY_MAGIC.ordinal()] != 1_056
                || build.raw[BuiltInIndustry.CIRCULATION_SERVICES.ordinal()] != 64) {
            throw new AssertionError(
                    "Hopper placement and circuit work must keep distinct industries");
        }
    }

    private static void marginalRates() {
        var bell = new Progress();
        bell.accept(HOUR, BELL, 999);
        expect(bell, 19_980, "bell before allowance");
        bell.accept(HOUR, BELL, 1);
        expect(bell, 20_000, "bell at allowance");
        bell = reload(bell);
        bell.accept(HOUR, BELL, 1);
        expect(bell, 20_002, "first discounted ring preserves the fractional point");
        bell.accept(HOUR, BELL, 16_999);
        expect(bell, 30_000, "18,000 successful rings stop at the hourly interaction cap");
        bell.accept(HOUR + 1, BELL, 1);
        expect(bell, 30_020, "new UTC hour renews the allowance");
        bell.accept(HOUR, BELL, 1);
        expect(bell, 30_020, "late ring cannot reopen an exhausted hour");

        var bulk = new Progress();
        bulk.accept(HOUR, STONE, 5_999);
        bulk.accept(HOUR, rule("craft/minecraft:repeater"), 1);
        expect(bulk, 120_008, "three-point craft straddles the shared bulk boundary");

        var engineering = new Progress();
        var wire = rule("place/minecraft:redstone_wire");
        engineering.accept(HOUR, wire, 2_999);
        engineering.accept(HOUR, rule("place/minecraft:hopper"), 1);
        expect(engineering, 240_020, "eight-point hopper crosses the engineering boundary");
        engineering.accept(HOUR, wire, 1_000);
        expect(engineering, 260_020, "discounted placements remain metered");

        var exploring = new Progress();
        exploring.accept(HOUR, ActivityRules.event("contribution:explore/biome"), 100);
        exploring.accept(HOUR, ActivityRules.event("contribution:explore/structure"), 1);
        expect(exploring, 120_500, "biomes and structures share the exploration allowance");
    }

    private static void sharedKills() {
        var player = new Progress();
        var hostile = ActivityRules.event("contribution:entity/kill_hostile");
        var other = ActivityRules.event("contribution:entity/kill");
        player.accept(HOUR, BELL, 999);
        player.accept(HOUR, hostile, 1);
        expect(player, 20_002, "hostile kill spans the interaction discount boundary");
        player = reload(player);
        player.accept(HOUR, other, 1);
        expect(player, 20_004, "other kills share the bell and hostile allowance");
        player.accept(HOUR, hostile, 10_000);
        player.accept(HOUR, BELL, 1);
        player.accept(HOUR, other, 1);
        expect(player, 30_000, "switching interactions cannot bypass the cap");
        player.accept(HOUR, STONE, 1);
        expect(player, 30_020, "exhausted interaction budget leaves mining intact");
    }

    /** Check the last discounted action, crossing the cap in a batch, and two UTC rollovers. */
    private static void caps(
            ActivityRule rule, int actions, int marginalUnits, int hourlyPoints, int dailyPoints) {
        long midnight = (HOUR / 24 + 1) * 24;
        long hourly = hourlyPoints * 20L;
        long daily = dailyPoints * 20L;
        String key = rule.key();
        var player = new Progress();
        player.accept(midnight - 4, rule, actions - 1);
        expect(player, hourly - marginalUnits, key + " one action below hourly cap");
        player = reload(player);
        player.accept(midnight - 4, rule, 2);
        expect(player, hourly, key + " partial batch at hourly cap");
        player.accept(midnight - 4, rule, actions);
        expect(player, hourly, key + " exhausted hour");
        player.accept(midnight - 3, rule, actions);
        expect(player, 2 * hourly, key + " next hour has its own budget");
        player = reload(player);
        player.accept(midnight - 2, rule, actions);
        expect(player, daily, key + " UTC day cap, including a partially paid hour");
        player.accept(midnight - 1, rule, actions);
        expect(player, daily, key + " new hour cannot reset an exhausted UTC day");
        player = reload(player);
        player.accept(midnight, rule, 1);
        long next = daily + 20L * rule.unitValue();
        expect(player, next, key + " new day starts at UTC midnight");
        player.accept(midnight - 1, rule, 1);
        expect(player, next, key + " replay before midnight cannot spend today's budget");
    }

    /** Write the prior wire format explicitly, without using the current encoder. */
    private static void upgradeLegacyLedger() {
        try {
            var bytes = new ByteArrayOutputStream();
            try (var out = new DataOutputStream(bytes)) {
                out.writeInt(1);
                // Nine original industry totals, one partly completed netherrack unit.
                for (long raw : new long[] {0, 6_007, 0, 0, 0, 0, 0, 0, 3_000}) {
                    out.writeLong(raw);
                }
                out.writeInt(1);
                out.writeUTF(NETHER.key());
                out.writeLong(15);
                out.writeInt(3);
                for (long hour = HOUR - 2; hour <= HOUR; hour++) {
                    out.writeLong(hour);
                    // V1 retained whole points of full-price allowance only.
                    out.writeLong(1_000);
                    out.writeLong(hour == HOUR ? 6_000 : 0);
                    out.writeLong(0);
                    out.writeLong(hour == HOUR ? 7 : 0);
                    out.writeLong(0);
                    out.writeLong(hour == HOUR ? 15 : 0);
                    out.writeLong(0);
                    out.writeLong(hour == HOUR ? 249 : 0);
                }
            }
            var p = Progress.decode(180_140, bytes.toByteArray());
            p.accept(HOUR + 1, BELL, 1);
            expect(p, 180_140, "three legacy hours already consumed the UTC interaction cap");
            p.accept(HOUR, STONE, 1);
            expect(p, 180_144, "legacy full-price allowance was measured in whole points");
            p = reload(p);
            p.accept(HOUR, NETHER, 483);
            // One earlier debris supplied 249 potential, of which seven points were
            // already supported by the original fifteen blocks. 242 remain, plus 31 bulk.
            expect(p, 185_108, "v1 mining potential and remainder survive re-encoding");
            p.accept((HOUR / 24 + 1) * 24, BELL, 1);
            expect(p, 185_128, "v2 UTC day renewal after upgrade");
        } catch (IOException e) {
            throw new AssertionError("Legacy activity ledger upgrade failed", e);
        }
    }

    private static Progress reload(Progress state) {
        try {
            return Progress.decode(state.earned, state.encode());
        } catch (IOException e) {
            throw new AssertionError("Activity ledger round trip failed", e);
        }
    }

    private static ActivityRule rule(String key) {
        var rule = ActivityRules.byKey(key);
        if (rule == null) throw new AssertionError("Missing activity rule " + key);
        return rule;
    }

    private static void expect(Progress progress, long units, String description) {
        if (progress.earned != units) {
            throw new AssertionError(
                    description + ": expected " + units + ", got " + progress.earned);
        }
    }
}
