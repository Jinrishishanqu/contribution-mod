package cn.contribution.shop;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** A flight asset names both layers. No backup data or extra inventory is needed. */
public final class WingSkins {
    private static final String PREFIX = "flight/";
    private static final String SKIN = "skin/elytra/";
    private static final String ARMOR = "wardrobe/skin/armor/";
    private static final String CHEST = "_chestplate";

    private WingSkins() {}

    static Cosmetic applied(ItemStack stack) {
        if (!stack.has(DataComponents.GLIDER)) return null;
        var equip = stack.get(DataComponents.EQUIPPABLE);
        if (equip == null || equip.assetId().isEmpty()) return null;
        var id = equip.assetId().get().identifier();
        String path = id.getPath();
        if (!id.getNamespace().equals("contribution") || !path.startsWith(PREFIX)) return null;
        int end = path.indexOf('/', PREFIX.length());
        return Cosmetic.catalog()
                .get(SKIN + path.substring(PREFIX.length(), end < 0 ? path.length() : end));
    }

    static ItemStack apply(ItemStack stack, Cosmetic skin) {
        if (!skin.wings() || !skin.equals(Cosmetic.catalog().get(skin.key())))
            return ItemStack.EMPTY;
        return change(stack, skin);
    }

    public static ItemStack restore(ItemStack stack) {
        return applied(stack) == null ? ItemStack.EMPTY : change(stack, null);
    }

    private static Identifier asset(Cosmetic style, Identifier base) {
        if (style == null) return base;
        String suffix = base.getNamespace().equals("minecraft") ? "" : "/" + base.getPath();
        return Identifier.fromNamespaceAndPath(
                "contribution", PREFIX + style.key().substring(SKIN.length()) + suffix);
    }

    private static Identifier model(Cosmetic style) {
        return style == null
                ? Items.ELYTRA.components().get(DataComponents.ITEM_MODEL)
                : Identifier.fromNamespaceAndPath("contribution", "wardrobe/" + style.key());
    }

    private static ItemStack change(ItemStack stack, Cosmetic next) {
        var equipment = stack.get(DataComponents.EQUIPPABLE);
        var current = stack.get(DataComponents.ITEM_MODEL);
        if (stack.getCount() != 1
                || !stack.has(DataComponents.GLIDER)
                || current == null
                || equipment == null
                || equipment.slot() != EquipmentSlot.CHEST
                || equipment.assetId().isEmpty()) return ItemStack.EMPTY;
        var previous = applied(stack);
        var actual = equipment.assetId().get().identifier();
        Identifier base;
        if (stack.is(Items.ELYTRA)) {
            if (!current.equals(model(previous))) return ItemStack.EMPTY;
            base =
                    Items.ELYTRA
                            .components()
                            .get(DataComponents.EQUIPPABLE)
                            .assetId()
                            .orElseThrow()
                            .identifier();
            current = model(next);
        } else {
            base = chestLayer(stack, current);
            if (base == null) return ItemStack.EMPTY;
        }
        if (!actual.equals(asset(previous, base))) return ItemStack.EMPTY;
        return Wardrobe.withVisuals(
                stack, current, asset(next, base), equipment, equipment.equipSound());
    }

    /** Accept only the mod's ordinary winged chestplates and known matching suit models. */
    private static Identifier chestLayer(ItemStack stack, Identifier model) {
        var type = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!type.getNamespace().equals("minecraft")
                || !type.getPath().endsWith(CHEST)
                || !model.getNamespace().equals("contribution")) return null;
        String material = type.getPath().substring(0, type.getPath().length() - CHEST.length());
        switch (material) {
            case "leather", "chainmail", "copper", "iron", "golden", "diamond", "netherite" -> {}
            default -> {
                return null;
            }
        }
        String path = model.getPath();
        if (path.equals("winged/" + material)
                || (material.equals("netherite") && path.equals("winged/diamond"))) return model;
        if (!path.startsWith(ARMOR)
                || !path.endsWith(CHEST)
                || path.length() <= ARMOR.length() + CHEST.length()) return null;
        String suit = path.substring(ARMOR.length(), path.length() - CHEST.length());
        return Cosmetic.catalog().containsKey("skin/armor/" + suit)
                ? Identifier.fromNamespaceAndPath("contribution", suit + "_winged")
                : null;
    }

    /** Called after the suit layer has been restored on the smithing result. */
    public static void transfer(ItemStack addition, ItemStack output) {
        if (!addition.is(Items.ELYTRA) || !output.has(DataComponents.GLIDER)) return;
        var style = applied(addition);
        if (style == null || restore(addition).isEmpty()) return;
        var dressed = apply(output, style);
        if (!dressed.isEmpty())
            output.set(DataComponents.EQUIPPABLE, dressed.get(DataComponents.EQUIPPABLE));
    }
}
