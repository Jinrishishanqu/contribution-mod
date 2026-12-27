package cn.contribution.items;

import cn.contribution.shop.Cosmetic;
import cn.contribution.shop.ItemStackSpec;
import cn.contribution.shop.Wardrobe;
import cn.contribution.shop.WornArmor;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.minecraft.world.item.crafting.SmithingTransformRecipe;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.equipment.trim.ArmorTrim;
import net.minecraft.world.item.equipment.trim.TrimMaterials;
import net.minecraft.world.item.equipment.trim.TrimPatterns;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;

/** Actual item components, ordinary and winged armor recipes, and smithing copy semantics. */
final class ArmorWardrobeChecks {
    private ArmorWardrobeChecks() {}

    private static void wornOutfit(List<Cosmetic> suits, RegistryOps<JsonElement> ops)
            throws Exception {
        var slots = new EnumMap<EquipmentSlot, ItemStack>(EquipmentSlot.class);
        var main = new ItemStack(Items.DIAMOND_HELMET);
        var head = new ItemStack(Items.TURTLE_HELMET);
        var chest =
                assemble(
                        recipe(ops, "wings/diamond"),
                        new ItemStack(Items.DIAMOND_CHESTPLATE),
                        new ItemStack(Items.ELYTRA));
        var legs = new ItemStack(Items.CHAINMAIL_LEGGINGS);
        var boots = new ItemStack(Items.LEATHER_BOOTS);
        slots.put(EquipmentSlot.MAINHAND, main);
        slots.put(EquipmentSlot.HEAD, head);
        slots.put(EquipmentSlot.CHEST, chest);
        slots.put(EquipmentSlot.LEGS, legs);
        slots.put(EquipmentSlot.FEET, boots);
        var original = new EnumMap<>(slots);
        for (var suit : suits) {
            var request = new WornArmor(slots::get);
            var result = request.equip(suit, slots::get, slots::put);
            check(
                    result.matched() == 4
                            && result.skipped() == 0
                            && !result.stale()
                            && slots.get(EquipmentSlot.MAINHAND) == main,
                    "only four worn slots");
            check(
                    slots.get(EquipmentSlot.CHEST).has(DataComponents.GLIDER),
                    "wings still attached");
            var hat =
                    Cosmetic.catalog().values().stream()
                            .filter(Cosmetic::hat)
                            .findFirst()
                            .orElseThrow();
            var helmetOnly = new WornArmor(slots::get);
            var bottom = slots.get(EquipmentSlot.FEET);
            slots.put(EquipmentSlot.FEET, ItemStack.EMPTY);
            check(
                    helmetOnly.equip(hat, slots::get, slots::put).matched() == 1
                            && ItemStack.matches(
                                    slots.get(EquipmentSlot.HEAD), Wardrobe.apply(head, hat)),
                    "hat ignores changes outside head");
            slots.put(EquipmentSlot.FEET, bottom);
            check(
                    WornArmor.restore(true, slots::get, slots::put).matched() == 1
                            && ItemStack.matches(slots.get(EquipmentSlot.HEAD), head),
                    "head-only restore");
            check(
                    WornArmor.restore(false, slots::get, slots::put).matched() == 3,
                    "restore other pieces");
            original.forEach(
                    (slot, stack) ->
                            check(
                                    ItemStack.matches(stack, slots.get(slot)),
                                    "component roundtrip " + slot));
        }
        slots.put(EquipmentSlot.FEET, ItemStack.EMPTY);
        var pending = new WornArmor(slots::get);
        slots.put(EquipmentSlot.FEET, boots);
        check(
                pending.equip(
                                suits.getFirst(),
                                slots::get,
                                (slot, stack) -> {
                                    throw new AssertionError("partial stale write");
                                })
                        .stale(),
                "even filling an empty slot invalidates the request");
        var changed = new WornArmor(slots::get);
        slots.get(EquipmentSlot.FEET).setDamageValue(7);
        check(
                changed.equip(
                                suits.getFirst(),
                                slots::get,
                                (slot, stack) -> {
                                    throw new AssertionError("partial damage write");
                                })
                        .stale(),
                "mutated component invalidates whole suit");
        var elytra = new ItemStack(Items.ELYTRA);
        slots.put(EquipmentSlot.CHEST, elytra);
        slots.put(EquipmentSlot.HEAD, ItemStack.EMPTY);
        slots.put(EquipmentSlot.FEET, legs);
        var mixed = new WornArmor(slots::get).equip(suits.getFirst(), slots::get, slots::put);
        check(
                mixed.matched() == 1
                        && mixed.skipped() == 2
                        && slots.get(EquipmentSlot.CHEST) == elytra
                        && slots.get(EquipmentSlot.FEET) == legs
                        && slots.get(EquipmentSlot.HEAD).isEmpty(),
                "skip unsupported, empty and wrong-slot items");
    }

    static void verify(HolderLookup.Provider lookup, RegistryOps<JsonElement> ops)
            throws Exception {
        var suits = Cosmetic.catalog().values().stream().filter(Cosmetic::armor).toList();
        check(
                suits.size() == 14 && suits.stream().filter(Cosmetic::modeledHead).count() == 10,
                "four classic and ten modeled suits");
        wornOutfit(suits, ops);
        for (String id : List.of("diver", "oni", "rose", "astral")) {
            var suit = Cosmetic.catalog().get("skin/armor/" + id);
            check(
                    suit != null
                            && suit.armor()
                            && suit.price() == 270
                            && suit.category().equals("盔甲套装"),
                    "one permanent offer for " + id);
        }
        for (String material :
                List.of(
                        "leather",
                        "chainmail",
                        "copper",
                        "iron",
                        "golden",
                        "diamond",
                        "netherite")) {
            for (String part : List.of("helmet", "chestplate", "leggings", "boots")) {
                var item =
                        new ItemStack(
                                BuiltInRegistries.ITEM.getValue(
                                        Identifier.parse("minecraft:" + material + "_" + part)));
                if (material.equals("leather"))
                    item.set(DataComponents.DYED_COLOR, new DyedItemColor(0x654321));
                roundTrip(item, part, suits);
            }
            var recipe = recipe(ops, "wings/" + material);
            var chest =
                    new ItemStack(
                            BuiltInRegistries.ITEM.getValue(
                                    Identifier.parse("minecraft:" + material + "_chestplate")));
            var winged = assemble(recipe, chest, new ItemStack(Items.ELYTRA));
            check(winged.has(DataComponents.GLIDER), "winged chestplate " + material);
            roundTrip(winged, "chestplate", suits);
            for (var suit : suits) {
                var painted = Wardrobe.apply(chest, suit);
                var wingedAfter = assemble(recipe, painted, new ItemStack(Items.ELYTRA));
                check(
                        ItemStack.matches(Wardrobe.apply(winged, suit), wingedAfter)
                                && ItemStack.matches(winged, Wardrobe.restore(wingedAfter))
                                && !painted.has(DataComponents.GLIDER),
                        "same skin and wings in either order " + material + " " + suit.key());
            }
        }
        roundTrip(new ItemStack(Items.TURTLE_HELMET), "helmet", suits);
        var hats = Cosmetic.catalog().values().stream().filter(Cosmetic::hat).toList();
        check(hats.size() == 6, "individual hats");
        for (var hat : hats) {
            var base = new ItemStack(Items.DIAMOND_HELMET);
            base.setDamageValue(7);
            var styled = Wardrobe.apply(Wardrobe.apply(base, suits.getLast()), hat);
            check(
                    hat.price() == 100
                            && styled.get(DataComponents.EQUIPPABLE).assetId().isEmpty()
                            && model(styled).equals("contribution:wardrobe/" + hat.key())
                            && ItemStack.matches(base, Wardrobe.restore(styled))
                            && ItemStack.matches(
                                    base,
                                    Wardrobe.restore(Wardrobe.apply(styled, suits.getFirst())))
                            && !Wardrobe.apply(new ItemStack(Items.TURTLE_HELMET), hat).isEmpty()
                            && Wardrobe.apply(new ItemStack(Items.DIAMOND_CHESTPLATE), hat)
                                    .isEmpty()
                            && Wardrobe.apply(new ItemStack(Items.ELYTRA), hat).isEmpty(),
                    "only ordinary helmets accept " + hat.key());
            styled.set(
                    DataComponents.ITEM_MODEL,
                    Identifier.parse("contribution:wardrobe/skin/hat/unknown"));
            check(
                    Wardrobe.apply(styled, hat).isEmpty() && Wardrobe.restore(styled).isEmpty(),
                    "foreign head model");
        }
        var original =
                ItemStackSpec.parse(lookup, "minecraft:diamond_chestplate[custom_data={sample:1}]");
        original.set(DataComponents.CUSTOM_NAME, Component.literal("保留名称"));
        original.set(DataComponents.DAMAGE, 17);
        original.enchant(
                lookup.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.UNBREAKING),
                3);
        original.set(
                DataComponents.TRIM,
                new ArmorTrim(
                        lookup.lookupOrThrow(Registries.TRIM_MATERIAL)
                                .getOrThrow(TrimMaterials.GOLD),
                        lookup.lookupOrThrow(Registries.TRIM_PATTERN)
                                .getOrThrow(TrimPatterns.SENTRY)));
        roundTrip(original, "chestplate", suits);
        var first = suits.getFirst();
        var changed = Wardrobe.apply(original, first);
        var upgraded = changed.transmuteCopy(Items.NETHERITE_CHESTPLATE);
        check(
                ItemStack.matches(
                        Wardrobe.restore(upgraded),
                        original.transmuteCopy(Items.NETHERITE_CHESTPLATE)),
                "smithing restores netherite model, asset and sound");
        var wings = assemble(recipe(ops, "wings/diamond"), original, new ItemStack(Items.ELYTRA));
        var reinforced =
                assemble(
                        recipe(ops, "reinforcement/diamond_chestplate"),
                        wings,
                        new ItemStack(Items.NETHERITE_CHESTPLATE));
        roundTrip(reinforced, "chestplate", suits);
        var upgradedWings = Wardrobe.apply(wings, first).transmuteCopy(Items.NETHERITE_CHESTPLATE);
        var restoredWings = Wardrobe.restore(upgradedWings);
        check(
                restoredWings.has(DataComponents.GLIDER)
                        && model(restoredWings).equals("contribution:winged/netherite")
                        && asset(restoredWings).equals("contribution:winged/netherite"),
                "smithing restores the current winged material");
        var themed =
                assemble(
                        recipe(ops, "armor/nano_winged"),
                        new ItemStack(Items.NETHERITE_CHESTPLATE),
                        new ItemStack(Items.ELYTRA));
        var gesture =
                ItemStackSpec.parse(
                        lookup,
                        "minecraft:leather_helmet[item_model='contribution:middle_finger']");
        var mismatched = changed.copy();
        mismatched.set(DataComponents.EQUIPPABLE, original.get(DataComponents.EQUIPPABLE));
        var wrongModel = original.copy();
        wrongModel.set(
                DataComponents.ITEM_MODEL,
                Identifier.parse("contribution:armor/quantum_chestplate"));
        for (var excluded :
                List.of(
                        gesture,
                        themed,
                        mismatched,
                        wrongModel,
                        new ItemStack(Items.ELYTRA),
                        new ItemStack(Items.DIAMOND_HORSE_ARMOR),
                        new ItemStack(Items.IRON_BOOTS, 2),
                        ItemStackSpec.parse(lookup, first.previewSpec()))) {
            var before = excluded.copy();
            check(
                    Wardrobe.apply(excluded, first).isEmpty()
                            && Wardrobe.restore(excluded).isEmpty()
                            && ItemStack.matches(before, excluded),
                    "special, malformed or invalid armor " + excluded);
        }
    }

    private static void roundTrip(ItemStack original, String part, List<Cosmetic> suits) {
        var before = original.copy();
        var current = original;
        for (var suit : suits) {
            current = Wardrobe.apply(current, suit);
            String set = suit.key().substring("skin/armor/".length());
            check(
                    !current.isEmpty()
                            && model(current)
                                    .equals("contribution:wardrobe/" + suit.key() + "_" + part)
                            && (suit.modeledHead() && part.equals("helmet")
                                    ? current.get(DataComponents.EQUIPPABLE).assetId().isEmpty()
                                    : asset(current)
                                            .equals(
                                                    "contribution:"
                                                            + set
                                                            + (original.has(DataComponents.GLIDER)
                                                                    ? "_winged"
                                                                    : ""))),
                    "per-part visuals " + suit.key() + " " + part);
            var same = current.copy();
            same.set(DataComponents.ITEM_MODEL, original.get(DataComponents.ITEM_MODEL));
            same.set(DataComponents.EQUIPPABLE, original.get(DataComponents.EQUIPPABLE));
            check(
                    ItemStack.matches(same, before)
                            && ItemStack.matches(original, before)
                            && ItemStack.matches(Wardrobe.restore(current), before),
                    "other components and original stack stay intact " + suit.key() + " " + part);
        }
    }

    private static String model(ItemStack stack) {
        return stack.get(DataComponents.ITEM_MODEL).toString();
    }

    private static String asset(ItemStack stack) {
        return stack.get(DataComponents.EQUIPPABLE).assetId().orElseThrow().identifier().toString();
    }

    private static SmithingTransformRecipe recipe(RegistryOps<JsonElement> ops, String name)
            throws Exception {
        return (SmithingTransformRecipe)
                Recipe.DIRECT_CODEC
                        .parse(
                                ops,
                                JsonParser.parseString(
                                        Files.readString(
                                                Path.of(
                                                        "src/main/resources/data/contribution/recipe/items/"
                                                                + name
                                                                + ".json"))))
                        .getOrThrow();
    }

    private static ItemStack assemble(
            SmithingTransformRecipe recipe, ItemStack item, ItemStack addition) {
        var result =
                recipe.assemble(
                        new SmithingRecipeInput(
                                new ItemStack(Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE),
                                item,
                                addition));
        SmithingUpgradeLore.merge(item, result, result.get(DataComponents.LORE));
        return result;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
