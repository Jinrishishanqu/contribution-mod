package cn.contribution.industry;

import cn.contribution.account.AccountService;
import cn.contribution.config.ServerConfig;
import cn.contribution.industry.activity.ActivityGroup;
import cn.contribution.industry.activity.ActivityRule;
import cn.contribution.telemetry.Telemetry;

import java.io.*;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;

/** Runs only on the database executor in the statistics transaction, after batch-id validation. */
final class ActivityLedger {
    static final long UNITS_PER_CREDIT = 20_000;
    static final long STOCK_LIMIT = 20_000;
    static final long PROSPECT_LIMIT = 6_000;
    static final long UNDATED = -1;
    private static final int HISTORY = 24;
    private static final int SCHEMA = 2;
    private static final int MAX_REMAINDERS = 8192;
    private static final BuiltInIndustry[] INDUSTRIES = BuiltInIndustry.values();
    private static final ActivityGroup[] GROUPS = ActivityGroup.values();

    private ActivityLedger() {}

    // Snapshots include the actual rule so even a pending journal is independent of later prices.
    record Key(UUID uuid, long hour, ActivityRule rule, long gameDay, long bucket) {
        Key(UUID uuid, long hour, ActivityRule rule, long gameDay) {
            this(uuid, hour, rule, gameDay, UNDATED);
        }

        // The UTC hour alone cannot identify a game day in a CSU6 recovery batch.
        Key(UUID uuid, long hour, ActivityRule rule) {
            this(uuid, hour, rule, UNDATED);
        }

        Key {
            if (gameDay < UNDATED) throw new IllegalArgumentException("Invalid activity date");
            if (bucket != UNDATED
                    && (bucket < 0 || gameDay < 0 || bucket / 3600 != hour || bucket % 5 != 0))
                throw new IllegalArgumentException("Invalid activity task window");
        }

        String canonical() {
            // Preserve the record text included in the original CSU6 payload hash.
            String prefix = "Key[uuid=" + uuid + ", hour=" + hour + ", rule=" + rule;
            if (gameDay == UNDATED) return prefix + "]";
            if (bucket == UNDATED) return prefix + ", gameDay=" + gameDay + "]";
            return toString();
        }

        void write(DataOutput out) throws IOException {
            out.writeLong(uuid.getMostSignificantBits());
            out.writeLong(uuid.getLeastSignificantBits());
            out.writeLong(hour);
            if (gameDay != UNDATED) out.writeLong(gameDay);
            if (bucket != UNDATED) out.writeLong(bucket);
            out.writeUTF(rule.key());
            out.writeUTF(rule.industry().name());
            out.writeUTF(rule.group().name());
            out.writeInt(rule.unitSize());
            out.writeInt(rule.unitValue());
        }

        static Key read(DataInput in, boolean dated) throws IOException {
            return read(in, dated, false);
        }

        static Key read(DataInput in, boolean dated, boolean timed) throws IOException {
            UUID id = new UUID(in.readLong(), in.readLong());
            long hour = in.readLong();
            long day = dated ? in.readLong() : UNDATED;
            long bucket = timed ? in.readLong() : UNDATED;
            if (timed && bucket < 0) throw new IOException("Missing activity task window");
            if (dated && day < 0) throw new IOException("Invalid activity game day");
            String key = in.readUTF();
            try {
                var industry = BuiltInIndustry.valueOf(in.readUTF());
                var group = ActivityGroup.valueOf(in.readUTF());
                int size = in.readInt(), value = in.readInt();
                if (hour < 0 || key.isBlank() || size <= 0 || value <= 0)
                    throw new IOException("Invalid activity journal entry");
                return new Key(
                        id, hour, new ActivityRule(key, industry, group, size, value), day, bucket);
            } catch (IllegalArgumentException e) {
                throw new IOException("Invalid activity journal rule", e);
            }
        }
    }

    private static final class Hour {
        // Paid twentieths by group. A v1 counter is converted when decoding the old blob.
        final long[] spent = new long[GROUPS.length];
        final long[] excavation = new long[2];
        final long[] ore = new long[2];

        long award(
                ActivityGroup group,
                long points,
                long[] day,
                boolean late,
                ActivityObservation observation,
                boolean prospect) {
            int index = group.ordinal();
            long hourlyRoom = Math.max(0L, group.hourlyCap() * 20L - spent[index]);
            long room = Math.max(0L, Math.min(hourlyRoom, group.dailyCap() * 20L - day[index]));
            if (room == 0 && observation == null) return 0;
            long fullUnits =
                    late
                            ? 0
                            : Math.min(
                                    Math.max(0L, group.limit() * 20L - spent[index]),
                                    StatisticMath.multiply(points, 20));
            long extra =
                    StatisticMath.multiply(
                            Math.max(0L, points - (fullUnits + 19) / 20), group.twentieths());
            long discounted = StatisticMath.add(fullUnits, extra);
            long grant = Math.min(room, discounted);
            if (observation != null) {
                observation.score(
                        group,
                        prospect,
                        points,
                        discounted,
                        Math.min(hourlyRoom, discounted),
                        grant);
            }
            spent[index] += grant;
            day[index] += grant;
            return grant;
        }

        // Extraction bonus depends on *both* excavation and ore, in either order.
        // No chunk metadata, world scans, piston tracking or guesses about who owns a machine.
        long prospect(int dimension, long blocks, long potential, ActivityObservation observation) {
            long multiplier = dimension == 1 ? 2 : 1;
            long previousDig = excavation[dimension] / multiplier;
            long previousOre = ore[dimension];
            long before = Math.min(previousDig, previousOre);
            excavation[dimension] =
                    Math.min(
                            PROSPECT_LIMIT * multiplier,
                            StatisticMath.add(excavation[dimension], blocks));
            ore[dimension] = Math.min(PROSPECT_LIMIT, StatisticMath.add(ore[dimension], potential));
            if (observation != null) {
                observation.prospect(
                        excavation[dimension] / multiplier - previousDig,
                        ore[dimension] - previousOre);
            }
            return Math.min(excavation[dimension] / multiplier, ore[dimension]) - before;
        }
    }

    static final class Progress {
        long earned;
        final Map<String, Long> remainder = new HashMap<>();
        final TreeMap<Long, Hour> hours = new TreeMap<>();
        final long[] raw = new long[INDUSTRIES.length];

        // Keep daily totals even when the earliest hour of a partially retained day is evicted.
        final TreeMap<Long, long[]> dayUnits = new TreeMap<>();
        private long[] currentDay;

        void accept(long hour, ActivityRule rule, long quantity) {
            accept(hour, rule, quantity, null);
        }

        void accept(long hour, ActivityRule rule, long quantity, long[] daily) {
            accept(hour, rule, quantity, daily, null, UNDATED, null);
        }

        private void accept(
                long hour,
                ActivityRule rule,
                long quantity,
                long[] daily,
                CompanyWork companies,
                long gameDay,
                ActivityObservation observation) {
            if (quantity <= 0 || hour < 0 || rule.unitSize() <= 0 || rule.unitValue() <= 0)
                throw new IllegalArgumentException("Invalid measured activity");
            boolean late = hours.size() >= HISTORY && hour < hours.firstKey();
            Hour bucket = late ? null : hours.computeIfAbsent(hour, unused -> new Hour());
            if (hours.size() > HISTORY) {
                hours.pollFirstEntry();
                if (!dayUnits.isEmpty() && dayUnits.firstKey() < hours.firstKey() / 24)
                    dayUnits.pollFirstEntry();
            }
            currentDay =
                    dayUnits.computeIfAbsent(
                            (late ? hours.firstKey() : hour) / 24,
                            ignored -> new long[GROUPS.length]);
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
            if (observation != null) observation.begin(hour, gameDay, late, rule, count);
            long bonus = 0, regular;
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
                                    StatisticMath.multiply(count, rule.unitValue() - 1L),
                                    observation);
                regular =
                        credit(
                                bucket,
                                rule.industry(),
                                ActivityGroup.BULK,
                                count,
                                daily,
                                observation,
                                false);
            } else {
                if (bucket != null) {
                    switch (key) {
                        case "mine/minecraft:netherrack" ->
                                bonus = bucket.prospect(1, quantity, 0, observation);
                        case "mine/minecraft:stone",
                                "mine/minecraft:deepslate",
                                "mine/minecraft:tuff",
                                "mine/minecraft:granite",
                                "mine/minecraft:andesite",
                                "mine/minecraft:diorite" ->
                                bonus = bucket.prospect(0, quantity, 0, observation);
                    }
                }
                regular =
                        credit(
                                bucket,
                                rule.industry(),
                                rule.group(),
                                StatisticMath.multiply(count, rule.unitValue()),
                                daily,
                                observation,
                                false);
            }
            long prospect =
                    credit(
                            bucket,
                            BuiltInIndustry.MINING_METALLURGY,
                            ActivityGroup.EXPLORATION,
                            bonus,
                            daily,
                            observation,
                            true);
            // Split only paid prospecting increments, even when the last action was stone.
            if (companies != null) companies.record(rule.industry(), regular, prospect);
        }

        private long credit(
                Hour bucket,
                BuiltInIndustry industry,
                ActivityGroup group,
                long amount,
                long[] daily,
                ActivityObservation observation,
                boolean prospect) {
            if (amount == 0) {
                if (observation != null && !prospect) observation.score(group, false, 0, 0, 0, 0);
                return 0;
            }
            raw[industry.ordinal()] = StatisticMath.add(raw[industry.ordinal()], amount);
            // Very late replay draws only the marginal rate, from the oldest retained budget.
            long units =
                    (bucket == null ? hours.firstEntry().getValue() : bucket)
                            .award(
                                    group,
                                    amount,
                                    currentDay,
                                    bucket == null,
                                    observation,
                                    prospect);
            earned = StatisticMath.add(earned, units);
            if (daily != null) {
                int sector = industry.ordinal();
                daily[sector] += Math.min(units, STOCK_LIMIT - daily[sector]);
            }
            return units;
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
                out.writeInt(dayUnits.size());
                for (var day : dayUnits.entrySet()) {
                    out.writeLong(day.getKey());
                    for (long paid : day.getValue()) out.writeLong(paid);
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
                int schema = in.readInt();
                if (schema != 1 && schema != SCHEMA)
                    throw new IOException("Unknown activity format");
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
                    if (schema == 1) {
                        var day =
                                p.dayUnits.computeIfAbsent(
                                        hour / 24, ignored -> new long[GROUPS.length]);
                        for (var group : GROUPS) {
                            int index = group.ordinal();
                            h.spent[index] = 20L * Math.min(group.limit(), h.spent[index]);
                            day[index] += h.spent[index];
                        }
                    }
                    readArray(in, h.excavation);
                    readArray(in, h.ore);
                    if (hour < 0 || p.hours.put(hour, h) != null)
                        throw new IOException("Invalid activity hour");
                }
                if (schema == 2) {
                    int count = in.readInt();
                    if (count < 0 || count > n) throw new IOException("Invalid activity days");
                    for (int i = 0; i < count; i++) {
                        long day = in.readLong();
                        long[] paid = new long[GROUPS.length];
                        readArray(in, paid);
                        if (day < 0 || p.dayUnits.put(day, paid) != null)
                            throw new IOException("Invalid activity day");
                    }
                    for (long hour : p.hours.keySet())
                        if (!p.dayUnits.containsKey(hour / 24))
                            throw new IOException("Missing daily activity budget");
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

        ActivityReceipt receipt(long utcHour, long supportUnits, BigDecimal total, long paid) {
            // Never insert an empty hour on read or evict a retained hour during inspection.
            Hour bucket = hours.getOrDefault(utcHour, new Hour());
            long[] day = dayUnits.getOrDefault(utcHour / 24, new long[GROUPS.length]);
            var allowances = new ArrayList<ActivityReceipt.Allowance>(GROUPS.length);
            for (var group : GROUPS) {
                int index = group.ordinal();
                allowances.add(
                        new ActivityReceipt.Allowance(group, bucket.spent[index], day[index]));
            }
            var scores = new EnumMap<BuiltInIndustry, Long>(BuiltInIndustry.class);
            for (var industry : INDUSTRIES) scores.put(industry, raw[industry.ordinal()]);
            return new ActivityReceipt(
                    utcHour,
                    earned,
                    supportUnits,
                    total,
                    paid,
                    allowances,
                    new ActivityReceipt.Prospect(1, bucket.excavation[0], bucket.ore[0]),
                    new ActivityReceipt.Prospect(2, bucket.excavation[1], bucket.ore[1]),
                    scores);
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

    /** Two bounded reads for the viewer only. Either of the credit rows may not exist yet. */
    static ActivityReceipt receipt(Connection connection, UUID uuid, long hour, ServerConfig config)
            throws SQLException {
        byte[] player = AccountService.uuidBytes(uuid);
        BigDecimal legacy =
                DevelopmentRewardService.legacyValue(
                        config, DevelopmentRewardService.legacyCounts(connection, player));
        try (var q =
                connection.prepareStatement(
                        "SELECT"
                            + " a.earned_units,a.detail,a.support_units,r.paid_contribution,r.legacy_paid"
                            + " FROM (SELECT 1 AS seed) s LEFT JOIN player_activity_credit a ON"
                            + " a.player_uuid=? LEFT JOIN player_development_reward r ON"
                            + " r.player_uuid=?")) {
            q.setBytes(1, player);
            q.setBytes(2, player);
            try (var row = q.executeQuery()) {
                if (!row.next()) throw new SQLException("Missing activity receipt");
                var state = Progress.decode(row.getLong(1), row.getBytes(2));
                return state.receipt(
                        hour,
                        row.getLong(3),
                        DevelopmentRewardService.total(legacy, row.getLong(5), state.earned),
                        row.getLong(4));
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
        boolean observe = Telemetry.enabled();
        try (var companies = new CompanyWork(connection);
                var insert =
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
                var observation = observe ? new ActivityObservation(uuid) : null;
                do {
                    var entry = entries.get(i++);
                    var key = entry.getKey();
                    long[] scores =
                            key.gameDay() <= sealed
                                    ? null
                                    : daily.computeIfAbsent(
                                            key.gameDay(), ignored -> new long[INDUSTRIES.length]);
                    state.accept(
                            key.hour(),
                            key.rule(),
                            entry.getValue(),
                            scores,
                            companies.select(player, key.hour()),
                            key.gameDay(),
                            observation);
                } while (i < entries.size() && entries.get(i).getKey().uuid().equals(uuid));
                if (observation != null) observation.flush();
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
            companies.flush();
        } catch (IOException e) {
            throw new SQLException("Activity state could not be saved", e);
        }
    }
}
