package cn.contribution.raid;

import cn.contribution.config.ServerConfig;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

public final class RaidWorldChecks {
    public static void main(String[] args) throws Exception {
        var game = Files.createTempDirectory(Path.of("build"), "raid-world-");
        var data = Files.createDirectories(game.resolve("搜打撤/contribution"));
        var marker = data.resolve("gameplay.json");
        var config = new ServerConfig();
        var standard = RaidWorld.resolve(data, game, false, config);
        check(
                !standard.raid()
                        && standard.ledger().equals(data.resolve("contribution"))
                        && config.mainServer,
                "existing world");
        var pair = UUID.randomUUID();
        Files.writeString(marker, "{\"mode\":\"raid\",\"localPair\":\"" + pair + "\"}");
        check(RaidWorld.raidMarker(data), "read marker before level creation");
        var raid = RaidWorld.resolve(data, game, false, config);
        check(raid.raid() && !config.mainServer && config.raidWorld, "isolated raid");
        var other = Files.createDirectories(game.resolve("生电/contribution"));
        Files.writeString(
                other.resolve("gameplay.json"),
                "{\"mode\":\"survival\",\"localPair\":\"" + pair + "\"}");
        var next = new ServerConfig();
        var play = RaidWorld.resolve(other, game, false, next);
        check(
                !play.raid()
                        && play.ledger().equals(raid.ledger())
                        && next.mainServer
                        && !next.raidWorld,
                "paired saves");
        invalid(data, game, next, true);
        Files.writeString(marker, "{\"mode\":\"raid\",\"localPair\":\"../shared\"}");
        check(!RaidWorld.raidMarker(data), "ignore malformed marker");
        invalid(data, game, next, false);
        Files.writeString(marker, "{\"mode\":\"raid\"}");
        next.database.mode = "mysql";
        invalid(data, game, next, true);
        next.mainServer = false;
        invalid(data, game, next, true);
        next.serverId = "raid";
        check(RaidWorld.resolve(data, game, true, next).raid(), "valid secondary");
        System.out.println(
                "RAID_WORLD_PASS: explicit marker, paired saves, default untouched, invalid"
                        + " settings rejected");
    }

    private static void invalid(Path dir, Path root, ServerConfig config, boolean dedicated)
            throws Exception {
        try {
            RaidWorld.resolve(dir, root, dedicated, config);
            throw new AssertionError("unsafe world accepted");
        } catch (IllegalArgumentException expected) {
        }
    }

    private static void check(boolean v, String s) {
        if (!v) throw new AssertionError(s);
    }
}
