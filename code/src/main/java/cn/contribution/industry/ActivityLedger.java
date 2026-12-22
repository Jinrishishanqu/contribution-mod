package cn.contribution.industry;

import cn.contribution.account.AccountService;
import cn.contribution.industry.activity.ActivityGroup;
import cn.contribution.industry.activity.ActivityRule;

import java.io.*;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;

/** Runs only on the database executor in the statistics transaction, after batch-id validation. */
final class ActivityLedger {
    static final long UNITS_PER_CREDIT = 20_000;
    static final long STOCK_LIMIT = 20_000;
    static final long UNDATED = -1;
    private static final int HISTORY = 24;
    private static final int SCHEMA = 1;
    private static final int MAX_REMAINDERS = 8192;
    private static final BuiltInIndustry[] INDUSTRIES = BuiltInIndustry.values();
    private static final ActivityGroup[] GROUPS = ActivityGroup.values();

    private ActivityLedger() {}

    // Snapshots include the actual rule so even a pending journal is independent of later prices.
    record Key(UUID uuid, long hour, ActivityRule rule, long gameDay) {
        // The UTC hour alone cannot identify a game day in a CSU6 recovery batch.
        Key(UUID uuid, long hour, ActivityRule rule) {
            this(uuid, hour, rule, UNDATED);
        }

        Key {
            if (gameDay < UNDATED) throw new IllegalArgumentException("Invalid activity date");
        }

        String canonical() {
            // Preserve the record text included in the original CSU6 payload hash.
            return gameDay == UNDATED
                    ? "Key[uuid=" + uuid + ", hour=" + hour + ", rule=" + rule + "]"
                    : toString();
        }

        void write(DataOutput out) throws IOException {
            out.writeLong(uuid.getMostSignificantBits());
            out.writeLong(uuid.getLeastSignificantBits());
            out.writeLong(hour);
            if (gameDay != UNDATED) out.writeLong(gameDay);
            out.writeUTF(rule.key());
            out.writeUTF(rule.industry().name());
            out.writeUTF(rule.group().name());
            out.writeInt(rule.unitSize());
            out.writeInt(rule.unitValue());
        }

        static Key read(DataInput in, boolean dated) throws IOException {
            UUID id = new UUID(in.readLong(), in.readLong());
            long hour = in.readLong();
            long day = dated ? in.readLong() : UNDATED;
            if (dated && day < 0) throw new IOException("Invalid activity game day");
            String key = in.readUTF();
            try {
                var industry = BuiltInIndustry.valueOf(in.readUTF());
                var group = ActivityGroup.valueOf(in.readUTF());
                int size = in.readInt(), value = in.readInt();
                if (hour < 0 || key.isBlank() || size <= 0 || value <= 0)
                    throw new IOException("Invalid activity journal entry");
                return new Key(id, hour, new ActivityRule(key, industry, group, size, value), day);
            } catch (IllegalArgumentException e) {
                throw new IOException("Invalid activity journal rule", e);
            }
        }
    }

    private static final class Hour {
        // Only the full-price allowance consumed so far matters for subsequent marginal payouts.
        final long[] spent = new long[GROUPS.length];
        final long[] excavation = new long[2];
        final long[] ore = new long[2];

        long award(ActivityGroup group, long points) {
            int i = group.ordinal();
            long full = Math.min(points, Math.max(0L, group.limit() - spent[i]));
            spent[i] += full;
            return StatisticMath.add(
                    full * 20, StatisticMath.multiply(points - full, group.twentieths()));
        }

        // Extraction bonus depends on *both* excavation and ore, in either order.
        // No chunk metadata, world scans, piston tracking or guesses about who owns a machine.
        long prospect(int dimension, long blocks, long potential) {
            long multiplier = dimension == 1 ? 2 : 1;
            long before = Math.min(excavation[dimension] / multiplier, ore[dimension]);
            excavation[dimension] =
                    Math.min(6000 * multiplier, StatisticMath.add(excavation[dimension], blocks));
            ore[dimension] = Math.min(6000, StatisticMath.add(ore[dimension], potential));
            return Math.min(excavation[dimension] / multiplier, ore[dimension]) - before;
        }
    }

    static final class Progress {
        long earned;
        final Map<String, Long> remainder = new HashMap<>();
        final TreeMap<Long, Hour> hours = new TreeMap<>();
        final long[] raw = new long[INDUSTRIES.length];

        void accept(long hour, ActivityRule rule, long quantity) {
            accept(hour, rule, quantity, null);
        }

        void accept(long hour, ActivityRule rule, long quantity, long[] daily) {
            if (quantity <= 0 || hour < 0 || rule.unitSize() <= 0 || rule.unitValue() <= 0)
                throw new IllegalArgumentException("Invalid measured activity");
            boolean late = hours.size() >= HISTORY && hour < hours.firstKey();
            Hour bucket = late ? null : hours.computeIfAbsent(hour, unused -> new Hour());
            if (hours.size() > HISTORY) hours.pollFirstEntry();
            String key = rule.key();
            long count = quantity;
            if (rule.unitSize() != 1) {
                var value =
                        DistanceAccumulator.add(
                                remainder.getOrDefault(key, 0L), quantity, rule.unitSize());
                count = value.completeUnits();
                if (value.remainder() == 0) remainder.remove(key);
                else remainder.put(key, value.remainder());
            }
            long bonus = 0;
            if (key.startsWith("premium/")) {
                int dimension =
                        key.equals("premium/minecraft:ancient_debris")
                                        || key.startsWith("premium/minecraft:nether_")
                                ? 1
                                : 0;
                if (bucket != null)
                    bonus =
                            bucket.prospect(
                                    dimension,
                                    0,
                                    StatisticMath.multiply(count, rule.unitValue() - 1L));
                credit(bucket, rule.industry(), ActivityGroup.BULK, count, daily);
            } else {
                if (bucket != null) {
                    switch (key) {
                        case "mine/minecraft:netherrack" -> bonus = bucket.prospect(1, quantity, 0);
                        case "mine/minecraft:stone",
                                "mine/minecraft:deepslate",
                                "mine/minecraft:tuff",
                                "mine/minecraft:granite",
                                "mine/minecraft:andesite",
                                "mine/minecraft:diorite" ->
                                bonus = bucket.prospect(0, quantity, 0);
                    }
                }
                credit(
                        bucket,
                        rule.industry(),
                        rule.group(),
                        StatisticMath.multiply(count, rule.unitValue()),
                        daily);
            }
            credit(
                    bucket,
                    BuiltInIndustry.MINING_METALLURGY,
                    ActivityGroup.EXPLORATION,
                    bonus,
                    daily);
        }

        private void credit(
                Hour bucket,
                BuiltInIndustry industry,
                ActivityGroup group,
                long amount,
                long[] daily) {
            if (amount == 0) return;
            raw[industry.ordinal()] = StatisticMath.add(raw[industry.ordinal()], amount);
            // Older than 24 active hours: replay at the marginal rate, never renew a full
            // allowance.
            long units =
                    bucket == null
                            ? StatisticMath.multiply(amount, group.twentieths())
                            : bucket.award(group, amount);
            earned = StatisticMath.add(earned, units);
            if (daily != null) {
                int sector = industry.ordinal();
                daily[sector] += Math.min(units, STOCK_LIMIT - daily[sector]);
            }
        }

        byte[] encode() throws IOException {
            if (remainder.size() > MAX_REMAINDERS)
                throw new IOException("Activity remainder limit exceeded");
            var bytes = new ByteArrayOutputStream();
            try (var out = new DataOutputStream(bytes)) {
                out.writeInt(SCHEMA);
                for (long total : raw) out.writeLong(total);
                out.writeInt(remainder.size());
                for (var e : remainder.entrySet()) {
                    out.writeUTF(e.getKey());
                    out.writeLong(e.getValue());
                }
                out.writeInt(hours.size());
                for (var e : hours.entrySet()) {
                    out.writeLong(e.getKey());
                    Hour h = e.getValue();
                    for (long v : h.spent) out.writeLong(v);
                    for (long v : h.excavation) out.writeLong(v);
                    for (long v : h.ore) out.writeLong(v);
                }
            }
            return bytes.toByteArray();
        }

        static Progress decode(long units, byte[] bytes) throws IOException {
            Progress p = new Progress();
            p.earned = units;
            if (bytes == null && units == 0) return p;
            if (bytes == null || units < 0) throw new IOException("Invalid activity balance");
            try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
                if (in.readInt() != SCHEMA) throw new IOException("Unknown activity format");
                readArray(in, p.raw);
                int size = in.readInt();
                if (size < 0 || size > MAX_REMAINDERS)
                    throw new IOException("Invalid remainder count");
                for (int i = 0; i < size; i++) {
                    String key = in.readUTF();
                    long value = in.readLong();
                    if (value <= 0 || p.remainder.put(key, value) != null)
                        throw new IOException("Invalid remainder");
                }
                int n = in.readInt();
                if (n < 0 || n > HISTORY) throw new IOException("Invalid activity window count");
                for (int i = 0; i < n; i++) {
                    long hour = in.readLong();
                    Hour h = new Hour();
                    readArray(in, h.spent);
                    readArray(in, h.excavation);
                    readArray(in, h.ore);
                    if (hour < 0 || p.hours.put(hour, h) != null)
                        throw new IOException("Invalid activity hour");
                }
                if (in.read() != -1) throw new IOException("Trailing activity data");
            }
            return p;
        }

        private static void readArray(DataInput in, long[] dst) throws IOException {
            for (int i = 0; i < dst.length; i++) {
                dst[i] = in.readLong();
                if (dst[i] < 0) throw new IOException("Negative activity counter");
            }
        }

        String description(long supportUnits) {
            StringBuilder text =
                    new StringBuilder("行为奖励累计进度 ")
                            .append(credits(earned))
                            .append(" 贡献值，其中扶持累计 ")
                            .append(credits(supportUnits))
                            .append(" 贡献值（含已发，未含签到和旧建设度）。各行业折算前活跃分");
            for (var industry : INDUSTRIES)
                text.append("  ")
                        .append(industry.displayName())
                        .append(" ")
                        .append(raw[industry.ordinal()]);
            return text.toString();
        }
    }

    private static String credits(long units) {
        return BigDecimal.valueOf(units)
                .divide(BigDecimal.valueOf(UNITS_PER_CREDIT))
                .stripTrailingZeros()
                .toPlainString();
    }

    static String summary(Connection connection, UUID uuid) throws SQLException {
        try (var q =
                connection.prepareStatement(
                        "SELECT earned_units,detail,support_units FROM player_activity_credit WHERE"
                                + " player_uuid=?")) {
            q.setBytes(1, AccountService.uuidBytes(uuid));
            try (var row = q.executeQuery()) {
                return row.next()
                        ? Progress.decode(row.getLong(1), row.getBytes(2))
                                .description(row.getLong(3))
                        : new Progress().description(0);
            }
        } catch (IOException e) {
            throw new SQLException("Invalid activity statistics", e);
        }
    }

    /** One indexed boundary read for the batch. A stale journal never reopens a sealed day. */
    private static long closedThrough(Connection connection, String serverId) throws SQLException {
        try (var query =
                connection.prepareStatement(
                        "SELECT GREATEST(COALESCE((SELECT MAX(game_day) FROM statistics_day_close"
                                + " WHERE server_id=?),-1),COALESCE((SELECT MAX(game_day) FROM"
                                + " industry_daily),-1))")) {
            query.setString(1, serverId);
            try (var rows = query.executeQuery()) {
                if (!rows.next()) throw new SQLException("Cannot resolve stock work boundary");
                return rows.getLong(1);
            }
        }
    }

    static void apply(Connection connection, Map<Key, Long> raw, String serverId)
            throws SQLException {
        if (raw.isEmpty()) return;
        List<Map.Entry<Key, Long>> entries = new ArrayList<>(raw.entrySet());
        entries.sort(
                Comparator.comparing((Map.Entry<Key, Long> e) -> e.getKey().uuid())
                        .thenComparingLong(e -> e.getKey().hour())
                        .thenComparingLong(e -> e.getKey().gameDay())
                        .thenComparing(e -> e.getKey().rule().key()));
        long sealed =
                entries.getFirst().getKey().gameDay() == UNDATED
                        ? UNDATED
                        : closedThrough(connection, serverId);
        // Reuse the already locked player's marginal credits. One row per day and
        // industry in this batch, irrespective of item variety, machine rate or number of events.
        var daily = new TreeMap<Long, long[]>();
        try (var insert =
                        connection.prepareStatement(
                                "INSERT IGNORE INTO player_activity_credit (player_uuid) VALUES"
                                        + " (?)");
                var lock =
                        connection.prepareStatement(
                                "SELECT earned_units,detail FROM player_activity_credit WHERE"
                                        + " player_uuid=? FOR UPDATE");
                var update =
                        connection.prepareStatement(
                                "UPDATE player_activity_credit SET earned_units=?,detail=? WHERE"
                                        + " player_uuid=?");
                var work =
                        connection.prepareStatement(
                                "INSERT INTO stock_work (game_day,industry_id,player_uuid,units)"
                                        + " VALUES (?,?,?,?) ON DUPLICATE KEY UPDATE units=LEAST("
                                        + STOCK_LIMIT
                                        + ", units + VALUES(units))")) {
            int i = 0;
            int queued = 0;
            while (i < entries.size()) {
                UUID uuid = entries.get(i).getKey().uuid();
                byte[] player = AccountService.uuidBytes(uuid);
                insert.setBytes(1, player);
                insert.executeUpdate();
                lock.setBytes(1, player);
                Progress state;
                try (var row = lock.executeQuery()) {
                    if (!row.next()) throw new SQLException("Missing activity lock");
                    state = Progress.decode(row.getLong(1), row.getBytes(2));
                }
                do {
                    var entry = entries.get(i++);
                    var key = entry.getKey();
                    long[] scores =
                            key.gameDay() <= sealed
                                    ? null
                                    : daily.computeIfAbsent(
                                            key.gameDay(), ignored -> new long[INDUSTRIES.length]);
                    state.accept(key.hour(), key.rule(), entry.getValue(), scores);
                } while (i < entries.size() && entries.get(i).getKey().uuid().equals(uuid));
                update.setLong(1, state.earned);
                update.setBytes(2, state.encode());
                update.setBytes(3, player);
                update.addBatch();
                for (var day : daily.entrySet()) {
                    for (var sector : INDUSTRIES) {
                        long units = day.getValue()[sector.ordinal()];
                        if (units == 0) continue;
                        work.setLong(1, day.getKey());
                        work.setString(2, "contribution:" + sector.path());
                        work.setBytes(3, player);
                        work.setLong(4, units);
                        work.addBatch();
                        if (++queued == 512) {
                            work.executeBatch();
                            queued = 0;
                        }
                    }
                }
                daily.clear();
            }
            update.executeBatch();
            if (queued != 0) work.executeBatch();
        } catch (IOException e) {
            throw new SQLException("Activity state could not be saved", e);
        }
    }
}
