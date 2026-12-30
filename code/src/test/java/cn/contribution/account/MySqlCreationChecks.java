package cn.contribution.account;

import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;

import java.sql.DriverManager;
import java.util.UUID;

/** Explicit opt-in check of main-server database creation on the project test MySQL. */
public final class MySqlCreationChecks {
    public static void main(String[] args) throws Exception {
        String name =
                "contribution_autocreate_"
                        + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        ServerConfig config = new ServerConfig();
        config.database.mode = "mysql";
        config.database.jdbcUrl = "jdbc:mysql://127.0.0.1:23306/" + name + "?serverTimezone=UTC";
        config.database.username = "root";
        var migrations = java.nio.file.Path.of("src/main/resources/db/migration");
        var expected = new java.util.TreeSet<String>();
        for (var folder : java.util.List.of(migrations, migrations.resolve("mysql"))) {
            try (var files = java.nio.file.Files.newDirectoryStream(folder, "V*.sql")) {
                for (var file : files) expected.add(file.getFileName().toString());
            }
        }
        if (expected.isEmpty()) throw new AssertionError("Missing migration scripts");
        try (var database = new DatabaseService(config)) {
            if (database.start().join() != DatabaseState.AVAILABLE)
                throw new AssertionError("MySQL database auto-creation failed");
            database.transaction(
                            connection -> {
                                try (var query =
                                                connection.prepareStatement(
                                                        "SELECT script,success FROM"
                                                                + " flyway_schema_history");
                                        var rows = query.executeQuery()) {
                                    var applied = new java.util.TreeSet<String>();
                                    while (rows.next()) {
                                        if (!rows.getBoolean(2) || !applied.add(rows.getString(1)))
                                            throw new AssertionError(
                                                    "Invalid migration " + rows.getString(1));
                                    }
                                    if (!applied.equals(expected))
                                        throw new AssertionError(
                                                "Migration history mismatch " + applied);
                                }
                                return null;
                            })
                    .join();
        }
        try (var connection =
                        DriverManager.getConnection(
                                "jdbc:mysql://127.0.0.1:23306/?serverTimezone=UTC", "root", "");
                var statement = connection.createStatement()) {
            statement.execute("DROP DATABASE `" + name + "`");
        }
        System.out.println(
                "MYSQL_AUTO_CREATE_PASS: missing database created, verified "
                        + expected.size()
                        + " migration scripts");
    }
}
