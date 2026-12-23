package cn.contribution.telemetry;

import cn.contribution.ContributionMod;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Optional, loss-tolerant observations. Never used for recovery or as economic input. */
final class ObservationLog implements AutoCloseable {
    private static final Gson JSON = new Gson();
    private static final Pattern KEY = Pattern.compile("[a-z][a-z0-9_]{0,39}");
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_.:/+-]{1,128}");
    private static final Pattern PRIVATE =
            Pattern.compile(
                    "(?i)[a-f0-9]{8}-?[a-f0-9]{4}-?[a-f0-9]{4}-?[a-f0-9]{4}-?[a-f0-9]{12}|(?:[0-9]{1,3}\\.){3}[0-9]{1,3}|://");
    private static final Pattern SEGMENT =
            Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}_[0-9a-f]{16}_[0-9]+\\.jsonl");
    private static final Set<String> RESERVED =
            Set.of(
                    "v",
                    "at",
                    "kind",
                    "player",
                    "run",
                    "seq",
                    "side",
                    "uuid",
                    "name",
                    "ip",
                    "chat",
                    "command",
                    "address",
                    "nbt",
                    "password",
                    "path",
                    "server_id",
                    "world");
    private static final int PART_BYTES = 4 * 1024 * 1024;
    private static final int SCHEMA = 1;
    private final ArrayBlockingQueue<Object> queue = new ArrayBlockingQueue<>(4096);
    private final AtomicBoolean exporting = new AtomicBoolean();
    private final AtomicLong lost = new AtomicLong();
    private final String run =
            HexFormat.of().toHexDigits(UUID.randomUUID().getMostSignificantBits());
    private final Path folder;
    private final Path exports;
    private final String side;
    private final String version;
    private final String game;
    private final Mac pseudonyms;
    // Used only by the writer. No UUID or key is shared across worlds or exported.
    private final ByteBuffer playerBytes = ByteBuffer.allocate(16);
    private final LinkedHashMap<UUID, String> aliases = new LinkedHashMap<>(64, 0.75f, true);
    private final int days;
    private final long budget;
    private final Thread writer;
    private volatile boolean stopping;
    private volatile boolean failed;
    private volatile long written;
    private int part;
    private LocalDate date;
    private long bytes;
    private OutputStream output;
    private long lastExport;
    private long lastReported;
    private long lastFlush;
    private long minute = -1;
    private final Map<ScoreKey, Row> totals = new LinkedHashMap<>();

    private record ScoreKey(UUID player, List<Object> dimensions) {}

    // The first seven pairs identify the time, category and accepted rule. All the rest
    // are additive. Keep distinct rows if a later schema changes this shape.
    private static final List<String> SCORE_FIELDS =
            List.of(
                    "epoch_hour",
                    "game_day",
                    "industry",
                    "group",
                    "rule",
                    "prospect",
                    "late",
                    "portions",
                    "raw_points",
                    "discounted_units",
                    "paid_units",
                    "hour_lost_units",
                    "day_lost_units",
                    "dig_points",
                    "ore_points",
                    "rules");

    record Row(long time, String kind, UUID player, Object[] fields) {}

    private record Export(CompletableFuture<Path> result) {}

    static ObservationLog open(Path root, String side, String version, String game) {
        try {
            Files.createDirectories(root);
            Path file = root.resolve("settings.json");
            if (Files.notExists(file))
                Files.writeString(
                        file,
                        "{\n  \"enabled\": true,\n  \"retentionDays\": 30,\n  \"maxMiB\": 128\n}\n",
                        StandardOpenOption.CREATE_NEW);
            if (Files.size(file) > 4096) throw new IOException("Invalid settings size");
            JsonObject options = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            if (!options.has("enabled") || !options.getAsJsonPrimitive("enabled").isBoolean())
                throw new IOException("Invalid switch");
            if (!options.get("enabled").getAsBoolean()) return null;
            int days =
                    options.has("retentionDays")
                            ? options.get("retentionDays").getAsBigDecimal().intValueExact()
                            : 30;
            int mib =
                    options.has("maxMiB")
                            ? options.get("maxMiB").getAsBigDecimal().intValueExact()
                            : 128;
            if (days < 1 || days > 90 || mib < 8 || mib > 512)
                throw new IOException("Invalid limits");
            return new ObservationLog(root, side, version, game, days, mib);
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            ContributionMod.LOGGER.warn(
                    "Local {} observations off. Check settings and directory permissions ({})",
                    side,
                    e.getClass().getSimpleName());
            return null;
        }
    }

    private ObservationLog(Path root, String side, String version, String game, int days, int mib)
            throws IOException, GeneralSecurityException {
        this.folder = root.resolve("events");
        this.exports = root.resolve("exports");
        this.side = side;
        this.version = version;
        this.game = game;
        this.days = days;
        this.budget = mib * 1024L * 1024;
        Files.createDirectories(folder);
        if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Invalid event directory");
        if (side.equals("server")) {
            Path file = root.resolve("private.key");
            if (Files.notExists(file)) {
                byte[] secret = new byte[32];
                new SecureRandom().nextBytes(secret);
                Files.write(file, secret, StandardOpenOption.CREATE_NEW);
            }
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) != 32)
                throw new IOException("Invalid local key");
            pseudonyms = Mac.getInstance("HmacSHA256");
            pseudonyms.init(new SecretKeySpec(Files.readAllBytes(file), "HmacSHA256"));
        } else pseudonyms = null;
        writer =
                Thread.ofPlatform()
                        .daemon(true)
                        .name("contribution-observations-" + side)
                        .unstarted(this::loop);
        writer.start();
    }

    boolean active() {
        return !stopping && !failed;
    }

    void drop(long count) {
        lost.addAndGet(count);
    }

    void record(Row row) {
        if (!active() || !queue.offer(row)) drop(1);
    }

    String status() {
        return side
                + " · "
                + (failed ? "写入失败" : stopping ? "正在关闭" : "记录中")
                + " · 本次写入 "
                + written
                + " 条 · 排队 "
                + queue.size()
                + " 条 · 丢弃 "
                + lost.get()
                + " 条 · 保留 "
                + days
                + " 天，最多 "
                + (budget >> 20)
                + " MiB";
    }

    CompletableFuture<Path> export() {
        var request = new CompletableFuture<Path>();
        if (!active() || !exporting.compareAndSet(false, true))
            return CompletableFuture.failedFuture(new IllegalStateException("Unavailable or busy"));
        long now = System.nanoTime();
        if (lastExport != 0 && now - lastExport < TimeUnit.SECONDS.toNanos(30)) {
            exporting.set(false);
            return CompletableFuture.failedFuture(new IllegalStateException("Export cooldown"));
        }
        lastExport = now;
        var marker = new Export(request);
        if (!queue.offer(marker) || (!active() && queue.remove(marker))) {
            lastExport = 0;
            exporting.set(false);
            request.completeExceptionally(new IllegalStateException("Queue unavailable"));
        }
        return request;
    }

    private void loop() {
        try {
            write(
                    new Row(
                            System.currentTimeMillis(),
                            "start",
                            null,
                            new Object[] {
                                "version",
                                version,
                                "minecraft",
                                game,
                                "retention_days",
                                days,
                                "max_mib",
                                budget >> 20
                            }));
            while (!stopping || !queue.isEmpty()) {
                Object job = queue.poll(500, TimeUnit.MILLISECONDS);
                if (job instanceof Row row) accept(row);
                else if (job instanceof Export e) exportOnWorker(e);
                long now = System.nanoTime();
                if (now - lastFlush >= 1_000_000_000L) {
                    if (minute != System.currentTimeMillis() / 60000) flushScores();
                    reportLoss();
                    if (output != null) output.flush();
                    lastFlush = now;
                }
            }
            flushScores();
            reportLoss();
            write(
                    new Row(
                            System.currentTimeMillis(),
                            "stop",
                            null,
                            new Object[] {"dropped", lost.get()}));
        } catch (Exception e) {
            failed = true;
            ContributionMod.LOGGER.warn(
                    "Stopped local {} observations after {}. Gameplay continues.",
                    side,
                    e.getClass().getSimpleName());
        } finally {
            stopping = true;
            try {
                if (output != null) output.close();
            } catch (IOException ignored) {
                failed = true;
            }
            Object job;
            while ((job = queue.poll()) != null) {
                if (job instanceof Export e)
                    e.result.completeExceptionally(new IOException("Writer stopped"));
                else drop(1);
            }
        }
    }

    private void accept(Row row) throws IOException {
        Object[] f = row.fields;
        if (!"activity_score".equals(row.kind)
                || f == null
                || f.length != SCORE_FIELDS.size() * 2) {
            write(row);
            return;
        }
        for (int i = 0; i < SCORE_FIELDS.size(); i++) {
            if (!SCORE_FIELDS.get(i).equals(f[2 * i])
                    || f[2 * i + 1] == null
                    || i >= 7 && !(f[2 * i + 1] instanceof Number)) {
                write(row);
                return;
            }
        }
        if (minute != row.time / 60000 || totals.size() >= 1024) {
            flushScores();
            minute = row.time / 60000;
        }
        var key = new ScoreKey(row.player, List.of(f[1], f[3], f[5], f[7], f[9], f[11], f[13]));
        Row existing = totals.get(key);
        if (existing == null) {
            totals.put(key, new Row(row.time, row.kind, row.player, f.clone()));
            return;
        }
        for (int i = 15; i < f.length; i += 2) {
            long a = ((Number) existing.fields[i]).longValue(), b = ((Number) f[i]).longValue();
            existing.fields[i] = Long.MAX_VALUE - a < b ? Long.MAX_VALUE : a + b;
        }
    }

    private void flushScores() throws IOException {
        for (var row : totals.values()) write(row);
        totals.clear();
    }

    private void reportLoss() throws IOException {
        long total = lost.get();
        if (total > lastReported) {
            write(
                    new Row(
                            System.currentTimeMillis(),
                            "loss",
                            null,
                            new Object[] {"count", total - lastReported}));
            lastReported = total;
        }
    }

    private static boolean token(String value) {
        return TOKEN.matcher(value).matches() && !PRIVATE.matcher(value).find();
    }

    // Validation and hashing run exclusively on the consumer thread.
    private JsonObject encode(Row row) {
        if (row.kind == null
                || !KEY.matcher(row.kind).matches()
                || row.fields == null
                || row.fields.length > 48
                || row.fields.length % 2 != 0) return null;
        var json = new JsonObject();
        for (int i = 0; i < row.fields.length; i += 2) {
            if (!(row.fields[i] instanceof String key)
                    || !KEY.matcher(key).matches()
                    || RESERVED.contains(key)
                    || json.has(key)) return null;
            Object v = row.fields[i + 1];
            if (v instanceof String s && token(s)) json.addProperty(key, s);
            else if (v instanceof Boolean b) json.addProperty(key, b);
            else if (v instanceof Number n && Double.isFinite(n.doubleValue()))
                json.addProperty(key, n);
            else return null;
        }
        if (row.player != null) {
            if (pseudonyms == null) return null;
            String alias = aliases.get(row.player);
            if (alias == null) {
                playerBytes
                        .clear()
                        .putLong(row.player.getMostSignificantBits())
                        .putLong(row.player.getLeastSignificantBits());
                alias =
                        "p_"
                                + HexFormat.of()
                                        .formatHex(pseudonyms.doFinal(playerBytes.array()), 0, 12);
                if (aliases.size() >= 256) aliases.pollFirstEntry();
                aliases.put(row.player, alias);
            }
            json.addProperty("player", alias);
        }
        json.addProperty("v", SCHEMA);
        json.addProperty("side", side);
        json.addProperty("run", run);
        json.addProperty("seq", written + 1);
        json.addProperty("at", row.time / 1000);
        json.addProperty("kind", row.kind);
        return json;
    }

    private void write(Row row) throws IOException {
        byte[] line;
        try {
            var json = encode(row);
            if (json == null) {
                drop(1);
                return;
            }
            line = (JSON.toJson(json) + "\n").getBytes(StandardCharsets.UTF_8);
        } catch (RuntimeException bad) {
            drop(1);
            return;
        }
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        if (output == null || !today.equals(date) || bytes + line.length > PART_BYTES) {
            if (output != null) output.close();
            date = today;
            prune(today, budget - PART_BYTES);
            var path = folder.resolve(today + "_" + run + "_" + part++ + ".jsonl");
            output =
                    new BufferedOutputStream(
                            Files.newOutputStream(path, StandardOpenOption.CREATE_NEW), 65536);
            bytes = 0;
        }
        output.write(line);
        bytes += line.length;
        written++;
    }

    private List<Path> segments() throws IOException {
        try (var stream = Files.list(folder)) {
            return stream.filter(
                            p ->
                                    SEGMENT.matcher(p.getFileName().toString()).matches()
                                            && Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS))
                    .sorted(
                            Comparator.comparingLong((Path p) -> p.toFile().lastModified())
                                    .reversed())
                    .toList();
        }
    }

    private void prune(LocalDate today, long limit) throws IOException {
        long remaining = limit;
        String first = today.minusDays(days - 1).toString();
        for (var p : segments()) {
            long size = Files.size(p);
            if (p.getFileName().toString().substring(0, 10).compareTo(first) < 0
                    || size > remaining) Files.deleteIfExists(p);
            else remaining -= size;
        }
    }

    private void exportOnWorker(Export e) {
        Path partFile = null;
        try {
            long now = System.currentTimeMillis();

            flushScores();
            reportLoss();
            if (output != null) output.flush();
            var cutoff = LocalDate.now(ZoneOffset.UTC).minusDays(days - 1).toString();
            var files =
                    segments().stream()
                            .filter(p -> p.getFileName().toString().compareTo(cutoff) >= 0)
                            .toList();
            var summary = new JsonObject();
            summary.addProperty("schema", SCHEMA);
            summary.addProperty("side", side);
            summary.addProperty("version", version);
            summary.addProperty("minecraft", game);
            summary.addProperty("exported_at", now / 1000);
            summary.addProperty("retention_days", days);
            summary.addProperty("max_mib", budget >> 20);
            summary.addProperty("run", run);
            summary.addProperty("written_this_run", written);
            summary.addProperty("dropped_this_run", lost.get());
            summary.addProperty("segments", files.size());
            Files.createDirectories(exports);
            if (!Files.isDirectory(exports, LinkOption.NOFOLLOW_LINKS))
                throw new IOException("Invalid export directory");
            partFile = Files.createTempFile(exports, "feedback-", ".part");
            Path target = exports.resolve("contribution-" + side + "-" + now + "-" + run + ".zip");
            try (var zip =
                    new ZipOutputStream(
                            new BufferedOutputStream(Files.newOutputStream(partFile)))) {
                zip.setLevel(1);
                zip.putNextEntry(new ZipEntry("manifest.json"));
                zip.write(JSON.toJson(summary).getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
                for (var p : files) {
                    zip.putNextEntry(new ZipEntry("events/" + p.getFileName()));
                    try (var input = Files.newInputStream(p, LinkOption.NOFOLLOW_LINKS)) {
                        input.transferTo(zip);
                    }
                    zip.closeEntry();
                }
            }
            Files.move(partFile, target);
            partFile = null;
            e.result.complete(target);
        } catch (Exception problem) {
            e.result.completeExceptionally(problem);
        } finally {
            if (partFile != null)
                try {
                    Files.deleteIfExists(partFile);
                } catch (IOException ignored) {
                }
            exporting.set(false);
        }
    }

    @Override
    public void close() {
        stopping = true;
        try {
            writer.join(3000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (writer.isAlive())
            ContributionMod.LOGGER.warn("Local {} observation writer is still draining", side);
    }
}
