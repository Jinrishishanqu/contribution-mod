package cn.contribution.raid;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.zip.ZipInputStream;

import javax.imageio.ImageIO;

/** Validate the exact resources used by an unmodified 26.3 client against the server rules. */
public final class RaidArtChecks {
    private static final String ART = "assets/contribution/";
    private final Map<String, byte[]> pack = new HashMap<>();

    private void load() throws IOException {
        try (var zip =
                new ZipInputStream(
                        Objects.requireNonNull(
                                getClass()
                                        .getResourceAsStream(
                                                "/contribution-packs/items-resource-pack.zip")))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                var file = entry.getName();
                if (!entry.isDirectory()
                        && (file.contains("/item/raid/")
                                || file.startsWith("assets/minecraft/items/")
                                || file.equals(ART + "raid-art.json"))) {
                    if (pack.put(file, zip.readAllBytes()) != null) throw new AssertionError(file);
                }
            }
        }
        for (var entry : pack.entrySet()) {
            try (var path = getClass().getResourceAsStream("/" + entry.getKey())) {
                if (path == null || !Arrays.equals(path.readAllBytes(), entry.getValue()))
                    throw new AssertionError(
                            "Different resources in pack and JAR: " + entry.getKey());
            }
        }
    }

    private JsonObject json(String file) {
        return JsonParser.parseString(
                        new String(
                                Objects.requireNonNull(pack.get(file), file),
                                StandardCharsets.UTF_8))
                .getAsJsonObject();
    }

    private void selector(String base, String key) throws IOException {
        String file = "assets/minecraft/items/" + base + ".json";
        var selector = json(file).getAsJsonObject("model");
        if (!selector.get("property").getAsString().equals("minecraft:custom_model_data")
                || selector.get("index").getAsInt() != 0) throw new AssertionError(file);
        // Ordinary untagged items must render exactly like the local Minecraft version.
        var entries = getClass().getClassLoader().getResources(file);
        boolean found = false;
        while (entries.hasMoreElements()) {
            try (var stream = entries.nextElement().openStream()) {
                var vanilla =
                        JsonParser.parseString(
                                        new String(stream.readAllBytes(), StandardCharsets.UTF_8))
                                .getAsJsonObject();
                if (vanilla.size() == 1 && vanilla.get("model").equals(selector.get("fallback")))
                    found = true;
            }
        }
        if (!found) throw new AssertionError("Missing original fallback " + file);
        int matches = 0;
        for (var raw : selector.getAsJsonArray("cases")) {
            var entry = raw.getAsJsonObject();
            if (!entry.get("when").getAsString().equals("contribution:raid/" + key)) continue;
            if (!entry.getAsJsonObject("model")
                    .get("model")
                    .getAsString()
                    .equals("contribution:item/raid/" + key)) throw new AssertionError(key);
            matches++;
        }
        if (matches != 1) throw new AssertionError(key);
    }

    private static void texels(String key, JsonObject model, BufferedImage image) {
        if (image.getWidth() != 64 || image.getHeight() != 64) throw new AssertionError(key);
        for (var entry : model.getAsJsonArray("elements")) {
            var part = entry.getAsJsonObject();
            var from = part.getAsJsonArray("from");
            var to = part.getAsJsonArray("to");
            int x = to.get(0).getAsInt() - from.get(0).getAsInt();
            int y = to.get(1).getAsInt() - from.get(1).getAsInt();
            int z = to.get(2).getAsInt() - from.get(2).getAsInt();
            for (var face : part.getAsJsonObject("faces").entrySet()) {
                var uv = face.getValue().getAsJsonObject().getAsJsonArray("uv");
                int w =
                        switch (face.getKey()) {
                            case "west", "east" -> z;
                            default -> x;
                        };
                int h =
                        switch (face.getKey()) {
                            case "up", "down" -> z;
                            default -> y;
                        };
                if (Math.abs(uv.get(2).getAsFloat() - uv.get(0).getAsFloat()) * 4 != w
                        || Math.abs(uv.get(3).getAsFloat() - uv.get(1).getAsFloat()) * 4 != h)
                    throw new AssertionError("Inconsistent texel density: " + key);
            }
        }
    }

    private static void footprint(String key, BufferedImage image) {
        var shape =
                key.equals("tell_ice")
                        ? RaidStrike.Shape.MARK
                        : RaidStrike.Shape.valueOf(key.substring(5).toUpperCase(Locale.ROOT));
        var strike =
                Arrays.stream(RaidStrike.values())
                        .filter(s -> s.shape == shape)
                        .findFirst()
                        .orElseThrow();
        var aim = strike.aim(51, 81, 26, 51, 29);
        if (image.getWidth() != 128 || image.getHeight() != 128) throw new AssertionError(key);
        int count = 0;
        for (int i = 0; i < 128; i++)
            for (int j = 0; j < 128; j++) {
                // On the top face, the item renderer flips both X and Z.
                double x = aim.x() + (63.5 - i) / 8;
                double z = aim.z() + aim.centerOffset() + (63.5 - j) / 8;
                boolean hits = aim.hits(x, 81, z);
                boolean drawn = image.getRGB(i, j) >>> 24 != 0;
                boolean rim =
                        hits
                                && (!aim.hits(x + .125, 81, z)
                                        || !aim.hits(x - .125, 81, z)
                                        || !aim.hits(x, 81, z + .125)
                                        || !aim.hits(x, 81, z - .125));
                if (drawn && !hits || rim && !drawn)
                    throw new AssertionError("Unsafe projection " + key + " " + i + "," + j);
                if (drawn) count++;
            }
        if (count < 100) throw new AssertionError(key);
    }

    private void verify() throws IOException {
        var keys = new HashSet<String>();
        var index =
                JsonParser.parseString(
                                new String(pack.get(ART + "raid-art.json"), StandardCharsets.UTF_8))
                        .getAsJsonArray();
        int clips = 0, meshes = 0, fields = 0, sprites = 0;
        for (var entry : index) {
            var key = entry.getAsJsonObject().get("key").getAsString();
            if (!keys.add(key)) throw new AssertionError(key);
            selector(entry.getAsJsonObject().get("base").getAsString(), key);
            var model = json(ART + "models/item/raid/" + key + ".json");
            var file = ART + "textures/item/raid/" + key + ".png";
            var image =
                    ImageIO.read(
                            new ByteArrayInputStream(Objects.requireNonNull(pack.get(file), file)));
            if (key.startsWith("tell_")) {
                footprint(key, image);
                fields++;
            } else if (model.has("elements")) {
                texels(key, model, image);
                meshes++;
            } else {
                boolean animated = pack.containsKey(file + ".mcmeta");
                if (animated) {
                    clips++;
                    if (json(file + ".mcmeta")
                                    .getAsJsonObject("animation")
                                    .get("frametime")
                                    .getAsInt()
                            <= 0) throw new AssertionError(key);
                }
                if (image.getWidth() != 16 || image.getHeight() != (animated ? 64 : 16))
                    throw new AssertionError(key);
                sprites++;
            }
        }
        for (var enemy : RaidThreat.values()) {
            String id = enemy.theme.name().toLowerCase(Locale.ROOT);
            if (!keys.contains((enemy.boss() ? "mask_" : "visor_") + id)
                    || !keys.contains("crest_" + id + "_left")
                    || !keys.contains("crest_" + id + "_right")) throw new AssertionError(id);
        }
        if (meshes < 38 || fields != 8 || sprites < 24 || clips < 13)
            throw new AssertionError(keys);
        System.out.printf(
                "Raid art: %d meshes, %d sprites (%d animated), %d footprints, vanilla and modded"
                        + " parity%n",
                meshes, sprites, clips, fields);
    }

    public static void main(String[] args) throws IOException {
        var checks = new RaidArtChecks();
        checks.load();
        checks.verify();
    }
}
