package cn.contribution.database;

import cn.contribution.ContributionMod;
import cn.contribution.config.DatabaseConfig;
import cn.contribution.config.ServerConfig;
import cn.contribution.network.BuildIdentity;
import cn.contribution.telemetry.ServerSamples;
import cn.contribution.telemetry.Telemetry;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import org.flywaydb.core.Flyway;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

public final class DatabaseService implements AutoCloseable {
    private final ServerConfig config;
    private final Path embeddedDatabasePath;
    private final AtomicReference<DatabaseState> state =
            new AtomicReference<>(DatabaseState.UNAVAILABLE);
    private final ThreadPoolExecutor executor;
    private volatile HikariDataSource dataSource;
    private volatile RewardDates rewardDates = RewardDates.STANDARD;

    public RewardDates rewardDates() {
        return rewardDates;
    }

    private CompletableFuture<DatabaseState> startup;

    public DatabaseService(ServerConfig config) {
        this(config, Path.of("contribution-data", "contribution"));
    }

    public DatabaseService(ServerConfig config, Path embeddedDatabasePath) {
        this.config = Objects.requireNonNull(config, "config");
        this.embeddedDatabasePath =
                Objects.requireNonNull(embeddedDatabasePath, "embeddedDatabasePath")
                        .toAbsolutePath()
                        .normalize();
        this.executor =
                new ThreadPoolExecutor(
                        config.databaseThreads,
                        config.databaseThreads,
                        0L,
                        TimeUnit.MILLISECONDS,
                        new ArrayBlockingQueue<>(config.databaseQueueCapacity),
                        new DatabaseThreadFactory(),
                        new RejectTask());
    }

    public synchronized CompletableFuture<DatabaseState> start() {
        if (state.get() == DatabaseState.STOPPED || state.get() == DatabaseState.AVAILABLE) {
            return CompletableFuture.completedFuture(state.get());
        }
        if (state.get() == DatabaseState.STARTING) return startup;
        state.set(DatabaseState.STARTING);
        startup =
                execute(
                        () -> {
                            HikariDataSource newDataSource = null;
                            try {
                                if (embedded())
                                    Files.createDirectories(embeddedDatabasePath.getParent());
                                newDataSource =
                                        new HikariDataSource(createPoolConfig(config.database));
                                // Flyway may hold its metadata connection while opening the
                                // migration connection. Do not permanently expand a one-slot pool.
                                if (config.database.maximumPoolSize == 1)
                                    newDataSource.getHikariConfigMXBean().setMaximumPoolSize(2);
                                migrateOrValidate(newDataSource);
                                if (config.database.maximumPoolSize == 1) {
                                    newDataSource.getHikariConfigMXBean().setMaximumPoolSize(1);
                                    newDataSource.getHikariPoolMXBean().softEvictConnections();
                                }
                                if (embedded()) {
                                    try (var connection = newDataSource.getConnection()) {
                                        rewardDates = RewardDates.embedded(connection);
                                    }
                                }
                                HikariDataSource previous;
                                synchronized (this) {
                                    if (state.get() == DatabaseState.STOPPED) {
                                        previous = newDataSource;
                                    } else {
                                        previous = dataSource;
                                        dataSource = newDataSource;
                                        state.set(DatabaseState.AVAILABLE);
                                    }
                                }
                                // Pool shutdown can wait on I/O. Keep it outside the lifecycle
                                // lock.
                                if (previous != null) closePool(previous);
                                if (state.get() == DatabaseState.STOPPED)
                                    return DatabaseState.STOPPED;
                                ContributionMod.LOGGER.info(
                                        "Database is available for server_id={}", config.serverId);
                            } catch (RuntimeException | IOException | SQLException exception) {
                                if (newDataSource != null) {
                                    closePool(newDataSource);
                                }
                                state.compareAndSet(
                                        DatabaseState.STARTING, DatabaseState.UNAVAILABLE);
                                ContributionMod.LOGGER.error(
                                        "Database startup failed for server_id={}; economic writes"
                                                + " remain disabled",
                                        config.serverId,
                                        exception);
                            }
                            return state.get();
                        });
        startup.whenComplete(
                (result, failure) -> {
                    if (failure != null)
                        state.compareAndSet(DatabaseState.STARTING, DatabaseState.UNAVAILABLE);
                });
        return startup;
    }

    public DatabaseState state() {
        return state.get();
    }

    /** Approximate gauges sampled once per reporting window, never used to admit work. */
    public record Load(int active, int queued) {}

    public Load load() {
        return new Load(executor.getActiveCount(), executor.getQueue().size());
    }

    public boolean usesEmbeddedDatabase() {
        return embedded();
    }

    public <T> CompletableFuture<T> read(Function<Connection, T> operation) {
        return submit(operation::apply, false);
    }

    public <T> CompletableFuture<T> transaction(SqlOperation<T> operation) {
        return submit(operation, true);
    }

    private <T> CompletableFuture<T> submit(SqlOperation<T> operation, boolean transactional) {
        HikariDataSource source = dataSource;
        if (source == null || state.get() != DatabaseState.AVAILABLE || source != dataSource) {
            return CompletableFuture.failedFuture(
                    new DatabaseUnavailableException("Database is not available"));
        }
        return execute(() -> runOperation(source, operation, transactional));
    }

    <T> T runOperation(HikariDataSource source, SqlOperation<T> operation, boolean transactional) {
        T result = null;
        boolean committed = false;
        try (Connection connection = source.getConnection()) {
            if (!transactional) return operation.apply(connection);
            // The pool restores auto-commit on return. Toggling it ourselves after a failed
            // rollback can commit the very transaction we are trying to discard.
            connection.setAutoCommit(false);
            boolean observing = Telemetry.enabled();
            if (observing) Telemetry.beginTransaction();
            try {
                result = operation.apply(connection);
                connection.commit();
                committed = true;
            } catch (Throwable failure) {
                try {
                    connection.rollback();
                } catch (SQLException | RuntimeException rollback) {
                    if (failure != rollback) failure.addSuppressed(rollback);
                    markUnavailableOnConnectionFailure(source, rollback);
                    try {
                        source.evictConnection(connection);
                    } catch (RuntimeException eviction) {
                        if (eviction != failure) failure.addSuppressed(eviction);
                    }
                }
                throw failure;
            } finally {
                if (observing) {
                    try {
                        Telemetry.endTransaction(committed);
                    } catch (RuntimeException failure) {
                        ContributionMod.LOGGER.warn(
                                "Cannot deliver transaction observations", failure);
                    }
                }
            }
        } catch (Exception failure) {
            markUnavailableOnConnectionFailure(source, failure);
            if (committed) {
                // Never tell a caller to repeat a confirmed write when returning the lease failed.
                ContributionMod.LOGGER.warn("Connection cleanup failed after commit", failure);
                return result;
            }
            if (failure instanceof DatabaseUnavailableException unavailable) throw unavailable;
            throw new DatabaseUnavailableException(
                    transactional ? "Database transaction failed" : "Database operation failed",
                    failure);
        }
        return result;
    }

    private void markUnavailableOnConnectionFailure(HikariDataSource source, Throwable failure) {
        // Services may translate SQL exceptions. Constraint violations, deadlocks and a busy
        // pool are not by themselves evidence of lost connectivity.
        for (int i = 0; failure != null && i < 16; i++, failure = failure.getCause()) {
            if (failure instanceof SQLException sql
                    && sql.getSQLState() != null
                    && sql.getSQLState().startsWith("08")) {
                synchronized (this) {
                    if (dataSource == source)
                        state.compareAndSet(DatabaseState.AVAILABLE, DatabaseState.UNAVAILABLE);
                }
                return;
            }
        }
    }

    private static void closePool(HikariDataSource source) {
        try {
            source.close();
        } catch (RuntimeException failure) {
            ContributionMod.LOGGER.warn("Database pool shutdown failed", failure);
        }
    }

    private HikariConfig createPoolConfig(DatabaseConfig database) {
        HikariConfig pool = new HikariConfig();
        pool.setPoolName("contribution-" + config.serverId);
        pool.setJdbcUrl(
                embedded()
                        ? "jdbc:h2:file:"
                                + embeddedDatabasePath.toString().replace('\\', '/')
                                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_ON_EXIT=FALSE"
                        : database.jdbcUrl);
        pool.setUsername(embedded() ? "sa" : database.username);
        pool.setPassword(embedded() ? "" : database.password);
        pool.setDriverClassName(embedded() ? "org.h2.Driver" : "com.mysql.cj.jdbc.Driver");
        if (!embedded() && config.mainServer) {
            pool.addDataSourceProperty("createDatabaseIfNotExist", "true");
        }
        pool.setConnectionInitSql(embedded() ? "SET TIME ZONE 'UTC'" : "SET time_zone = '+00:00'");
        pool.setMaximumPoolSize(database.maximumPoolSize);
        pool.setMinimumIdle(database.minimumIdle);
        pool.setConnectionTimeout(database.connectionTimeoutMs);
        pool.setValidationTimeout(database.validationTimeoutMs);
        pool.setMaxLifetime(database.maxLifetimeMs);
        pool.setKeepaliveTime(database.keepaliveTimeMs);
        pool.setAutoCommit(true);
        pool.setInitializationFailTimeout(1);
        return pool;
    }

    private void migrateOrValidate(HikariDataSource source) {
        Flyway flyway =
                Flyway.configure(DatabaseService.class.getClassLoader())
                        .dataSource(source)
                        .locations(
                                embedded()
                                        ? "classpath:db/migration/h2"
                                        : "classpath:db/migration/mysql")
                        .validateMigrationNaming(true)
                        .load();
        if (embedded() || config.mainServer) {
            flyway.migrate();
        } else {
            flyway.validate();
        }
        var current = flyway.info().current();
        if (current == null
                || !Integer.toString(BuildIdentity.SCHEMA)
                        .equals(current.getVersion().getVersion()))
            throw new IllegalStateException(
                    "Database version mismatch. Expected V"
                            + BuildIdentity.SCHEMA
                            + "; check the primary server and release bundle.");
        try (var connection = source.getConnection();
                var q =
                        connection.prepareStatement(
                                """
                                INSERT INTO contribution_node_build(node_id,build_id,schema_level,main_node,registered_at) VALUES(?,?,?,?,CURRENT_TIMESTAMP(6))
                                ON DUPLICATE KEY UPDATE build_id=?,schema_level=?,main_node=?,registered_at=CURRENT_TIMESTAMP(6)
                                """)) {
            cn.contribution.landmark.MaterialIndex.initialize(
                    connection, embedded() || config.mainServer);
            q.setString(1, config.serverId);
            for (int k : new int[] {2, 5}) {
                q.setString(k, BuildIdentity.ID);
                q.setInt(k + 1, BuildIdentity.SCHEMA);
                q.setBoolean(k + 2, config.mainServer);
            }
            q.executeUpdate();
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException("Could not register build", e);
        }
    }

    public String nodeId() {
        return config.serverId;
    }

    private boolean embedded() {
        return "embedded".equals(config.database.mode);
    }

    @Override
    public void close() {
        HikariDataSource source;
        synchronized (this) {
            if (state.get() == DatabaseState.STOPPED) return;
            state.set(DatabaseState.STOPPED);
            source = dataSource;
            dataSource = null;
            executor.shutdown();
        }
        try {
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                cancelQueuedTasks();
            }
        } catch (InterruptedException exception) {
            cancelQueuedTasks();
            Thread.currentThread().interrupt();
        } finally {
            if (source != null) source.close();
        }
    }

    /** Every accepted task owns its completion, including tasks removed during shutdown. */
    private <T> CompletableFuture<T> execute(java.util.concurrent.Callable<T> operation) {
        DatabaseTask<T> task = new DatabaseTask<>(operation);
        try {
            executor.execute(task);
        } catch (RejectedExecutionException exception) {
            ServerSamples.rejected();
            task.result.completeExceptionally(
                    new DatabaseUnavailableException(
                            "Database task queue is full or stopped", exception));
        }
        return task.result;
    }

    private void cancelQueuedTasks() {
        for (Runnable task : executor.shutdownNow()) {
            if (task instanceof DatabaseTask<?> databaseTask) {
                databaseTask.result.completeExceptionally(
                        new DatabaseUnavailableException("Database stopped before task execution"));
            }
        }
    }

    private static final class DatabaseTask<T> implements Runnable {
        private final java.util.concurrent.Callable<T> operation;
        private final long queued = Telemetry.enabled() ? System.nanoTime() : 0;
        private final CompletableFuture<T> result = new CompletableFuture<>();

        private DatabaseTask(java.util.concurrent.Callable<T> operation) {
            this.operation = operation;
        }

        @Override
        public void run() {
            long began = queued == 0 ? 0 : System.nanoTime();
            try {
                T value = operation.call();
                ServerSamples.databaseTask(queued, began, false);
                result.complete(value);
            } catch (Throwable failure) {
                ServerSamples.databaseTask(queued, began, true);
                result.completeExceptionally(failure);
            }
        }
    }

    @FunctionalInterface
    public interface SqlOperation<T> {
        T apply(Connection connection) throws Exception;
    }

    private static final class DatabaseThreadFactory implements ThreadFactory {
        private final AtomicInteger sequence = new AtomicInteger();

        @Override
        public Thread newThread(Runnable task) {
            Thread thread = new Thread(task, "contribution-db-" + sequence.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        }
    }

    private static final class RejectTask implements RejectedExecutionHandler {
        @Override
        public void rejectedExecution(Runnable task, ThreadPoolExecutor executor) {
            throw new RejectedExecutionException("Database task queue is full");
        }
    }
}
