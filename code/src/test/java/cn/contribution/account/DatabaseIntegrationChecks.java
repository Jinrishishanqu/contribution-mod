package cn.contribution.account;

import cn.contribution.api.*;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.*;

import net.minecraft.resources.Identifier;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/**
 * Explicit opt-in integration suite. Uses an isolated schema on loopback, never a production
 * database.
 */
public final class DatabaseIntegrationChecks {
    public static void main(String[] args) throws Exception {
        boolean embedded = args.length > 0 && args[0].equals("embedded");
        ServerConfig config = new ServerConfig();
        config.database.mode = embedded ? "embedded" : "mysql";
        config.database.jdbcUrl =
                "jdbc:mysql://127.0.0.1:23306/contribution_test_v2?serverTimezone=UTC";
        config.database.username = "root";
        Path databasePath =
                embedded
                        ? Files.createTempDirectory(Path.of("build"), "embedded-account-")
                                .resolve("contribution")
                        : Path.of("unused-mysql-path");
        try (DatabaseService db = new DatabaseService(config, databasePath)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "migration/startup");
            AccountService accounts = new AccountService(db, "integration");
            UUID player = UUID.randomUUID();
            String name = "T" + player.toString().replace("-", "").substring(0, 15);
            accounts.registerPlayer(player, name).join();
            AccountTarget target = AccountTarget.byUuid(player);
            var credit = request(target, 100, BalanceChangeType.EXTERNAL);
            check(accounts.changeBalance(credit).join().successful(), "credit");
            check(accounts.changeBalance(credit).join().replayed(), "duplicate replay");
            var conflict =
                    new BalanceChangeRequest(
                            credit.idempotencyId(),
                            target,
                            101,
                            credit.type(),
                            credit.source(),
                            credit.reason(),
                            "");
            check(
                    accounts.changeBalance(conflict).join().status()
                            == BalanceChangeStatus.IDEMPOTENCY_CONFLICT,
                    "conflicting ID");
            check(
                    accounts.changeBalance(request(target, -101, BalanceChangeType.EXTERNAL))
                                    .join()
                                    .status()
                            == BalanceChangeStatus.INSUFFICIENT_BALANCE,
                    "insufficient balance");
            check(
                    accounts.historyPage(target, null, 100, 90).join().orElseThrow().rows().size()
                            == 1,
                    "rejections create no transaction");
            check(
                    accounts.changeBalance(request(target, -20, BalanceChangeType.EXTERNAL))
                            .join()
                            .successful(),
                    "spend");
            check(
                    accounts.changeBalance(request(target, 20, BalanceChangeType.REFUND))
                            .join()
                            .successful(),
                    "refund");
            check(
                    accounts.account(AccountTarget.byName(name.toLowerCase(Locale.ROOT)))
                                    .join()
                                    .orElseThrow()
                                    .totalIncome()
                            == 100,
                    "offline name and refund income");
            List<CompletableFuture<BalanceChangeResult>> parallel = new ArrayList<>();
            for (int i = 0; i < 30; i++)
                parallel.add(
                        accounts.changeBalance(request(target, 1, BalanceChangeType.EXTERNAL)));
            for (var result : parallel) check(result.join().successful(), "concurrent credit");
            check(
                    accounts.account(target).join().orElseThrow().balance() == 130,
                    "no lost updates");
            var same = request(target, 7, BalanceChangeType.EXTERNAL);
            parallel.clear();
            for (int i = 0; i < 12; i++) parallel.add(accounts.changeBalance(same));
            for (var result : parallel) check(result.join().successful(), "concurrent duplicate");
            check(
                    accounts.account(target).join().orElseThrow().balance() == 137,
                    "one concurrent application");
            check(
                    accounts.changeBalance(
                                            request(
                                                    target,
                                                    Integer.MAX_VALUE,
                                                    BalanceChangeType.EXTERNAL))
                                    .join()
                                    .status()
                            == BalanceChangeStatus.BALANCE_OVERFLOW,
                    "overflow");
            check(
                    accounts.changeBalance(
                                            request(
                                                    target,
                                                    Integer.MIN_VALUE,
                                                    BalanceChangeType.EXTERNAL))
                                    .join()
                                    .status()
                            == BalanceChangeStatus.INSUFFICIENT_BALANCE,
                    "minimum int");
            db.transaction(
                            connection -> {
                                try (var update =
                                        connection.prepareStatement(
                                                "UPDATE contribution_transaction SET created_at ="
                                                    + " '2020-01-05 12:00:00' WHERE idempotency_id"
                                                    + " = ?")) {
                                    update.setBytes(
                                            1, AccountService.uuidBytes(credit.idempotencyId()));
                                    update.executeUpdate();
                                }
                                TransactionArchive.moveBatch(connection);
                                return null;
                            })
                    .join();
            check(accounts.changeBalance(credit).join().replayed(), "archived idempotency replay");
            check(
                    accounts.changeBalance(conflict).join().status()
                            == BalanceChangeStatus.IDEMPOTENCY_CONFLICT,
                    "archived idempotency conflict");
            check(
                    accounts.historyPage(
                                            target,
                                            null,
                                            20,
                                            365,
                                            HistoryFilter.parse(
                                                    "from=2020-01-01 to=2020-01-31", 365))
                                    .join()
                                    .orElseThrow()
                                    .rows()
                                    .size()
                            == 1,
                    "archive date query");
            check(
                    accounts.historyPage(
                                            target,
                                            null,
                                            20,
                                            365,
                                            HistoryFilter.parse("to=2020-01-31", 365))
                                    .join()
                                    .orElseThrow()
                                    .rows()
                                    .size()
                            == 1,
                    "archive end-only query");
            check(
                    accounts.account(target).join().orElseThrow().balance() == 137,
                    "archive leaves balance unchanged");
            var excludedIncome =
                    new BalanceChangeRequest(
                            UUID.randomUUID(),
                            target,
                            5,
                            BalanceChangeType.EXTERNAL,
                            Identifier.parse("contribution:integration"),
                            "不计收入",
                            "",
                            false);
            check(
                    accounts.changeBalance(excludedIncome).join().successful(),
                    "admin credit without income");
            check(
                    accounts.account(target).join().orElseThrow().totalIncome() == 137,
                    "credit income excluded");
            check(
                    accounts.changeBalance(
                                            new BalanceChangeRequest(
                                                    excludedIncome.idempotencyId(),
                                                    target,
                                                    5,
                                                    excludedIncome.type(),
                                                    excludedIncome.source(),
                                                    excludedIncome.reason(),
                                                    "",
                                                    true))
                                    .join()
                                    .status()
                            == BalanceChangeStatus.IDEMPOTENCY_CONFLICT,
                    "income flag is part of idempotency");
            var reverseIncome =
                    new BalanceChangeRequest(
                            UUID.randomUUID(),
                            target,
                            -5,
                            BalanceChangeType.EXTERNAL,
                            Identifier.parse("contribution:integration"),
                            "冲销收入",
                            "",
                            true);
            check(
                    accounts.changeBalance(reverseIncome).join().successful(),
                    "admin debit with income reversal");
            check(
                    accounts.account(target).join().orElseThrow().totalIncome() == 132,
                    "debit reverses income");
            check(
                    accounts.changeBalance(
                                            new BalanceChangeRequest(
                                                    UUID.randomUUID(),
                                                    target,
                                                    -133,
                                                    BalanceChangeType.EXTERNAL,
                                                    Identifier.parse("contribution:integration"),
                                                    "收入不足",
                                                    "",
                                                    true))
                                    .join()
                                    .status()
                            == BalanceChangeStatus.INSUFFICIENT_BALANCE,
                    "income cannot become negative");
            checkMergedHistory(db, accounts, target);
            System.out.println(
                    (embedded ? "EMBEDDED_" : "MYSQL_")
                            + "DATABASE_INTEGRATION_PASS: migration, balance bounds, refunds,"
                            + " offline queries, concurrent writes, idempotency and archive");
        }
    }

    private static void checkMergedHistory(
            DatabaseService db, AccountService accounts, AccountTarget player) {
        UUID other = UUID.randomUUID();
        accounts.registerPlayer(other, "U" + other.toString().replace("-", "").substring(0, 15))
                .join();
        Identifier source = Identifier.parse("contribution:page_" + other);
        UUID[] ids = new UUID[10];
        for (int i = 0; i < ids.length; i++) {
            var result =
                    accounts.changeBalance(
                                    new BalanceChangeRequest(
                                            UUID.randomUUID(),
                                            i == 9 ? AccountTarget.byUuid(other) : player,
                                            1,
                                            i == 8
                                                    ? BalanceChangeType.REFUND
                                                    : BalanceChangeType.EXTERNAL,
                                            source,
                                            "分页测试",
                                            ""))
                            .join();
            ids[i] = result.transactionId().orElseThrow();
        }
        db.transaction(
                        connection -> {
                            try (var change =
                                    connection.prepareStatement(
                                            "UPDATE contribution_transaction SET created_at=? WHERE"
                                                    + " transaction_id=?")) {
                                for (int i = 0; i < ids.length; i++) {
                                    // Interleave the two tables within one microsecond and insert
                                    // an older
                                    // timestamp with a larger record number than the cursor.
                                    String time =
                                            switch (i) {
                                                case 0 -> "2020-02-01T00:00:00";
                                                case 6 -> "2020-02-01T05:00:00";
                                                case 7 -> "2020-02-02T00:00:00";
                                                default -> "2020-02-01T12:00:00.123456";
                                            };
                                    change.setObject(1, java.time.LocalDateTime.parse(time));
                                    change.setBytes(2, AccountService.uuidBytes(ids[i]));
                                    check(change.executeUpdate() == 1, "history fixture");
                                }
                            }
                            return null;
                        })
                .join();
        archiveRows(db, ids[1], ids[3], ids[5], ids[7], ids[8]);
        HistoryFilter filter =
                HistoryFilter.parse(
                        "from=2020-02-01 to=2020-02-01 type=EXTERNAL server=integration source="
                                + source,
                        365);
        var first = accounts.historyPage(player, null, 2, 365, filter).join().orElseThrow();
        checkPage(first, true, ids[5], ids[4]);
        archiveRows(db, ids[4]); // The visible cursor moved after page one.
        var second =
                accounts.historyPage(player, first.nextCursor().orElseThrow(), 2, 365, filter)
                        .join()
                        .orElseThrow();
        checkPage(second, true, ids[3], ids[2]);
        var third =
                accounts.historyPage(player, second.nextCursor().orElseThrow(), 2, 365, filter)
                        .join()
                        .orElseThrow();
        checkPage(third, true, ids[1], ids[6]);
        checkPage(
                accounts.historyPage(player, third.nextCursor().orElseThrow(), 2, 365, filter)
                        .join()
                        .orElseThrow(),
                false,
                ids[0]);
        var global = accounts.allHistoryPage(null, 4, 365, filter).join();
        checkPage(global, true, ids[9], ids[5], ids[4], ids[3]);
        checkPage(
                accounts.allHistoryPage(global.nextCursor().orElseThrow(), 4, 365, filter).join(),
                false,
                ids[2],
                ids[1],
                ids[6],
                ids[0]);
        for (int i : new int[] {7, 8, 9}) {
            check(
                    !accounts.historyPage(player, ids[i], 2, 365, filter)
                            .join()
                            .orElseThrow()
                            .validCursor(),
                    "cursor outside time, type or player");
        }
        check(
                !accounts.historyPage(player, ids[4], 2, 90).join().orElseThrow().validCursor(),
                "player history cannot use archived cursor");
    }

    private static void checkPage(HistoryPage page, boolean more, UUID... expected) {
        check(
                page.validCursor()
                        && page.hasMore() == more
                        && page.rows().stream()
                                .map(TransactionRecord::transactionId)
                                .toList()
                                .equals(List.of(expected)),
                "merged history order and lookahead");
        check(
                page.nextCursor()
                        .equals(
                                more
                                        ? Optional.of(expected[expected.length - 1])
                                        : Optional.empty()),
                "cursor is last visible row");
    }

    private static void archiveRows(DatabaseService db, UUID... selected) {
        db.transaction(
                        connection -> {
                            try (var copy =
                                            connection.prepareStatement(
                                                    "INSERT INTO contribution_transaction_archive"
                                                        + " SELECT * FROM contribution_transaction"
                                                        + " WHERE transaction_id=?");
                                    var delete =
                                            connection.prepareStatement(
                                                    "DELETE FROM contribution_transaction WHERE"
                                                            + " transaction_id=?")) {
                                for (UUID id : selected) {
                                    byte[] key = AccountService.uuidBytes(id);
                                    copy.setBytes(1, key);
                                    delete.setBytes(1, key);
                                    check(
                                            copy.executeUpdate() == 1
                                                    && delete.executeUpdate() == 1,
                                            "archive fixture");
                                }
                            }
                            return null;
                        })
                .join();
    }

    private static BalanceChangeRequest request(
            AccountTarget target, int amount, BalanceChangeType type) {
        return new BalanceChangeRequest(
                UUID.randomUUID(),
                target,
                amount,
                type,
                Identifier.parse("contribution:integration"),
                "集成测试",
                "");
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
