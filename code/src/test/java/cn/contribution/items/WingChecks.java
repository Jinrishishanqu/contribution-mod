package cn.contribution.items;

import cn.contribution.shop.Cosmetic;
import cn.contribution.shop.Wardrobe;
import cn.contribution.shop.WingSkins;
import cn.contribution.shop.WornArmor;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;

import net.minecraft.client.resources.model.EquipmentClientInfo;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.minecraft.world.item.crafting.SmithingTransformRecipe;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class WingChecks {
    private static final String ROOT = "/assets/contribution/";

    private WingChecks() {}

    private static JsonElement json(String path) throws Exception {
        try (var stream = WingChecks.class.getResourceAsStream(path)) {
            check(stream != null, "missing resource " + path);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
        }
    }

    static void verify(RegistryOps<JsonElement> ops) throws Exception {
        var styles = Cosmetic.catalog().values().stream().filter(Cosmetic::wings).toList();
        var suits = Cosmetic.catalog().values().stream().filter(Cosmetic::armor).toList();
        check(styles.size() == 10, "ten wing skins");
        var shapes = new HashSet<String>();
        Set<String> assets = new HashSet<>();
        for (var style : styles) {
            String id = style.key().substring("skin/elytra/".length());
            check(style.icon().equals("minecraft:elytra"), "vanilla icon fallback");
            var texture = "wardrobe/" + id;
            java.awt.image.BufferedImage pixels;
            try (var stream =
                    WingChecks.class.getResourceAsStream(
                            ROOT + "textures/entity/equipment/wings/" + texture + ".png")) {
                check(stream != null, "missing wing texture " + id);
                pixels = javax.imageio.ImageIO.read(stream);
            }
            check(pixels.getWidth() == 64 && pixels.getHeight() == 32, "native UV");
            StringBuilder mask = new StringBuilder();
            // Third-person camera looks edge-on during a steady glide.
            int edge = 0;
            var edgeColors = new HashSet<Integer>();
            for (int y = 2; y < 22; y++) {
                for (int x = 36; x < 46; x++)
                    mask.append((pixels.getRGB(x, y) >>> 24) == 0 ? '0' : '1');
                int color = pixels.getRGB(35, y);
                if ((color >>> 24) == 0) color = pixels.getRGB(22, y);
                if ((color >>> 24) != 0) {
                    edge++;
                    edgeColors.add(color);
                }
            }
            check(edge >= 15 && edgeColors.size() >= 3, "visible flight edge " + id);
            check(
                    shapes.add(mask.toString()) && mask.indexOf("0") >= 0 && mask.indexOf("1") >= 0,
                    "unique cutout " + id);
            var flight = new ItemStack(Items.ELYTRA);
            flight.set(DataComponents.CUSTOM_NAME, Component.literal("天际"));
            flight.setDamageValue(41);
            var dressed = Wardrobe.apply(flight, style);
            check(
                    dressed.is(Items.ELYTRA)
                            && dressed.has(DataComponents.GLIDER)
                            && dressed.getDamageValue() == 41
                            && ItemStack.matches(Wardrobe.restore(dressed), flight),
                    "standalone roundtrip");
            verifyAsset(dressed, texture, null, assets);
            var different = Wardrobe.apply(dressed, styles.getLast());
            check(ItemStack.matches(WingSkins.restore(different), flight), "switch and restore");
            var altered = flight.copy();
            altered.set(DataComponents.ITEM_MODEL, Identifier.parse("example:third_party_glider"));
            check(
                    Wardrobe.apply(altered, style).isEmpty()
                            && Wardrobe.apply(new ItemStack(Items.DIAMOND_CHESTPLATE), style)
                                    .isEmpty(),
                    "foreign model or plain chest");
            var slots = new EnumMap<EquipmentSlot, ItemStack>(EquipmentSlot.class);
            for (var slot : EquipmentSlot.values()) slots.put(slot, ItemStack.EMPTY);
            slots.put(EquipmentSlot.CHEST, flight);
            var request = new WornArmor(slots::get);
            slots.put(EquipmentSlot.HEAD, new ItemStack(Items.DIAMOND_HELMET));
            var result = request.equip(style, slots::get, slots::put);
            check(
                    result.matched() == 1
                            && ItemStack.matches(dressed, slots.get(EquipmentSlot.CHEST)),
                    "wings only observe chest");
            check(request.equip(style, slots::get, slots::put).stale(), "reject stale chest");
            for (String material :
                    List.of(
                            "leather",
                            "chainmail",
                            "copper",
                            "iron",
                            "golden",
                            "diamond",
                            "netherite")) {
                var recipe =
                        (SmithingTransformRecipe)
                                Recipe.DIRECT_CODEC
                                        .parse(
                                                ops,
                                                json(
                                                        "/data/contribution/recipe/items/wings/"
                                                                + material
                                                                + ".json"))
                                        .getOrThrow();
                var chest =
                        new ItemStack(
                                BuiltInRegistries.ITEM.getValue(
                                        Identifier.withDefaultNamespace(material + "_chestplate")));
                chest.setDamageValue(13);
                var original = forge(recipe, chest, flight);
                var withWings = Wardrobe.apply(original, style);
                check(
                        ItemStack.matches(withWings, forge(recipe, chest, dressed))
                                && ItemStack.matches(original, WingSkins.restore(withWings)),
                        "ordinary winged " + material);
                verifyAsset(withWings, texture, "winged/" + material, assets);
                for (var suit : suits) {
                    var withSuit = Wardrobe.apply(original, suit);
                    var both = Wardrobe.apply(withSuit, style);
                    check(
                            !both.isEmpty()
                                    && both.has(DataComponents.GLIDER)
                                    && both.getDamageValue() == 13
                                    && ItemStack.matches(both, Wardrobe.apply(withWings, suit))
                                    && ItemStack.matches(
                                            both,
                                            forge(recipe, Wardrobe.apply(chest, suit), dressed))
                                    && ItemStack.matches(withSuit, WingSkins.restore(both))
                                    && ItemStack.matches(original, Wardrobe.restore(both)),
                            "composed " + style.key() + " " + material + " " + suit.key());
                    verifyAsset(
                            both,
                            texture,
                            suit.key().substring("skin/armor/".length()) + "_winged",
                            assets);
                }
            }
        }
        check(assets.size() == 220, "ten wings times 22 base layers");
        System.out.println(
                "WING_SKINS_PASS: 10 silhouettes, 220 equipment assets, 980 material and suit"
                        + " combinations, smithing and restore");
    }

    private static ItemStack forge(
            SmithingTransformRecipe recipe, ItemStack chest, ItemStack addition) {
        var output =
                recipe.assemble(
                        new SmithingRecipeInput(
                                new ItemStack(Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE),
                                chest,
                                addition));
        SmithingUpgradeLore.merge(chest, output, output.get(DataComponents.LORE));
        WingSkins.transfer(addition, output);
        return output;
    }

    private static void verifyAsset(ItemStack stack, String texture, String base, Set<String> seen)
            throws Exception {
        String path =
                stack.get(DataComponents.EQUIPPABLE).assetId().orElseThrow().identifier().getPath();
        if (!seen.add(path)) return;
        var asset = json(ROOT + "equipment/" + path + ".json").getAsJsonObject();
        EquipmentClientInfo.CODEC.parse(JsonOps.INSTANCE, asset).getOrThrow();
        var layers = asset.getAsJsonObject("layers");
        var wing = layers.getAsJsonArray("wings").get(0).getAsJsonObject();
        check(
                wing.get("texture").getAsString().equals("contribution:" + texture)
                        && !wing.has("use_player_texture"),
                "custom wing wins over cape");
        if (base != null) {
            var original = json(ROOT + "equipment/" + base + ".json").getAsJsonObject();
            original.getAsJsonObject("layers").remove("wings");
            layers.remove("wings");
            check(asset.equals(original), "retain armor layers and trim overrides " + path);
        }
    }

    private static void check(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }
}
