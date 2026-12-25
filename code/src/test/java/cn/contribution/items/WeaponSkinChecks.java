package cn.contribution.items;

import cn.contribution.client.ShopLayout;
import cn.contribution.client.WeaponSkinLayout;
import cn.contribution.shop.ItemStackSpec;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;

public final class WeaponSkinChecks {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        check(
                WeaponSkins.interactionSuccess(true)
                        == net.minecraft.world.InteractionResult.SUCCESS,
                "client must send Fabric UseItem packet");
        check(
                WeaponSkins.interactionSuccess(false)
                        == net.minecraft.world.InteractionResult.SUCCESS_SERVER,
                "server-authoritative interaction result");
        var lookup =
                VanillaRegistries.createReloadableLookup(VanillaRegistries.createWorldLookup());
        net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_INITIALIZERS
                .build(lookup)
                .forEach(
                        net.minecraft.core.component.DataComponentInitializers.PendingComponents
                                ::apply);
        net.minecraft.client.renderer.item.ItemModels.bootstrap();
        net.minecraft.client.renderer.item.properties.select.SelectItemModelProperties.bootstrap();
        net.minecraft.client.renderer.item.properties.conditional.ConditionalItemModelProperties
                .bootstrap();
        net.minecraft.client.renderer.item.properties.numeric.RangeSelectItemModelProperties
                .bootstrap();
        net.minecraft.client.color.item.ItemTintSources.bootstrap();
        verifyAssetReferences();
        ArmorResourceChecks.verify();
        var ops = RegistryOps.create(JsonOps.INSTANCE, lookup);
        ArmorWardrobeChecks.verify(lookup, ops);
        try (var vanilla =
                new java.util.zip.ZipFile(
                        "../.gradle-home/caches/fabric-loom/26.3/minecraft-client.jar")) {
            verifyGesture(Path.of("src/main/resources/assets"), vanilla, ops);
            verifyAnimatedAssets(Path.of("src/main/resources/assets/contribution"), vanilla, ops);
        }
        for (var cosmetic : cn.contribution.shop.Cosmetic.catalog().values()) {
            var preview = ItemStackSpec.parse(lookup, cosmetic.previewSpec());
            var listing =
                    new cn.contribution.shop.ShopOffer(
                            1L,
                            cosmetic.name(),
                            cosmetic.icon(),
                            1,
                            cosmetic.price(),
                            cosmetic.description(),
                            true,
                            1,
                            0L,
                            cosmetic.previewSpec(),
                            cosmetic.key(),
                            false,
                            false);
            var dialog = cn.contribution.ui.ShopDialogs.previewDialog(listing, preview);
            var encoded =
                    net.minecraft.server.dialog.Dialog.DIRECT_CODEC
                            .encodeStart(ops, dialog)
                            .getOrThrow();
            net.minecraft.server.dialog.Dialog.DIRECT_CODEC.parse(ops, encoded).getOrThrow();
            var body =
                    (net.minecraft.server.dialog.body.ItemBody) dialog.common().body().getFirst();
            boolean ownPreview =
                    cosmetic.armor() || cosmetic.hat() || cosmetic.key().contains("/atlas_");
            int expectedSize = cosmetic.skin() && !ownPreview ? 96 : 16;
            check(
                    body.width() == expectedSize && body.height() == expectedSize,
                    "native preview bounds");
            if (!cosmetic.skin()) continue;
            var sample = body.item().create();
            check(
                    sample.get(DataComponents.ITEM_MODEL)
                                    .getPath()
                                    .equals(
                                            ownPreview
                                                    ? "wardrobe/" + cosmetic.key()
                                                    : "weapon_skin/preview/" + cosmetic.family())
                            && sample.get(DataComponents.ITEM_NAME)
                                    .getString()
                                    .equals(cosmetic.name()),
                    "Shop uses a centered isolated skin preview " + cosmetic.key());
            var file =
                    Path.of(
                            "src/main/resources/assets/contribution/items/wardrobe/"
                                    + cosmetic.key()
                                    + ".json");
            var content = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            net.minecraft.client.renderer.item.ClientItem.CODEC.parse(ops, content).getOrThrow();
            if (cosmetic.armor() || cosmetic.hat()) continue;
            if (!ownPreview) {
                var legacy =
                        JsonParser.parseString(
                                        Files.readString(
                                                Path.of(
                                                        "src/main/resources/assets/contribution/items/weapon_skin/"
                                                                + cosmetic.family()
                                                                + ".json")))
                                .getAsJsonObject()
                                .getAsJsonObject("model")
                                .getAsJsonArray("cases");
                boolean matched = false;
                for (var choice : legacy) {
                    var entry = choice.getAsJsonObject();
                    if (entry.get("when").getAsString().equals(cosmetic.name())
                            && entry.get("model").equals(content.get("model"))) matched = true;
                }
                check(matched, "direct sale matches existing artwork " + cosmetic.key());
            }
            var base = new ItemStack(preview.getItem());
            var applied = cn.contribution.shop.Wardrobe.apply(base, cosmetic);
            check(
                    ItemStack.matches(applied, preview)
                            && ItemStack.matches(
                                    cn.contribution.shop.Wardrobe.restore(applied), base),
                    "unchanged tool after model roundtrip " + cosmetic.key());
        }
        var cabinet =
                cn.contribution.ui.ShopDialogs.showcaseDialog(
                        "Test",
                        cn.contribution.shop.Cosmetic.catalog().values().stream()
                                .filter(c -> !c.skin())
                                .toList());
        var cabinetJson =
                net.minecraft.server.dialog.Dialog.DIRECT_CODEC
                        .encodeStart(ops, cabinet)
                        .getOrThrow();
        net.minecraft.server.dialog.Dialog.DIRECT_CODEC.parse(ops, cabinetJson).getOrThrow();
        boolean emptyRejected = false;
        try {
            new WeaponSkinPayload("test", "test", List.of());
        } catch (IllegalArgumentException expected) {
            emptyRejected = true;
        }
        check(emptyRejected, "empty skin payload rejected");
        Path spearRoot =
                Path.of("src/main/resources/assets/contribution/models/item/weapon_skin/spear");
        var spearTemplate =
                JsonParser.parseString(Files.readString(spearRoot.resolve("botanic_piercer.json")))
                        .getAsJsonObject();
        try (var models = Files.list(spearRoot)) {
            for (Path model :
                    models.filter(
                                    p ->
                                            p.toString().endsWith(".json")
                                                    && !p.getFileName()
                                                            .toString()
                                                            .equals("static.json"))
                            .toList()) {
                var json = JsonParser.parseString(Files.readString(model)).getAsJsonObject();
                check(
                        json.get("parent").getAsString().equals("item/generated"),
                        "authored spear parent " + model);
                check(
                        json.get("display").equals(spearTemplate.get("display")),
                        "authored spear display " + model);
            }
        }
        var fingerprints =
                JsonParser.parseString(
                                Files.readString(
                                        Path.of(
                                                "src/main/resources/contribution/weapon-skin-assets.json")))
                        .getAsJsonObject()
                        .getAsJsonObject("files");
        for (var entry : fingerprints.entrySet()) {
            String actual =
                    java.util.HexFormat.of()
                            .formatHex(
                                    java.security.MessageDigest.getInstance("SHA-256")
                                            .digest(
                                                    Files.readAllBytes(
                                                            Path.of(
                                                                    "src/main/resources/assets/"
                                                                            + entry.getKey()))));
            check(
                    actual.equals(entry.getValue().getAsString()),
                    "approved user asset changed " + entry.getKey());
        }
        for (int w : new int[] {320, 426, 480, 640, 854, 960, 1920}) {
            for (int h : new int[] {240, 250, 270, 360, 480, 1080}) {
                String size = w + "x" + h;
                var shop = ShopLayout.of(w, h);
                check(
                        shop.columns() >= 2
                                && shop.rows() >= 2
                                && shop.cardWidth() >= 80
                                && shop.cardHeight() >= 60
                                && shop.left() >= 8
                                && shop.right() <= w - 8
                                && shop.gridRight() + 10 <= shop.detailLeft()
                                && shop.gridBottom() <= shop.bottom() - 16,
                        "catalog grid, scrollbar and status " + size);
                int last = shop.capacity() - 1;
                check(
                        shop.columnX(last) + shop.cardWidth() == shop.gridRight()
                                && shop.rowY(last) + shop.cardHeight() == shop.gridBottom(),
                        "last visible product slot " + size);
                check(
                        shop.descriptionRows() >= 2
                                && shop.descriptionY() + shop.descriptionRows() * 11
                                        < shop.actionY()
                                && shop.actionY() + 19 <= shop.bottom() - 6
                                && shop.bottom() + 26 <= h - 8
                                && shop.detailWidth() - 65 >= 56,
                        "detail lines, quantity, purchase and footer " + size);
                var editor = ShopLayout.editor(w, h);
                check(
                        editor.top() >= 36
                                && editor.stride() >= 36
                                && editor.left() + editor.preview() < editor.wideX()
                                && editor.wideX() + editor.wideWidth() == editor.right()
                                && editor.top() + editor.preview() < editor.row(2)
                                && editor.third() >= 88
                                && editor.row(3) + 31 < editor.footer() - 15
                                && editor.footer() + 20 <= h - 8,
                        "editor preview, inputs, status and save " + size);
                var skins = WeaponSkinLayout.of(w, h);
                check(
                        skins.columns() >= 3
                                && skins.rows() >= 2
                                && skins.cardHeight() >= 79
                                && skins.top() >= 34
                                && skins.bottom() < h - 30
                                && skins.right() + 6 < w,
                        "skin cards between title and footer " + size);
            }
        }
        for (int w : new int[] {160, 240, 320, 640, 960, 1920})
            for (int h : new int[] {120, 180, 240, 480, 1080}) {
                var l = WeaponSkinLayout.of(w, h);
                check(
                        l.capacity() > 0
                                && l.left() >= 0
                                && l.left() + l.columns() * l.cardWidth() <= w
                                && l.top() + l.rows() * l.cardHeight() <= h - 28,
                        "responsive skin grid bounds " + w + "x" + h);
            }
        check(WeaponSkinLayout.of(480, 250).rows() >= 2, "normal GUI uses multiple rows");
        check(WeaponSkinLayout.of(480, 120).rows() == 1, "short GUI uses one row");
        check(
                WeaponSkinLayout.of(1920, 1080).cardHeight() <= 120,
                "cards never stretch vertically");
        for (String type : new String[] {"sword", "axe", "pickaxe", "hoe", "shovel", "spear"}) {
            Path definition =
                    Path.of(
                            "src/main/resources/assets/contribution/items/weapon_skin/"
                                    + type
                                    + ".json");
            var json = JsonParser.parseString(Files.readString(definition));
            net.minecraft.client.renderer.item.ClientItem.CODEC.parse(ops, json).getOrThrow();
            var enlarged =
                    JsonParser.parseString(
                            Files.readString(
                                    Path.of(
                                            "src/main/resources/assets/contribution/items/weapon_skin/preview/"
                                                    + type
                                                    + ".json")));
            net.minecraft.client.renderer.item.ClientItem.CODEC.parse(ops, enlarged).getOrThrow();
            check(
                    json.toString().contains("minecraft:item_name")
                            && !json.toString().contains("custom_name"),
                    "item_name selector");
            ItemStack skin = new ItemStack(Items.FIREWORK_STAR);
            skin.set(
                    DataComponents.ITEM_MODEL,
                    Identifier.fromNamespaceAndPath("contribution", "weapon_skin/" + type));
            var family = WeaponSkins.family(skin);
            ItemStack given =
                    ItemStackSpec.parse(
                            lookup,
                            "minecraft:firework_star[item_model='contribution:weapon_skin/"
                                    + type
                                    + "',item_name='"
                                    + family.initialName()
                                    + "']");
            check(WeaponSkins.eligible(given), "native give item is eligible " + type);
            var previewDialog = WeaponSkins.previewDialog(given, family, "test-token", 0);
            var itemBody =
                    (net.minecraft.server.dialog.body.ItemBody)
                            previewDialog.common().body().get(0);
            check(
                    itemBody.description().isEmpty()
                            && itemBody.width() == 96
                            && itemBody.height() == 96,
                    "centered Dialog preview, separate description");
            check(
                    itemBody.item()
                            .create()
                            .get(DataComponents.ITEM_MODEL)
                            .getPath()
                            .equals("weapon_skin/preview/" + type),
                    "isolated enlarged preview model");
            check(
                    previewDialog != null && WeaponSkins.eligible(given),
                    "preview does not consume or lock starter " + type);
            check(
                    WeaponSkins.previewDialog(given, family, "test-token", 999) == null,
                    "invalid preview rejected");
            var previewJson =
                    net.minecraft.server.dialog.Dialog.DIRECT_CODEC
                            .encodeStart(ops, previewDialog)
                            .getOrThrow();
            net.minecraft.server.dialog.Dialog.DIRECT_CODEC.parse(ops, previewJson).getOrThrow();
            ItemStack converted = WeaponSkins.select(given, given.copy(), family, 0);
            check(
                    converted
                            .get(DataComponents.ATTRIBUTE_MODIFIERS)
                            .equals(
                                    converted
                                            .getItem()
                                            .components()
                                            .get(DataComponents.ATTRIBUTE_MODIFIERS)),
                    "native golden weapon attributes " + type);
            check(
                    converted.getMaxStackSize() == 1 && converted.getMaxDamage() > 0,
                    "native golden durability and stack limit " + type);
            ItemStack legacy = new ItemStack(Items.WOODEN_SWORD);
            var upgradeRecipe =
                    (net.minecraft.world.item.crafting.SmithingTransformRecipe)
                            net.minecraft.world.item.crafting.Recipe.DIRECT_CODEC
                                    .parse(
                                            ops,
                                            JsonParser.parseString(
                                                    Files.readString(
                                                            Path.of(
                                                                    "src/main/resources/data/contribution/recipe/items/reinforcement/golden_"
                                                                            + type
                                                                            + ".json"))))
                                    .getOrThrow();
            converted.set(
                    DataComponents.LORE,
                    new net.minecraft.world.item.component.ItemLore(
                            List.of(Component.literal("保留自定义描述"))));
            var upgraded =
                    upgradeRecipe.assemble(
                            new net.minecraft.world.item.crafting.SmithingRecipeInput(
                                    new ItemStack(Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE),
                                    converted,
                                    new ItemStack(
                                            net.minecraft.core.registries.BuiltInRegistries.ITEM
                                                    .getValue(
                                                            Identifier.withDefaultNamespace(
                                                                    "netherite_" + type)))));
            SmithingUpgradeLore.merge(converted, upgraded, upgraded.get(DataComponents.LORE));
            for (var component :
                    List.of(
                            DataComponents.ITEM_NAME,
                            DataComponents.ITEM_MODEL,
                            DataComponents.CUSTOM_DATA))
                check(
                        java.util.Objects.equals(converted.get(component), upgraded.get(component)),
                        "reinforcement preserves skin component " + component + " " + type);
            check(!WeaponSkins.eligible(upgraded), "reinforced skin stays locked " + type);
            check(
                    upgraded.get(DataComponents.LORE).lines().size() == 2
                            && upgraded.get(DataComponents.LORE)
                                    .lines()
                                    .getFirst()
                                    .getString()
                                    .equals("保留自定义描述")
                            && upgraded.get(DataComponents.LORE)
                                    .lines()
                                    .getLast()
                                    .getString()
                                    .equals("下界合金强化"),
                    "reinforcement tooltip preserves lore " + type);
            legacy.set(DataComponents.ITEM_MODEL, skin.get(DataComponents.ITEM_MODEL));
            legacy.set(DataComponents.ITEM_NAME, Component.literal("未定型" + family.label()));
            check(WeaponSkins.eligible(legacy), "legacy unselected item remains usable " + type);
            skin.set(DataComponents.ITEM_NAME, Component.literal(family.initialName()));
            skin.set(DataComponents.CUSTOM_NAME, Component.literal("铁砧名不选择外观"));
            skin.set(DataComponents.DAMAGE, 7);
            skin.remove(DataComponents.ATTRIBUTE_MODIFIERS);
            check(WeaponSkins.eligible(skin), "blank is eligible");
            String spec = ItemStackSpec.serialize(lookup, skin);
            ItemStack restored = ItemStackSpec.parse(lookup, spec);
            check(
                    ItemStack.isSameItemSameComponents(skin, restored),
                    "hand snapshot roundtrip incl removals");
            ItemStack stale = skin.copy();
            stale.set(DataComponents.DAMAGE, 8);
            check(WeaponSkins.select(skin, stale, family, 0).isEmpty(), "stale item rejected");
            check(
                    WeaponSkins.select(skin, skin.copy(), family, 999).isEmpty(),
                    "invalid choice rejected");
            ItemStack before = skin.copy();
            skin = WeaponSkins.select(skin, skin.copy(), family, 0);
            check(!skin.isEmpty(), "one-shot selection");
            check(
                    before.is(Items.FIREWORK_STAR)
                            && before.get(DataComponents.ITEM_NAME)
                                    .getString()
                                    .equals(family.initialName()),
                    "input snapshot unchanged");
            check(
                    net.minecraft.core.registries.BuiltInRegistries.ITEM
                            .getKey(skin.getItem())
                            .getPath()
                            .equals("golden_" + type),
                    "correct golden base " + type);
            check(!WeaponSkins.eligible(skin), "selected cannot reopen");
            check(
                    skin.get(DataComponents.DAMAGE) == 7
                            && skin.get(DataComponents.CUSTOM_NAME).getString().equals("铁砧名不选择外观"),
                    "other components preserved");
            skin.set(DataComponents.CUSTOM_NAME, Component.literal("新铁砧名"));
            check(
                    !WeaponSkins.eligible(
                            ItemStackSpec.parse(lookup, ItemStackSpec.serialize(lookup, skin))),
                    "anvil and reload cannot unlock");
        }
        check(
                !WeaponSkins.eligible(new ItemStack(Items.WOODEN_SWORD)),
                "ordinary weapon untouched");
        System.out.println(
                "WEAPON_SKINS_PASS: 14 armor sets, 6 hats, ten tool families, 92 atlas states,"
                    + " native models, item_name, one-shot lock, stale item, hand serialization and"
                    + " removals");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static com.google.gson.JsonObject effectiveModel(
            Path file, Path modelRoot, String namespace, java.util.Set<Path> seen)
            throws Exception {
        check(seen.add(file), "cyclic inherited model " + file);
        var own = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        if (!own.has("parent")) return own;
        String ref = own.get("parent").getAsString();
        if (!ref.contains(":")) ref = "minecraft:" + ref;
        if (!ref.startsWith(namespace + ":")) return own;
        Path parentFile = modelRoot.resolve(ref.substring(ref.indexOf(':') + 1) + ".json");
        if (!Files.exists(parentFile)) return own;
        var parent = effectiveModel(parentFile, modelRoot, namespace, seen).deepCopy();
        String terminal = parent.has("parent") ? parent.get("parent").getAsString() : null;
        for (var entry : own.entrySet()) {
            if (entry.getKey().equals("parent")) continue;
            if ((entry.getKey().equals("textures") || entry.getKey().equals("display"))
                    && parent.has(entry.getKey())) {
                var merged = parent.getAsJsonObject(entry.getKey()).deepCopy();
                entry.getValue()
                        .getAsJsonObject()
                        .entrySet()
                        .forEach(e -> merged.add(e.getKey(), e.getValue()));
                parent.add(entry.getKey(), merged);
            } else parent.add(entry.getKey(), entry.getValue());
        }
        if (terminal == null) parent.remove("parent");
        else parent.addProperty("parent", terminal);
        return parent;
    }

    private static void verifyGesture(
            Path assets,
            java.util.zip.ZipFile vanilla,
            RegistryOps<com.google.gson.JsonElement> ops)
            throws Exception {
        var loot =
                JsonParser.parseString(
                        Files.readString(
                                Path.of(
                                        "src/main/resources/data/contribution/loot_table/items/middle_finger.json")));
        // Unknown fields are silently ignored. Confirm the actual modifier survived decoding.
        var codec = net.minecraft.world.level.storage.loot.LootTable.DIRECT_CODEC;
        var table = codec.parse(ops, loot).getOrThrow();
        var roundTrip = codec.encodeStart(ops, table).getOrThrow().toString();
        check(
                roundTrip.contains("contribution:middle_finger")
                        && roundTrip.contains("minecraft:equippable")
                        && roundTrip.contains("minecraft:consumable"),
                "gesture components lost during loot decoding");
        var root = assets.resolve("contribution");
        var model =
                JsonParser.parseString(Files.readString(root.resolve("items/middle_finger.json")));
        net.minecraft.client.renderer.item.ClientItem.CODEC.parse(ops, model).getOrThrow();
        verifyBranches(root, vanilla, model);
        var selector = model.getAsJsonObject().getAsJsonObject("model");
        check(
                selector.get("property").getAsString().equals("minecraft:display_context"),
                "gesture arm");
        var left = selector.getAsJsonArray("cases").get(0).getAsJsonObject();
        check(
                left.getAsJsonArray("when")
                        .equals(
                                JsonParser.parseString(
                                        "[\"firstperson_lefthand\",\"thirdperson_lefthand\"]")),
                "left arm contexts");
        for (String arm : List.of("left", "right")) {
            verifyGesturePixels(root, arm);
            var legacy =
                    JsonParser.parseString(
                            Files.readString(
                                    assets.resolve(
                                            "minecraft/items/middle_finger_" + arm + ".json")));
            check(legacy.equals(model), "legacy gesture alias " + arm);
            var branch =
                    arm.equals("left")
                            ? left.getAsJsonObject("model")
                            : selector.getAsJsonObject("fallback");
            check(
                    branch.get("property").getAsString().equals("minecraft:using_item"),
                    "gesture pose");
            for (boolean active : List.of(false, true)) {
                var target = branch.getAsJsonObject(active ? "on_true" : "on_false");
                check(
                        target.get("model")
                                .getAsString()
                                .equals(
                                        "contribution:item/middle_finger/"
                                                + arm
                                                + (active ? "_raised" : "")),
                        "gesture mirror");
                check(
                        target.getAsJsonArray("tints")
                                .get(0)
                                .getAsJsonObject()
                                .get("type")
                                .getAsString()
                                .equals("minecraft:dye"),
                        "gesture dye");
            }
        }
    }

    private static void verifyGesturePixels(Path root, String arm) throws Exception {
        var model =
                JsonParser.parseString(
                                Files.readString(
                                        root.resolve("models/item/middle_finger/" + arm + ".json")))
                        .getAsJsonObject();
        var image =
                javax.imageio.ImageIO.read(
                        root.resolve("textures/item/middle_finger/glove.png").toFile());
        int count = 0;
        for (var part : model.getAsJsonArray("elements")) {
            var block = part.getAsJsonObject();
            check(!block.has("rotation"), "gesture cuboids must stay on their grid");
            var dimensions = new int[3];
            for (int axis = 0; axis < 3; axis++) {
                double a = block.getAsJsonArray("from").get(axis).getAsDouble();
                double b = block.getAsJsonArray("to").get(axis).getAsDouble();
                check(
                        a == Math.rint(a) && b == Math.rint(b) && a >= 0 && a < b && b <= 16,
                        "gesture grid alignment");
                dimensions[axis] = (int) (b - a);
            }
            var faces = block.getAsJsonObject("faces");
            check(faces.size() == 6, "incomplete glove");
            for (var entry : faces.entrySet()) {
                var face = entry.getValue().getAsJsonObject();
                check(!face.has("rotation"), "unexpected UV rotation");
                var coords = face.getAsJsonArray("uv");
                int[] uv = new int[4];
                for (int k = 0; k < 4; k++) {
                    int resolution = k % 2 == 0 ? image.getWidth() : image.getHeight();
                    double pixel = coords.get(k).getAsDouble() * resolution / 16;
                    check(
                            pixel == Math.rint(pixel) && pixel >= 0 && pixel <= resolution,
                            "fractional texel");
                    uv[k] = (int) pixel;
                }
                int w =
                        switch (entry.getKey()) {
                            case "east", "west" -> dimensions[2];
                            default -> dimensions[0];
                        };
                int h =
                        switch (entry.getKey()) {
                            case "up", "down" -> dimensions[2];
                            default -> dimensions[1];
                        };
                check(
                        Math.abs(uv[2] - uv[0]) == w && Math.abs(uv[3] - uv[1]) == h,
                        "nonuniform glove pixels: "
                                + arm
                                + " "
                                + block.get("name")
                                + " "
                                + entry.getKey());
                for (int y = Math.min(uv[1], uv[3]); y < Math.max(uv[1], uv[3]); y++)
                    for (int x = Math.min(uv[0], uv[2]); x < Math.max(uv[0], uv[2]); x++)
                        check((image.getRGB(x, y) >>> 24) == 255, "transparent glove pixel");
                count++;
            }
        }
        check(count > 0, "empty glove");
    }

    private static void verifyAnimatedAssets(
            Path root, java.util.zip.ZipFile vanilla, RegistryOps<com.google.gson.JsonElement> ops)
            throws Exception {
        var shapes = new HashSet<String>();
        for (var c : cn.contribution.shop.Cosmetic.catalog().values()) {
            if (!c.key().contains("/atlas_")) continue;
            String series = c.key().split("/atlas_")[1];
            String id = c.icon().substring("minecraft:".length());
            String asset = "item/atlas/" + c.family() + "/" + series;
            var item =
                    JsonParser.parseString(
                            Files.readString(root.resolve("items/wardrobe/" + c.key() + ".json")));
            verifyBranches(root, vanilla, item);
            // Compare the entire tree, including thresholds, fallback states and swap animation.
            try (var stream =
                    vanilla.getInputStream(
                            vanilla.getEntry("assets/minecraft/items/" + id + ".json"))) {
                var expected =
                        JsonParser.parseString(
                                new String(
                                                stream.readAllBytes(),
                                                java.nio.charset.StandardCharsets.UTF_8)
                                        .replace("minecraft:item/" + id, "contribution:" + asset));
                check(expected.equals(item), "Vanilla state dispatch " + id + " vs " + item);
            }
            shapes.add(asset);
        }
        check(shapes.size() == 40, "ten families in four sets");
        for (var toy : FunItems.catalog()) {
            var json =
                    JsonParser.parseString(
                            Files.readString(root.resolve("items/fun/" + toy.key() + ".json")));
            net.minecraft.client.renderer.item.ClientItem.CODEC.parse(ops, json).getOrThrow();
            verifyBranches(root, vanilla, json);
            check(
                    json.getAsJsonObject()
                            .getAsJsonObject("model")
                            .get("model")
                            .getAsString()
                            .equals("contribution:item/atlas/fun/" + toy.key()),
                    "toy model " + toy.key());
        }
        try (var paths = Files.walk(root.resolve("textures/item/atlas"))) {
            var pngs = paths.filter(path -> path.toString().endsWith(".png")).toList();
            check(pngs.size() == 92, "80 equipment states and twelve toys");
            for (var png : pngs) {
                var metadata =
                        JsonParser.parseString(
                                        Files.readString(
                                                png.resolveSibling(png.getFileName() + ".mcmeta")))
                                .getAsJsonObject()
                                .getAsJsonObject("animation");
                check(metadata.get("frametime").getAsInt() == 3, "frame timing " + png);
                var image = javax.imageio.ImageIO.read(png.toFile());
                check(
                        image.getHeight() == 256 && image.getWidth() == 32,
                        "animation dimensions " + png);
                var hashes = new HashSet<Integer>();
                int[] first = image.getRGB(0, 0, 32, 32, null, 0, 32);
                boolean tool = !png.getParent().getFileName().toString().equals("fun");
                for (int i = 0; i < 8; i++) {
                    int[] pixels = image.getRGB(0, i * 32, 32, 32, null, 0, 32);
                    check(
                            java.util.Arrays.stream(pixels)
                                            .filter(pixel -> pixel >>> 24 != 0)
                                            .count()
                                    > 50,
                            "empty frame " + png);
                    if (tool) {
                        for (int n = 0; n < pixels.length; n++) {
                            int alpha = pixels[n] >>> 24;
                            if ((alpha != 0 && alpha != 255) || alpha != (first[n] >>> 24))
                                throw new AssertionError(
                                        "unstable pixel silhouette " + png + " frame " + i);
                        }
                    }
                    hashes.add(java.util.Arrays.hashCode(pixels));
                }
                check(hashes.size() >= 5, "static animation " + png);
            }
        }
    }

    private static void verifyAssetReferences() throws Exception {
        Path root = Path.of("src/main/resources/assets/contribution");
        try (var files = Files.walk(root.resolve("models/item/weapon_skin"))) {
            for (Path path : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                var json = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
                String parent = json.has("parent") ? json.get("parent").getAsString() : "";
                String relative =
                        root.resolve("models/item/weapon_skin")
                                .relativize(path)
                                .toString()
                                .replace('\\', '/');
                try (var reader = Files.newBufferedReader(path)) {
                    net.minecraft.client.resources.model.cuboid.CuboidModel.fromStream(reader);
                }
                if (!relative.startsWith("base/")
                        && !relative.startsWith("preview/")
                        && !relative.startsWith("spear/")) {
                    Path originalRoot = Path.of("../datapack/assets/minecraft/models");
                    Path original = originalRoot.resolve("item/" + relative);
                    if (Files.exists(original)) {
                        var expected =
                                effectiveModel(
                                        original, originalRoot, "minecraft", new HashSet<>());
                        var actual =
                                effectiveModel(
                                        path,
                                        root.resolve("models"),
                                        "contribution",
                                        new HashSet<>());
                        expected.remove("textures");
                        actual.remove("textures");
                        for (var model : List.of(expected, actual)) {
                            if (model.has("parent")
                                    && !model.get("parent").getAsString().contains(":"))
                                model.addProperty(
                                        "parent", "minecraft:" + model.get("parent").getAsString());
                        }
                        check(
                                expected.equals(actual),
                                "effective original geometry/display changed " + relative);
                    }
                }
                if (parent.startsWith("contribution:"))
                    check(
                            Files.exists(root.resolve("models/" + parent.substring(13) + ".json")),
                            "missing parent " + path);
                if (json.has("textures"))
                    for (var texture : json.getAsJsonObject("textures").entrySet()) {
                        String ref = texture.getValue().getAsString();
                        if (ref.startsWith("contribution:"))
                            check(
                                    Files.exists(
                                            root.resolve("textures/" + ref.substring(13) + ".png")),
                                    "missing texture " + path);
                    }
            }
        }
        try (var vanilla =
                new java.util.zip.ZipFile(
                        "../.gradle-home/caches/fabric-loom/26.3/minecraft-client.jar")) {
            for (String type : new String[] {"sword", "axe", "pickaxe", "hoe", "shovel", "spear"}) {
                var definition =
                        JsonParser.parseString(
                                Files.readString(
                                        root.resolve("items/weapon_skin/" + type + ".json")));
                verifyBranches(root, vanilla, definition);
                verifyBranches(
                        root,
                        vanilla,
                        JsonParser.parseString(
                                Files.readString(
                                        root.resolve(
                                                "items/weapon_skin/preview/" + type + ".json"))));
                if (type.equals("spear")) {
                    for (var entry :
                            definition
                                    .getAsJsonObject()
                                    .getAsJsonObject("model")
                                    .getAsJsonArray("cases")) {
                        var selected = entry.getAsJsonObject().getAsJsonObject("model");
                        check(
                                selected.get("property")
                                        .getAsString()
                                        .equals("minecraft:display_context"),
                                "spear context selector");
                        String gui =
                                selected.getAsJsonArray("cases")
                                        .get(0)
                                        .getAsJsonObject()
                                        .getAsJsonObject("model")
                                        .get("model")
                                        .getAsString();
                        String hand =
                                selected.getAsJsonObject("fallback").get("model").getAsString();
                        check(
                                gui.contains("/spear/gui/") && !gui.equals(hand),
                                "separate spear GUI and hand models");
                    }
                }
            }
        }
    }

    private static void verifyBranches(
            Path root, java.util.zip.ZipFile vanilla, com.google.gson.JsonElement value)
            throws Exception {
        if (value.isJsonArray()) {
            for (var child : value.getAsJsonArray()) verifyBranches(root, vanilla, child);
        } else if (value.isJsonObject()) {
            for (var entry : value.getAsJsonObject().entrySet()) {
                if (entry.getKey().equals("model") && entry.getValue().isJsonPrimitive())
                    verifyModelChain(root, vanilla, entry.getValue().getAsString());
                else verifyBranches(root, vanilla, entry.getValue());
            }
        }
    }

    private static void verifyModelChain(Path root, java.util.zip.ZipFile vanilla, String ref)
            throws Exception {
        var seen = new java.util.HashSet<String>();
        var textures = new java.util.HashMap<String, String>();
        var aliases = new java.util.ArrayList<String>();
        while (!ref.equals("minecraft:builtin/generated")
                && !ref.equals("minecraft:builtin/entity")) {
            check(seen.add(ref), "cyclic parent " + ref);
            String[] id = ref.split(":", 2);
            String text;
            if (id[0].equals("contribution")) {
                text = Files.readString(root.resolve("models/" + id[1] + ".json"));
            } else {
                check(id[0].equals("minecraft"), "unknown model namespace " + ref);
                var entry = vanilla.getEntry("assets/minecraft/models/" + id[1] + ".json");
                check(entry != null, "non-vanilla parent left in minecraft namespace " + ref);
                try (var stream = vanilla.getInputStream(entry)) {
                    text =
                            new String(
                                    stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                }
            }
            net.minecraft.client.resources.model.cuboid.CuboidModel.fromStream(
                    new java.io.StringReader(text));
            var model = JsonParser.parseString(text).getAsJsonObject();
            if (model.has("textures"))
                for (var entry : model.getAsJsonObject("textures").entrySet())
                    textures.putIfAbsent(entry.getKey(), entry.getValue().getAsString());
            if (model.has("elements"))
                for (var element : model.getAsJsonArray("elements"))
                    for (var face : element.getAsJsonObject().getAsJsonObject("faces").entrySet())
                        aliases.add(face.getValue().getAsJsonObject().get("texture").getAsString());
            if (!model.has("parent")) break;
            ref = model.get("parent").getAsString();
            if (!ref.contains(":")) ref = "minecraft:" + ref;
        }
        aliases.addAll(textures.values());
        for (String texture : aliases) {
            var visited = new java.util.HashSet<String>();
            while (texture.startsWith("#")) {
                check(visited.add(texture), "cyclic texture alias " + texture);
                String next = textures.get(texture.substring(1));
                check(next != null, "missing texture alias " + texture);
                texture = next;
            }
            if (!texture.contains(":")) texture = "minecraft:" + texture;
            String[] id = texture.split(":", 2);
            if (id[0].equals("contribution")) {
                Path png = root.resolve("textures/" + id[1] + ".png");
                check(javax.imageio.ImageIO.read(png.toFile()) != null, "invalid PNG " + png);
            } else
                check(
                        vanilla.getEntry("assets/" + id[0] + "/textures/" + id[1] + ".png") != null,
                        "missing native texture " + texture);
        }
    }
}
