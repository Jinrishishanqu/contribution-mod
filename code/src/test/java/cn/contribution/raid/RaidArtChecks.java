package cn.contribution.raid;

import cn.contribution.text.DisplayText;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.network.chat.contents.TranslatableContents;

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
import java.util.Set;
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
                                || file.startsWith(ART + "equipment/raid/")
                                || file.startsWith(ART + "textures/entity/equipment/humanoid/raid/")
                                || file.equals(ART + "lang/zh_cn.json")
                                || file.equals(ART + "raid-art.json")
                                || file.equals(ART + "raid-rigs.json"))) {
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

    private final Map<String, JsonObject> selectors = new HashMap<>();

    private JsonObject selectorDefinition(String file) throws IOException {
        var prior = selectors.get(file);
        if (prior != null) return prior;
        var selector = json(file).getAsJsonObject("model");
        if (!selector.get("property").getAsString().equals("minecraft:custom_model_data")
                || selector.get("index").getAsInt() != 0) throw new AssertionError(file);
        boolean found = false;
        var entries = getClass().getClassLoader().getResources(file);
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
        selectors.put(file, selector);
        return selector;
    }

    private void selector(String base, String key) throws IOException {
        String file = "assets/minecraft/items/" + base + ".json";
        var selector = selectorDefinition(file);
        int matches = 0;
        for (var raw : selector.getAsJsonArray("cases")) {
            var entry = raw.getAsJsonObject();
            if (!entry.get("when").getAsString().equals("contribution:raid/" + key)) continue;
            var selected = entry.getAsJsonObject("model");
            var leaves = new HashSet<String>();
            collectModels(selected, leaves);
            if (!leaves.contains(key)) throw new AssertionError("Missing resting model " + key);
            if (base.equals("bow") || base.equals("crossbow")) {
                // All unmarked draw and charge switches stay in place, even firework bolts.
                var expected =
                        selector.getAsJsonObject("fallback")
                                .toString()
                                .replace("minecraft:item/" + base, "contribution:item/raid/" + key);
                if (!JsonParser.parseString(expected).equals(selected)
                        || leaves.size() != (base.equals("bow") ? 4 : 6))
                    throw new AssertionError("Wrong ranged states " + key);
                distinctFrames(leaves);
            } else if (key.equals("guide")) {
                var steps = selected.getAsJsonArray("entries");
                if (leaves.size() != 32
                        || steps.size() != 33
                        || !selected.get("target").getAsString().equals("lodestone")
                        || selected.get("scale").getAsInt() != 32) throw new AssertionError(key);
                for (int i = 0; i < steps.size(); i++) {
                    var step = steps.get(i).getAsJsonObject();
                    String id = "contribution:item/raid/guide" + (i % 32 == 0 ? "" : "_" + i);
                    if (step.get("threshold").getAsDouble() != Math.max(0, i - 0.5)
                            || !step.getAsJsonObject("model").get("model").getAsString().equals(id))
                        throw new AssertionError("Bad bearing " + i);
                }
                distinctFrames(leaves);
            } else if (leaves.size() != 1) throw new AssertionError(key);
            matches++;
        }
        if (matches != 1) throw new AssertionError(key);
    }

    private static void collectModels(JsonElement element, Set<String> leaves) {
        if (element.isJsonArray()) {
            for (var child : element.getAsJsonArray()) collectModels(child, leaves);
        } else if (element.isJsonObject()) {
            for (var child : element.getAsJsonObject().entrySet()) {
                if (child.getKey().equals("model") && child.getValue().isJsonPrimitive()) {
                    String reference = child.getValue().getAsString();
                    String prefix = "contribution:item/raid/";
                    if (!reference.startsWith(prefix)) throw new AssertionError(reference);
                    leaves.add(reference.substring(prefix.length()));
                } else collectModels(child.getValue(), leaves);
            }
        }
    }

    private void distinctFrames(Set<String> frames) throws IOException {
        var drawings = new HashSet<Integer>();
        for (var key : frames) {
            var model = json(ART + "models/item/raid/" + key + ".json");
            var bytes =
                    Objects.requireNonNull(
                            pack.get(ART + "textures/item/raid/" + key + ".png"), key);
            var image = ImageIO.read(new ByteArrayInputStream(bytes));
            if (!model.getAsJsonObject("textures")
                            .get("layer0")
                            .getAsString()
                            .equals("contribution:item/raid/" + key)
                    || !drawings.add(Arrays.hashCode(bytes))
                    || image.getWidth() != 16
                    || image.getHeight() != 16)
                throw new AssertionError("Missing or duplicate draw state " + key);
        }
    }

    private void checkWear(String key) throws IOException {
        var layers =
                json(ART + "equipment/raid/" + key + ".json")
                        .getAsJsonObject("layers")
                        .getAsJsonArray("humanoid");
        if (layers.size() != 1
                || !layers.get(0)
                        .getAsJsonObject()
                        .get("texture")
                        .getAsString()
                        .equals("contribution:raid/" + key)) throw new AssertionError(key);
        var layer =
                Objects.requireNonNull(
                        pack.get(ART + "textures/entity/equipment/humanoid/raid/" + key + ".png"),
                        key);
        var image = ImageIO.read(new ByteArrayInputStream(layer));
        if (image.getWidth() != 64 || image.getHeight() != 32) throw new AssertionError(key);
        // Both torso and arms (or left/right sides of the boot UV) must be painted.
        for (int x : key.equals("boots") ? new int[] {5, 13} : new int[] {23, 35, 45}) {
            if ((image.getRGB(x, key.equals("boots") ? 30 : 23) >>> 24) == 0)
                throw new AssertionError("Missing clothing panel " + key + " " + x);
        }
    }

    // Native element rotations are baked into a limb. The runtime joint moves the entire limb.
    private static boolean hasAngledGeometry(String key, JsonObject model) {
        boolean angled = false;
        for (var entry : model.getAsJsonArray("elements")) {
            var part = entry.getAsJsonObject();
            if (!part.has("rotation")) continue;
            var rotation = part.getAsJsonObject("rotation");
            String axis = rotation.get("axis").getAsString();
            double angle = Math.abs(rotation.get("angle").getAsDouble());
            var pivot = rotation.getAsJsonArray("origin");
            if (axis.length() != 1
                    || !"xyz".contains(axis)
                    || angle != 22.5 && angle != 45
                    || rotation.has("rescale") && rotation.get("rescale").getAsBoolean()
                    || pivot.size() != 3) throw new AssertionError("Invalid local rotation " + key);
            for (var point : pivot)
                if (!Double.isFinite(point.getAsDouble()))
                    throw new AssertionError("Invalid local pivot " + key);
            angled = true;
        }
        return angled;
    }

    private static void texels(String key, JsonObject model, BufferedImage image) {
        int size = image.getWidth();
        if (image.getHeight() != size
                || size != 64 && (!key.startsWith("beast_") || size != 128 && size != 256))
            throw new AssertionError(key);
        int pixel = size / 16;
        for (var entry : model.getAsJsonArray("elements")) {
            var part = entry.getAsJsonObject();
            var from = part.getAsJsonArray("from");
            var to = part.getAsJsonArray("to");
            double x = to.get(0).getAsDouble() - from.get(0).getAsDouble();
            double y = to.get(1).getAsDouble() - from.get(1).getAsDouble();
            double z = to.get(2).getAsDouble() - from.get(2).getAsDouble();
            for (var face : part.getAsJsonObject("faces").entrySet()) {
                var uv = face.getValue().getAsJsonObject().getAsJsonArray("uv");
                double w =
                        switch (face.getKey()) {
                            case "west", "east" -> z;
                            default -> x;
                        };
                double h =
                        switch (face.getKey()) {
                            case "up", "down" -> z;
                            default -> y;
                        };
                if (Math.abs(uv.get(2).getAsFloat() - uv.get(0).getAsFloat()) * pixel != w
                        || Math.abs(uv.get(3).getAsFloat() - uv.get(1).getAsFloat()) * pixel != h)
                    throw new AssertionError("Inconsistent texel density: " + key);
            }
        }
    }

    private static void footprint(String key, BufferedImage image) {
        var shape =
                java.util.Set.of("tell_ice", "tell_briar", "tell_ember", "tell_ink").contains(key)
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
        int clips = 0, meshes = 0, fields = 0, sprites = 0, faces = 0, parts = 0;
        var inventory =
                new HashMap<>(
                        Map.of(
                                "knife",
                                "stone_sword",
                                "bow",
                                "bow",
                                "arrows",
                                "arrow",
                                "first_aid",
                                "red_dye",
                                "guide",
                                "compass",
                                "field_axe",
                                "stone_axe",
                                "jacket",
                                "leather_chestplate",
                                "boots",
                                "leather_boots"));
        var worn = new HashSet<>(Set.of("jacket", "boots"));
        for (var g : Goods.values()) {
            if (inventory.put(g.key(), g.icon) != null) throw new AssertionError(g.key());
            if (g.type == Goods.Type.ARMOR) worn.add(g.key());
        }
        var drawings = new HashSet<Integer>();
        RaidMotionChecks.verify();
        var rigs = new HashSet<String>();
        var angledBodies = new HashSet<String>();
        var portraits = new HashSet<Integer>();
        var joints = java.util.EnumSet.noneOf(RaidRig.Joint.class);
        for (var enemy : RaidThreat.values()) {
            var rig = RaidRig.forEnemy(enemy);
            for (int i = 0; i < rig.bones().size(); i++) {
                String name = rig.part(i);
                if (!rigs.add(name)) throw new AssertionError(name);
                var bone = rig.bones().get(i);
                joints.add(bone.motion());
                var rest =
                        new RaidMotion(
                                        enemy,
                                        RaidMotion.Pose.REST,
                                        0,
                                        0,
                                        false,
                                        RaidMotion.Action.OPENING,
                                        false)
                                .joint(bone, i, 1.8f, 1.4f);
                var wind =
                        new RaidMotion(
                                        enemy,
                                        RaidMotion.Pose.WINDUP,
                                        1,
                                        20,
                                        true,
                                        RaidMotion.Action.OPENING,
                                        false)
                                .joint(bone, i, 1.8f, 1.4f);
                var hit =
                        new RaidMotion(
                                        enemy,
                                        RaidMotion.Pose.STRIKE,
                                        0,
                                        25,
                                        true,
                                        RaidMotion.Action.OPENING,
                                        false)
                                .joint(bone, i, 1.8f, 1.4f);
                if (!wind.getMatrix().isFinite()
                        || !hit.getMatrix().isFinite()
                        || wind.getMatrix().equals(rest.getMatrix())
                        || wind.getMatrix().equals(hit.getMatrix()))
                    throw new AssertionError("Static or invalid pose " + name);
            }
        }
        for (var entry : index) {
            var key = entry.getAsJsonObject().get("key").getAsString();
            if (!keys.add(key)) throw new AssertionError(key);
            String base = entry.getAsJsonObject().get("base").getAsString();
            selector(base, key);
            boolean expectWorn = worn.remove(key);
            if (expectWorn
                    != (entry.getAsJsonObject().has("worn")
                            && entry.getAsJsonObject().get("worn").getAsBoolean()))
                throw new AssertionError("Unexpected worn status " + key);
            if (expectWorn) checkWear(key);
            var model = json(ART + "models/item/raid/" + key + ".json");
            String texture = key;
            if (key.startsWith("beast_")) {
                if (!rigs.remove(key)) throw new AssertionError("Unbound joint " + key);
                texture = key.substring(0, key.lastIndexOf('_'));
                if (hasAngledGeometry(key, model)) angledBodies.add(texture);
                var expected = "contribution:item/raid/" + texture;
                if (!model.getAsJsonObject("textures").get("skin").getAsString().equals(expected))
                    throw new AssertionError(key);
                parts++;
            }
            var file = ART + "textures/item/raid/" + texture + ".png";
            var image =
                    ImageIO.read(
                            new ByteArrayInputStream(Objects.requireNonNull(pack.get(file), file)));
            if (key.startsWith("face_")) {
                if (image.getWidth() != 32
                        || image.getHeight() != 32
                        || !portraits.add(Arrays.hashCode(pack.get(file))))
                    throw new AssertionError(key);
                faces++;
            } else if (key.startsWith("tell_")) {
                footprint(key, image);
                fields++;
            } else if (model.has("elements")) {
                texels(key, model, image);
                meshes++;
            } else {
                if (!base.equals(inventory.remove(key))
                        || !drawings.add(Arrays.hashCode(pack.get(file)))
                        || !model.getAsJsonObject("textures")
                                .get("layer0")
                                .getAsString()
                                .equals("contribution:item/raid/" + key))
                    throw new AssertionError("Incorrect base, alias or reused drawing " + key);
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
            if (enemy.boss() && !angledBodies.contains("beast_" + enemy.key()))
                throw new AssertionError("Missing angled geometry " + enemy.key());
            String id = enemy.theme.name().toLowerCase(Locale.ROOT);
            if (!keys.contains("face_" + enemy.key())
                    || !keys.contains((enemy.boss() ? "mask_" : "visor_") + id)
                    || !keys.contains("crest_" + id + "_left")
                    || !keys.contains("crest_" + id + "_right")) throw new AssertionError(id);
        }
        if (!rigs.isEmpty()
                || meshes - parts < 38
                || faces != 88
                || joints.size() != RaidRig.Joint.values().length
                || fields != RaidStrike.Shape.values().length + 4
                || !inventory.isEmpty()
                || !worn.isEmpty()
                || sprites != Goods.values().length + 8
                || clips < 13) throw new AssertionError(keys);
        System.out.println(
                "RAID_RIG_PASS "
                        + faces
                        + " portraits, "
                        + parts
                        + " joints, "
                        + joints.size()
                        + " channels, 3 key poses");
        System.out.println(
                "RAID_KIT_ART_PASS 15 layers, 8 ranged weapons, 32 needle directions, "
                        + selectors.size()
                        + " verified vanilla fallbacks");
        System.out.printf(
                "Raid art: %d meshes, %d sprites (%d animated), %d footprints, vanilla and modded"
                        + " parity%n",
                meshes, sprites, clips, fields);
    }

    private static void checkKey(String text, String expected) {
        var label = DisplayText.label(text);
        if (!(label.getContents() instanceof TranslatableContents entry)
                || !entry.getKey().equals(expected)
                || !label.getString().equals(text))
            throw new AssertionError("Lost item key or fallback " + expected + " = " + text);
    }

    private void verifyLanguage() throws IOException {
        var chinese = json(ART + "lang/zh_cn.json");
        try (var file =
                Objects.requireNonNull(
                        getClass().getResourceAsStream("/contribution/display-text.json"))) {
            var index =
                    JsonParser.parseString(new String(file.readAllBytes(), StandardCharsets.UTF_8))
                            .getAsJsonObject();
            for (var row : index.entrySet()) {
                String key = row.getKey();
                if (!chinese.has(key) || chinese.get(key).getAsString().isBlank())
                    throw new AssertionError(key);
                checkKey(row.getValue().getAsString(), key);
            }
            if (!chinese.has(DisplayText.LOOT_TITLE)
                    || !DisplayText.lootTitle("柜子", 10).getString().equals("搜寻 · 柜子 · 10 格"))
                throw new AssertionError("Loot title fallback");
            for (var g : Goods.values()) {
                checkKey(g.title, "contribution.raid.item." + g.key() + ".name");
                var line = DisplayText.of("◆ " + g.title + " ×3");
                if (!line.getString().equals("◆ " + g.title + " ×3")
                        || !line.getSiblings().contains(DisplayText.label(g.title)))
                    throw new AssertionError("Mixed quantity " + g.key());
            }
            for (var enemy : RaidThreat.values())
                checkKey(enemy.title, "contribution.raid.enemy." + enemy.key() + ".name");
            System.out.println(
                    "RAID_LANGUAGE_PASS "
                            + index.size()
                            + " labels and guides, shared by both clients");
        }
    }

    public static void main(String[] args) throws IOException {
        var checks = new RaidArtChecks();
        checks.load();
        checks.verifyLanguage();
        checks.verify();
    }
}
