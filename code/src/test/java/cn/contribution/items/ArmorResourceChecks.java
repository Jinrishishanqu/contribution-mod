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
        check(suits.equals(Set.of("diver", "oni", "rose", "astral")), "armor catalog");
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
                check(
                        item.getAsJsonObject("model")
                                .get("model")
                                .getAsString()
                                .equals("contribution:" + model),
                        id);
                var geometry = json("models/" + model);
                check(
                        geometry.get("parent").getAsString().equals("minecraft:item/generated")
                                && geometry.getAsJsonObject("textures")
                                        .get("layer0")
                                        .getAsString()
                                        .equals("contribution:" + model),
                        id);
                int size = suffix.isEmpty() ? 32 : 16;
                var texture = ROOT.resolve("textures/" + model + ".png");
                checkTexture(texture, size, size);
                if (suffix.isEmpty()) {
                    check(
                            Files.mismatch(
                                            texture,
                                            Path.of("../wiki/assets/images/armor/" + suit + ".png"))
                                    == -1,
                            "wiki preview " + suit);
                }
            }
        }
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
