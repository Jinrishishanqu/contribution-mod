package cn.contribution.telemetry;

import cn.contribution.client.ClientUiObservationChecks;
import cn.contribution.stock.MarketObservationChecks;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.zip.ZipFile;

public final class TelemetryChecks {
    private TelemetryChecks() {}

    public static void main(String[] args) throws Exception {
        var times = new TickTimes();
        for (int i = 0; i < 19; i++) times.record(50_000_000L);
        times.record(1_500_001_010L);
        if (times.p95UpperMicros() != 50_000)
            throw new AssertionError("p95 rank at a bucket boundary");
        times.record(1_000_000_001L);
        if (times.p95UpperMicros() != 1_500_002)
            throw new AssertionError("overflow bucket upper bound");
        times.clear();
        if (times.p95UpperMicros() != 0) throw new AssertionError("histogram reset");
        times.record(1001);
        if (times.p95UpperMicros() != 2) throw new AssertionError("partial window rounds up");
        Path root = Files.createTempDirectory(Path.of("build"), "feedback-");
        var server = root.resolve("server");
        UUID player = UUID.randomUUID();
        Files.createDirectories(server.resolve("events"));
        Path expired = server.resolve("events/2001-01-01_0000000000000001_0.jsonl");
        Files.writeString(expired, "expired data");
        Files.writeString(server.resolve("events/unrelated.jsonl"), "secrets");
        Files.writeString(server.resolve("settings.json"), "{\"enabled\":true,\"maxMiB\":8}");
        Path oversize =
                server.resolve(
                        "events/"
                                + java.time.LocalDate.now(java.time.ZoneOffset.UTC)
                                + "_0000000000000002_0.jsonl");
        try (var file = new java.io.RandomAccessFile(oversize.toFile(), "rw")) {
            file.setLength(9 * 1024L * 1024);
        }
        String alias;
        Telemetry.start(server, "test", "26.3", true);
        try {
            require(Telemetry.enabled(), "can start");
            Telemetry.event("join", player, "custom_ui", false);
            Telemetry.beginTransaction();
            Telemetry.wallet(player, "STOCK", 10, 0, 10);
            Telemetry.endTransaction(false);
            Telemetry.beginTransaction();
            Telemetry.wallet(player, "STOCK", 5, 0, 5);
            Telemetry.endTransaction(true);
            Telemetry.event("bad", player, "name", "PrivateName");
            Telemetry.event("bad", player, "bad", player.toString());
            Telemetry.event("bad", player, "bad", "127.0.0.1");
            Telemetry.event("bad", player, "bad", "raw text");
            Telemetry.event("bad", null, "kind", "overwritten");
            Telemetry.event("bad", null, "a", Double.NaN);
            Telemetry.event("bad", player, "unpaired");
            Telemetry.committed("unscoped", player, "i", 1);
            for (int i = 0; i < 270; i++) Telemetry.event("rotation", new UUID(20, i));
            Telemetry.event("returned", player);
            var path = Telemetry.export().join();
            require(Telemetry.export().isCompletedExceptionally(), "cooldown");
            var rows = read(path, player);
            require(rows.stream().noneMatch(row -> kind(row, "bad")), "private inputs omitted");
            var wallets = rows.stream().filter(row -> kind(row, "wallet")).toList();
            require(
                    wallets.size() == 1 && wallets.getFirst().get("delta").getAsInt() == 5,
                    "credit only once after commit");
            alias = wallets.getFirst().get("player").getAsString();
            require(
                    rows.stream().noneMatch(row -> kind(row, "unscoped")),
                    "transaction scope cleared");
            require(
                    rows.stream()
                            .anyMatch(
                                    row ->
                                            kind(row, "returned")
                                                    && row.get("player")
                                                            .getAsString()
                                                            .equals(alias)),
                    "recompute pseudonym after eviction");
            require(alias.matches("p_[0-9a-f]{24}"), "player pseudonym");
            require(
                    rows.stream()
                            .anyMatch(
                                    row -> kind(row, "loss") && row.get("count").getAsLong() == 7),
                    "discard count");
            require(
                    !Files.exists(expired)
                            && !Files.exists(oversize)
                            && Files.exists(server.resolve("events/unrelated.jsonl")),
                    "only old generated logs expire");
        } finally {
            Telemetry.stop();
        }
        Telemetry.start(server, "test", "26.3", true);
        try {
            Telemetry.event("leave", player);
            var rows = read(Telemetry.export().join(), player);
            require(rows.stream().anyMatch(row -> kind(row, "stop")), "close drains");
            require(
                    rows.stream()
                            .anyMatch(
                                    row ->
                                            kind(row, "leave")
                                                    && row.get("player")
                                                            .getAsString()
                                                            .equals(alias)),
                    "stable across restart");
        } finally {
            Telemetry.stop();
        }
        Telemetry.start(root.resolve("other"), "test", "26.3", false);
        try {
            Telemetry.event("join", player);
            require(
                    read(Telemetry.export().join(), player).stream()
                            .noneMatch(row -> row.toString().contains(alias)),
                    "independent server keys");
        } finally {
            Telemetry.stop();
        }
        Telemetry.start(root.resolve("busy"), "test", "26.3", true);
        try {
            Telemetry.beginTransaction();
            for (int i = 0; i < 2100; i++) Telemetry.committed("fill", null, "i", i);
            Telemetry.endTransaction(true);
            Telemetry.beginTransaction();
            Telemetry.committed("after_overflow", player);
            Telemetry.endTransaction(true);
            var rows = read(Telemetry.export().join(), player);
            require(
                    rows.stream().filter(row -> kind(row, "after_overflow")).count() == 1,
                    "transaction reuses empty buffer");
            require(
                    rows.stream().filter(row -> kind(row, "fill")).count() == 2048,
                    "finite transaction capacity");
            require(
                    rows.stream()
                                    .filter(row -> kind(row, "loss"))
                                    .mapToLong(row -> row.get("count").getAsLong())
                                    .sum()
                            == 52,
                    "overflow accounted");
        } finally {
            Telemetry.stop();
        }
        var disabled = Files.createDirectory(root.resolve("disabled"));
        Files.writeString(disabled.resolve("settings.json"), "{\"enabled\":false}");
        Telemetry.start(disabled, "test", "26.3", true);
        require(
                !Telemetry.enabled()
                        && !Files.exists(disabled.resolve("private.key"))
                        && Telemetry.export().isCompletedExceptionally(),
                "disabled");
        Files.writeString(disabled.resolve("settings.json"), "broken");
        Telemetry.start(disabled, "test", "26.3", true);
        require(!Telemetry.enabled(), "broken config isolates logging failure");
        var local = root.resolve("client");
        try (var log = ObservationLog.open(local, "client", "test", "26.3")) {
            require(log != null, "client starts");
            ClientUiObservationChecks.run(
                    (kind, fields) ->
                            log.record(
                                    new ObservationLog.Row(
                                            System.currentTimeMillis(), kind, null, fields)));
            log.record(
                    new ObservationLog.Row(
                            System.currentTimeMillis(),
                            "client_ui_visit",
                            player,
                            new Object[] {"frames", 20}));
            var rows = read(log.export().join(), player);
            require(
                    rows.stream().filter(r -> kind(r, "client_ui_visit")).count() == 2
                            && rows.stream().filter(r -> kind(r, "client_ui_wait")).count() == 1
                            && rows.stream()
                                    .anyMatch(
                                            r -> kind(r, "loss") && r.get("count").getAsLong() == 1)
                            && rows.stream().noneMatch(r -> r.has("player")),
                    "no client identity");
            require(!Files.exists(local.resolve("private.key")), "no client key");
        }
        MarketObservationChecks.run();
        cn.contribution.stock.ProjectRedemptionChecks.run();
        System.out.println(
                "OBSERVATION_PASS privacy, retention, export, wallet, rollback, UI, market");
    }

    private static boolean kind(JsonObject row, String kind) {
        return row.get("kind").getAsString().equals(kind);
    }

    private static List<JsonObject> read(Path path, UUID player) throws IOException {
        List<JsonObject> rows = new ArrayList<>();
        try (var zip = new ZipFile(path.toFile())) {
            require(zip.getEntry("manifest.json") != null, "manifest");
            for (var file : zip.stream().toList()) {
                String name = file.getName();
                require(
                        name.equals("manifest.json")
                                || name.matches("events/[0-9a-f_\\-]+\\.jsonl"),
                        "only generated files");
                try (var input = zip.getInputStream(file)) {
                    String content = new String(input.readAllBytes(), StandardCharsets.UTF_8);
                    for (var forbidden :
                            List.of(
                                    "PrivateName",
                                    "secrets",
                                    "expired data",
                                    player.toString(),
                                    "private.key",
                                    "127.0.0.1",
                                    "raw text"))
                        require(!content.contains(forbidden), "export confidentiality");
                    if (!name.equals("manifest.json"))
                        content.lines()
                                .map(JsonParser::parseString)
                                .map(r -> r.getAsJsonObject())
                                .forEach(rows::add);
                }
            }
        }
        return rows;
    }

    private static void require(boolean condition, String what) {
        if (!condition) throw new AssertionError(what);
    }
}
