package cn.contribution.items;

import cn.contribution.shop.Cosmetic;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;

import net.minecraft.client.renderer.item.ClientItem;
import net.minecraft.client.resources.model.EquipmentClientInfo;
import net.minecraft.client.resources.model.EquipmentClientInfo.LayerType;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import javax.imageio.ImageIO;

/** Check the actual client definitions loaded by a vanilla client, including winged variants. */
final class ArmorResourceChecks {
    private static final Path ROOT = Path.of("src/main/resources/assets/contribution");

    static void verify() throws Exception {
        var suits =
                Cosmetic.catalog().values().stream()
                        .filter(Cosmetic::armor)
                        .map(c -> c.key().substring("skin/armor/".length()))
                        .collect(Collectors.toSet());
        check(
                suits.size() == 14 && suits.containsAll(Set.of("diver", "oni", "rose", "astral")),
                "armor catalog");
        for (var hat : Cosmetic.catalog().values().stream().filter(Cosmetic::hat).toList()) {
            var item = json("items/wardrobe/" + hat.key());
            ClientItem.CODEC.parse(JsonOps.INSTANCE, item).getOrThrow();
            String id = hat.key().substring("skin/hat/".length());
            checkHead(item.getAsJsonObject("model"), id);
            String path = "item/wardrobe/hat/" + id;
            check(
                    item.getAsJsonObject("model")
                            .getAsJsonObject("fallback")
                            .get("model")
                            .getAsString()
                            .equals("contribution:" + path),
                    id);
            check(
                    json("models/" + path)
                            .getAsJsonObject("textures")
                            .get("layer0")
                            .getAsString()
                            .equals("contribution:" + path),
                    id);
            checkTexture(ROOT.resolve("textures/" + path + ".png"), 16, 16);
        }
        for (String suit : suits) {
            var regular = equipment(suit);
            var winged = equipment(suit + "_winged");
            check(regular.getLayers(LayerType.WINGS).isEmpty(), suit);
            var wings = winged.getLayers(LayerType.WINGS);
            check(
                    wings.size() == 1
                            && wings.getFirst().usePlayerTexture()
                            && wings.getFirst().textureId().toString().equals("minecraft:elytra"),
                    suit);
            for (var type :
                    List.of(
                            LayerType.HUMANOID,
                            LayerType.HUMANOID_LEGGINGS,
                            LayerType.HUMANOID_BABY)) {
                var layers = regular.getLayers(type);
                check(layers.size() == 1 && layers.equals(winged.getLayers(type)), suit + type);
                var resource = layers.getFirst().getTextureLocation(type);
                check(
                        resource.getNamespace().equals("contribution")
                                && resource.getPath().endsWith("/wardrobe/" + suit + ".png"),
                        resource.toString());
                checkTexture(
                        ROOT.resolve(resource.getPath()),
                        64,
                        type == LayerType.HUMANOID_BABY ? 64 : 32);
            }
            for (String suffix : List.of("", "_helmet", "_chestplate", "_leggings", "_boots")) {
                String id = suit + suffix;
                var item = json("items/wardrobe/skin/armor/" + id);
                ClientItem.CODEC.parse(JsonOps.INSTANCE, item).getOrThrow();
                String model = "item/wardrobe/armor/" + id;
                var icon = item.getAsJsonObject("model");
                if (suffix.equals("_helmet") && suit.startsWith("crest_")) {
                    checkHead(icon, suit);
                    icon = icon.getAsJsonObject("fallback");
                }
                check(icon.get("model").getAsString().equals("contribution:" + model), id);
                var geometry = json("models/" + model);
                check(
                        geometry.get("parent").getAsString().equals("minecraft:item/generated")
                                && geometry.getAsJsonObject("textures")
                                        .get("layer0")
                                        .getAsString()
                                        .equals("contribution:" + model),
                        id);
                int size = suffix.isEmpty() ? (suit.startsWith("crest_") ? 40 : 32) : 16;
                var texture = ROOT.resolve("textures/" + model + ".png");
                checkTexture(texture, size, size);
                if (suffix.isEmpty()) {
                    check(
                            Files.mismatch(
                                            texture,
                                            Path.of("../docs/assets/images/armor/" + suit + ".png"))
                                    == -1,
                            "wiki preview " + suit);
                }
            }
        }
    }

    private static void checkHead(JsonObject select, String id) throws Exception {
        var branch = select.getAsJsonArray("cases").get(0).getAsJsonObject();
        String path = "item/wardrobe/headgear/" + id;
        check(
                select.get("property").getAsString().equals("minecraft:display_context")
                        && branch.get("when").getAsString().equals("head")
                        && branch.getAsJsonObject("model")
                                .get("model")
                                .getAsString()
                                .equals("contribution:" + path),
                "head context " + id);
        try (var reader = Files.newBufferedReader(ROOT.resolve("models/" + path + ".json"))) {
            net.minecraft.client.resources.model.cuboid.CuboidModel.fromStream(reader);
        }
        var file = ROOT.resolve("textures/" + path + ".png");
        var image = ImageIO.read(file.toFile());
        int side = image.getWidth(), frames = image.getHeight() / side;
        check(
                side == 64 && frames >= 2 && frames <= 4 && image.getHeight() == side * frames,
                "strip " + id);
        var animation =
                JsonParser.parseString(Files.readString(file.resolveSibling(id + ".png.mcmeta")))
                        .getAsJsonObject()
                        .getAsJsonObject("animation");
        for (var f : animation.getAsJsonArray("frames")) {
            int frame =
                    f.isJsonPrimitive()
                            ? f.getAsInt()
                            : f.getAsJsonObject().get("index").getAsInt();
            check(frame >= 0 && frame < frames, "frame index " + id);
        }
        var model = json("models/" + path);
        for (var n :
                model.getAsJsonObject("display").getAsJsonObject("head").getAsJsonArray("scale"))
            check(n.getAsDouble() == 1.6, "uniform scale " + id);
        var elements = model.getAsJsonArray("elements");
        check(elements.size() > 5 && elements.size() <= 200, "head geometry " + id);
        int animated = 0;
        var surfaces = new java.util.HashSet<String>();
        for (var element : elements) {
            var block = element.getAsJsonObject();
            int[] from = new int[3], to = new int[3];
            for (int i = 0; i < 3; i++) {
                double a = block.getAsJsonArray("from").get(i).getAsDouble();
                double b = block.getAsJsonArray("to").get(i).getAsDouble();
                check(a == Math.rint(a) && b == Math.rint(b) && a < b, "voxel grid " + id);
                from[i] = (int) a;
                to[i] = (int) b;
            }
            for (var entry : block.getAsJsonObject("faces").entrySet()) {
                String face = entry.getKey();
                var uv = entry.getValue().getAsJsonObject().getAsJsonArray("uv");
                int[] texel = new int[4];
                for (int i = 0; i < 4; i++) {
                    double px = uv.get(i).getAsDouble() * side / 16;
                    check(px == Math.rint(px) && px >= 0 && px <= side, "integer UV " + id);
                    texel[i] = (int) px;
                }
                int u = face.equals("west") || face.equals("east") ? 2 : 0;
                int v = face.equals("up") || face.equals("down") ? 2 : 1;
                int axis = 3 - u - v;
                check(
                        texel[2] - texel[0] == to[u] - from[u]
                                && texel[3] - texel[1] == to[v] - from[v],
                        "one texel per unit " + id);
                for (int x = 0; x < to[u] - from[u]; x++)
                    for (int y = 0; y < to[v] - from[v]; y++) {
                        check(
                                surfaces.add(
                                        face
                                                + "/"
                                                + from[axis]
                                                + "/"
                                                + (from[u] + x)
                                                + "/"
                                                + (from[v] + y)),
                                "overlap " + id);
                        int sx = texel[0] + x, sy = texel[1] + y;
                        boolean moving = false;
                        for (int f = 0; f < frames; f++) {
                            int pixel = image.getRGB(sx, sy + side * f);
                            check((pixel >>> 24) == 255, "opaque texel " + id);
                            moving |= pixel != image.getRGB(sx, sy);
                        }
                        if (moving && face.equals("north")) animated++;
                    }
            }
        }
        check(animated >= 2, "animation reaches the front surface " + id);
    }

    private static EquipmentClientInfo equipment(String name) throws Exception {
        return EquipmentClientInfo.CODEC
                .parse(JsonOps.INSTANCE, json("equipment/" + name))
                .getOrThrow();
    }

    private static JsonObject json(String file) throws Exception {
        return JsonParser.parseString(Files.readString(ROOT.resolve(file + ".json")))
                .getAsJsonObject();
    }

    private static void checkTexture(Path path, int w, int h) throws Exception {
        var image = ImageIO.read(path.toFile());
        check(image.getWidth() == w && image.getHeight() == h, path.toString());
        int filled = 0;
        for (int pixel : image.getRGB(0, 0, w, h, null, 0, w)) {
            int alpha = pixel >>> 24;
            check(alpha == 0 || alpha == 255, "pixel edges " + path);
            if (alpha == 255) filled++;
        }
        check(filled > 32 && filled < w * h, "texture content " + path);
    }

    private static void check(boolean valid, String description) {
        if (!valid) throw new AssertionError(description);
    }
}
