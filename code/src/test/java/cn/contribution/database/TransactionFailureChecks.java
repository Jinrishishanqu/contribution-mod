package cn.contribution.database;

import com.zaxxer.hikari.HikariDataSource;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Faults which cannot be reliably triggered by disconnecting a live server during a commit. */
final class TransactionFailureChecks {
    private static final class FaultPool extends HikariDataSource {
        final List<String> calls = new ArrayList<>();
        String fault;
        boolean evicted;

        @Override
        public void evictConnection(Connection lease) {
            evicted = true;
        }

        @Override
        public Connection getConnection() {
            return (Connection)
                    Proxy.newProxyInstance(
                            getClass().getClassLoader(),
                            new Class<?>[] {Connection.class},
                            (proxy, method, args) -> {
                                String name = method.getName();
                                calls.add(name);
                                if (name.equals("setAutoCommit") && (boolean) args[0])
                                    throw new AssertionError("Unexpected auto-commit restoration");
                                if (name.equals(fault)) throw new SQLException(name, "08006");
                                return null;
                            });
        }
    }

    static void check(DatabaseService db) throws Exception {
        try (var pool = new FaultPool()) {
            var original = new SQLException("constraint", "23000");
            pool.fault = "rollback";
            try {
                db.runOperation(
                        pool,
                        c -> {
                            throw original;
                        },
                        true);
                throw new AssertionError("rollback failure lost");
            } catch (DatabaseUnavailableException expected) {
                require(
                        expected.getCause() == original
                                && original.getSuppressed().length == 1
                                && original.getSuppressed()[0].getMessage().equals("rollback"),
                        "primary and rollback faults");
                require(
                        pool.evicted
                                && pool.calls.equals(List.of("setAutoCommit", "rollback", "close")),
                        "discard dirty connection");
            }
            pool.calls.clear();
            pool.fault = "commit";
            try {
                db.runOperation(pool, c -> 1, true);
                throw new AssertionError("commit failure lost");
            } catch (DatabaseUnavailableException expected) {
                require(
                        pool.calls.equals(List.of("setAutoCommit", "commit", "rollback", "close")),
                        "ambiguous commit never retried");
            }
            pool.calls.clear();
            pool.fault = "close";
            require(
                    db.runOperation(pool, c -> 17, true) == 17
                            && pool.calls.equals(List.of("setAutoCommit", "commit", "close")),
                    "post-commit cleanup must not fail an acknowledged write");
            require(
                    db.state() == DatabaseState.AVAILABLE,
                    "a retired source cannot disable the replacement");
        }
        for (var state : List.of("23000", "40001", "08006")) {
            var failure = new IllegalStateException(new SQLException("fixture", state));
            var result =
                    db.read(
                            c -> {
                                throw failure;
                            });
            require(
                    result.handle((value, error) -> error.getCause() == failure).join(),
                    "translated error preserved");
            require(
                    db.state()
                            == (state.equals("08006")
                                    ? DatabaseState.UNAVAILABLE
                                    : DatabaseState.AVAILABLE),
                    "only connection errors disable the active pool");
        }
        require(db.start().join() == DatabaseState.AVAILABLE, "reconnect");
        db.transaction(
                        c -> {
                            require(!c.getAutoCommit(), "transaction active");
                            return null;
                        })
                .join();
        require(
                db.read(
                                c -> {
                                    try {
                                        return c.getAutoCommit();
                                    } catch (SQLException ex) {
                                        throw new IllegalStateException(ex);
                                    }
                                })
                        .join(),
                "pooled connection returned clean");
    }

    private static void require(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }
}
