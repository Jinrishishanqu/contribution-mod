package cn.contribution.chronicle;

import cn.contribution.account.*;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.*;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

public final class ChronicleChecks {
    private static void check(boolean b, String label) {
        if (!b) throw new AssertionError(label);
    }

    public static void main(String[] args) throws Exception {
        var cfg = new ServerConfig();
        cfg.database.mode = "embedded";
        cfg.databaseThreads = 3;
        var file =
                Files.createTempDirectory(Path.of("build"), "chronicle-").resolve("contribution");
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), nonce = UUID.randomUUID();
        long event;
        try (var db = new DatabaseService(cfg, file)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "startup");
            var accounts = new AccountService(db, cfg.serverId);
            accounts.registerPlayer(a, "Reader").join();
            accounts.registerPlayer(b, "Visitor").join();
            var one = new ChronicleService(db, cfg);
            var two = new ChronicleService(db, cfg);
            String raw = "2026-01-31|新车站|Reader,Visitor,reader|0|正式开放";
            var left = one.save("Editor", 0, 0, nonce, raw);
            var right = two.save("Editor", 0, 0, nonce, raw);
            CompletableFuture.allOf(left, right).join();
            event = left.join().id();
            check(event > 0 && event == right.join().id(), "idempotent manual archive");
            var row = one.get(event, false).join();
            check(
                    row.guests().size() == 2 && row.date().equals("2026-01-31"),
                    "distinct signatures and zone");
            check(two.feed(a, "tickets", 1, null).join().rows().size() == 1, "ticket");
            check(two.feed(b, "tickets", 1, "Reader").join().rows().isEmpty(), "privacy");
            check(
                    one.save("Editor", 0, 0, UUID.randomUUID(), "2026-02-30|bad|Visitor|0|x")
                                    .join()
                                    .id()
                            == 0,
                    "invalid date");
            check(
                    one.save("Editor", 0, 0, UUID.randomUUID(), raw.replace("|0|", "|999|"))
                                    .join()
                                    .id()
                            == 0,
                    "unknown landmark");
            check(
                    one.save("Editor", 0, 0, UUID.randomUUID(), raw.replace("Reader", "Unknown"))
                                    .join()
                                    .id()
                            == 0,
                    "missing participant");
            var v = row.revision();
            one.save(
                            "Editor",
                            event,
                            v,
                            UUID.randomUUID(),
                            raw.replace("Reader,Visitor,reader", "Reader"))
                    .join();
            two.save("Editor", event, v, UUID.randomUUID(), raw).join();
            check(one.get(event, false).join().guests().size() == 1, "stale revision");
            one.visibility(event, v + 1, true).join();
            check(
                    two.get(event, false).join() == null
                            && two.feed(a, "tickets", 1, null).join().rows().isEmpty(),
                    "hide");
            two.visibility(event, v + 2, false).join();
            check(one.get(event, false).join() != null, "restore");
            db.transaction(
                            c -> {
                                try (var q =
                                        c.prepareStatement(
                                                "UPDATE contribution_account SET total_income=10000"
                                                        + " WHERE player_uuid=?")) {
                                    q.setBytes(1, AccountService.uuidBytes(a));
                                    q.executeUpdate();
                                }
                                ChronicleService.challenge(c, 1200, "铁路", 5000);
                                ChronicleService.challenge(c, 1200, "铁路", 6000);
                                return null;
                            })
                    .join();
            CompletableFuture.allOf(one.scan(), two.scan()).join();
            check(
                    one.feed(a, "milestone", 1, null).join().rows().size() == 1
                            && one.feed(a, "challenge", 1, null).join().rows().size() == 1,
                    "stable milestone keys");
        }
        try (var db = new DatabaseService(cfg, file)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "restart");
            check(
                    new ChronicleService(db, cfg)
                            .get(event, false)
                            .join()
                            .guests()
                            .equals(List.of("Reader")),
                    "receipt after restart");
        }
        System.out.println("CHRONICLE_PASS");
    }
}
