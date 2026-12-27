package cn.contribution.raid;

import cn.contribution.config.ServerConfig;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;

/**
 * A save opts in explicitly. Folder names, translations and client settings never select gameplay.
 */
public record RaidWorld(boolean raid, Path ledger) {
    private static JsonObject read(Path data) throws IOException {
        Path path = data.resolve("gameplay.json");
        if (Files.notExists(path)) return null;
        if (!Files.isRegularFile(path) || Files.size(path) > 1024)
            throw new IOException("Invalid gameplay.json");
        try (var reader = Files.newBufferedReader(path)) {
            var settings = JsonParser.parseReader(reader).getAsJsonObject();
            if (!Set.of("mode", "localPair").containsAll(settings.keySet())
                    || !Set.of("raid", "survival").contains(string(settings.get("mode"))))
                throw new IllegalArgumentException("Expected mode raid or survival");
            if (settings.has("localPair")) {
                String group = string(settings.get("localPair"));
                if (!UUID.fromString(group).toString().equals(group))
                    throw new IllegalArgumentException("Invalid localPair identifier");
            }
            return settings;
        } catch (IllegalStateException | JsonParseException e) {
            throw new IOException("Invalid world/contribution/gameplay.json", e);
        }
    }

    /** Called once during createLevels, before Fabric SERVER_STARTED. Does not write the save. */
    public static boolean raidMarker(Path data) {
        try {
            var settings = read(data);
            return settings != null && string(settings.get("mode")).equals("raid");
        } catch (IllegalArgumentException | IOException invalid) {
            // Startup reports invalid configuration through resolve(). Never filter a malformed
            // save.
            return false;
        }
    }

    public static RaidWorld resolve(Path data, Path game, boolean dedicated, ServerConfig config)
            throws IOException {
        Path local = data.resolve("contribution");
        var settings = read(data);
        if (settings == null) return new RaidWorld(false, local);
        boolean raid = string(settings.get("mode")).equals("raid");
        boolean embedded = "embedded".equals(config.database.mode);
        if (settings.has("localPair")) {
            if (dedicated || !embedded)
                throw new IllegalArgumentException(
                        "localPair requires two singleplayer saves using embedded storage");
            String group = string(settings.get("localPair"));
            // This path is controlled by the local game instance, never supplied by the save.
            local = game.resolve("contribution-pairs").resolve(group).resolve("contribution");
        }
        if (raid) {
            if (embedded) {
                config.serverId = "raid";
                config.mainServer = false;
                config.statisticsServers = new String[] {"survival"};
            } else if (config.mainServer
                    || Arrays.asList(config.statisticsServers).contains(config.serverId)) {
                throw new IllegalArgumentException(
                        "A MySQL raid backend must be secondary and excluded from"
                                + " statisticsServers");
            }
            config.raidWorld = true;
        }
        return new RaidWorld(raid, local);
    }

    private static String string(JsonElement e) {
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString())
            throw new IllegalArgumentException("Expected a string in gameplay.json");
        return e.getAsString();
    }
}
