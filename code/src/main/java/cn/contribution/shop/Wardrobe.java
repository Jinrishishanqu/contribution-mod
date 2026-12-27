package cn.contribution.shop;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.equipment.EquipmentAssets;
import net.minecraft.world.item.equipment.Equippable;

import java.util.Optional;
import java.util.Set;

/**
 * Pure stack transformations. Previews use detached copies. Equipping real items requires
 * server-side ownership checks.
 */
public final class Wardrobe {
    private static final String PREFIX = "wardrobe/";
    private static final String ARMOR_MODEL = PREFIX + "skin/armor/";
    private static final String HAT_MODEL = PREFIX + "skin/hat/";
    private static final String BACKUP = "contribution:wardrobe_original_model";
    private static final String EMPTY_DATA = "contribution:wardrobe_empty_data";

    private Wardrobe() {}

    private static boolean matches(Identifier type, String family) {
        if (!type.getNamespace().equals("minecraft")) return false;
        String path = type.getPath();
        return switch (family) {
            case "bow", "crossbow", "fishing_rod", "mace" -> path.equals(family);
            case "sword", "axe", "pickaxe", "hoe", "shovel", "spear" -> {
                int split = path.indexOf('_');
                yield split > 0
                        && path.substring(split + 1).equals(family)
                        && switch (path.substring(0, split)) {
                            case "wooden",
                                    "stone",
                                    "copper",
                                    "iron",
                                    "golden",
                                    "diamond",
                                    "netherite" ->
                                    true;
                            default -> false;
                        };
            }
            default -> false;
        };
    }

    public static ItemStack apply(ItemStack original, Cosmetic skin) {
        if (original.isEmpty() || original.getCount() != 1 || !skin.skin()) return ItemStack.EMPTY;
        Identifier type = BuiltInRegistries.ITEM.getKey(original.getItem());
        if (skin.wings()) return WingSkins.apply(original, skin);
        if (skin.armor() || skin.hat()) {
            var wings = WingSkins.applied(original);
            if (wings == null) return armor(original, type, skin);
            var clean = WingSkins.restore(original);
            if (clean.isEmpty()) return ItemStack.EMPTY;
            var dressed = armor(clean, type, skin);
            return dressed.isEmpty() ? ItemStack.EMPTY : WingSkins.apply(dressed, wings);
        }
        if (!matches(type, skin.family())) return ItemStack.EMPTY;
        ItemStack changed = original.copy();
        var model = original.get(DataComponents.ITEM_MODEL);
        if (!inWardrobe(model)) {
            var tags =
                    original.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
            if (tags.contains(BACKUP) || tags.contains(EMPTY_DATA)) return ItemStack.EMPTY;
            // Ordinary tools need no marker. This also restores their own new material after
            // a vanilla upgrade, rather than re-introducing a stale diamond model.
            if (model == null
                    || !model.equals(
                            original.getItem().components().get(DataComponents.ITEM_MODEL))) {
                if (tags.isEmpty() && original.has(DataComponents.CUSTOM_DATA))
                    tags.putBoolean(EMPTY_DATA, true);
                tags.putString(BACKUP, model == null ? "" : model.toString());
                changed.set(DataComponents.CUSTOM_DATA, CustomData.of(tags));
            }
        }
        changed.set(
                DataComponents.ITEM_MODEL,
                Identifier.fromNamespaceAndPath("contribution", PREFIX + skin.key()));
        return changed;
    }

    /** A winged chestplate can carry two independent, permanent unlocks. */
    record Layers(Cosmetic base, Cosmetic wings) {
        private static boolean locked(Cosmetic skin, Set<String> owned) {
            return skin != null && !owned.contains(skin.key());
        }

        // EMPTY means no safe change, never remove the stack. Reuse all manual restore checks.
        ItemStack restoreLocked(ItemStack stack, Set<String> owned) {
            if (!locked(base, owned))
                return locked(wings, owned) ? WingSkins.restore(stack) : ItemStack.EMPTY;
            var restored = Wardrobe.restore(stack);
            if (restored.isEmpty() || wings == null || locked(wings, owned)) return restored;
            return WingSkins.apply(restored, wings);
        }

        Cosmetic firstLocked(Set<String> owned) {
            return locked(base, owned) ? base : locked(wings, owned) ? wings : null;
        }
    }

    /**
     * Read only the catalog keys used by the wardrobe. No lore, names or other model namespaces.
     */
    static Layers layers(ItemStack stack) {
        if (stack.isEmpty() || stack.getCount() != 1) return null;
        var wings = WingSkins.applied(stack);
        var model = stack.get(DataComponents.ITEM_MODEL);
        if (!inWardrobe(model)) return wings == null ? null : new Layers(null, wings);
        String key = model.getPath().substring(PREFIX.length());
        if (model.getPath().startsWith(ARMOR_MODEL)) {
            int part = key.lastIndexOf('_');
            if (part < 0) return null;
            key = key.substring(0, part);
        }
        var skin = Cosmetic.catalog().get(key);
        if (skin == null) return null;
        if (skin.wings()) return skin.equals(wings) ? new Layers(null, wings) : null;
        if (!skin.wearable()
                && !matches(BuiltInRegistries.ITEM.getKey(stack.getItem()), skin.family()))
            return null;
        return new Layers(skin, wings);
    }

    public static ItemStack restore(ItemStack original) {
        if (original.isEmpty()) return ItemStack.EMPTY;
        var bare = WingSkins.restore(original);
        if (!bare.isEmpty()) {
            var armor = restore(bare);
            return armor.isEmpty() ? bare : armor;
        }
        var model = original.get(DataComponents.ITEM_MODEL);
        if (inWardrobe(model) && model.getPath().startsWith(PREFIX + "skin/elytra/"))
            return ItemStack.EMPTY;
        if (!inWardrobe(model)) return ItemStack.EMPTY;
        if (model.getPath().startsWith(ARMOR_MODEL) || model.getPath().startsWith(HAT_MODEL))
            return armor(original, BuiltInRegistries.ITEM.getKey(original.getItem()), null);
        ItemStack changed = original.copy();
        var tags = original.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        Identifier previous = original.getItem().components().get(DataComponents.ITEM_MODEL);
        if (tags.contains(BACKUP)) {
            var raw = tags.getString(BACKUP);
            if (raw.isEmpty()) return ItemStack.EMPTY;
            previous = raw.get().isEmpty() ? null : Identifier.tryParse(raw.get());
            if (!raw.get().isEmpty() && previous == null) return ItemStack.EMPTY;
            tags.remove(BACKUP);
            boolean preserveEmpty = tags.getBooleanOr(EMPTY_DATA, false);
            if (preserveEmpty) tags.remove(EMPTY_DATA);
            if (tags.isEmpty() && !preserveEmpty) changed.remove(DataComponents.CUSTOM_DATA);
            else changed.set(DataComponents.CUSTOM_DATA, CustomData.of(tags));
        }
        if (previous == null) changed.remove(DataComponents.ITEM_MODEL);
        else changed.set(DataComponents.ITEM_MODEL, previous);
        return changed;
    }

    /** Carry the applied chestplate skin across the two visual overrides in a wings recipe. */
    public static void preserveWingedSkin(ItemStack base, ItemStack output) {
        if (!output.is(base.getItem()) || !output.has(DataComponents.GLIDER)) return;
        var model = base.get(DataComponents.ITEM_MODEL);
        var equip = base.get(DataComponents.EQUIPPABLE);
        if (!inWardrobe(model)
                || equip == null
                || equip.assetId().isEmpty()
                || equip.slot() != net.minecraft.world.entity.EquipmentSlot.CHEST) return;
        var skin =
                appliedSuit(
                        model,
                        equip.assetId().get().identifier(),
                        "chestplate",
                        base.has(DataComponents.GLIDER) ? "_winged" : "");
        if (skin == null) return;
        var type = BuiltInRegistries.ITEM.getKey(base.getItem());
        var winged = armor(output, type, skin);
        if (winged.isEmpty()) return;
        output.set(DataComponents.ITEM_MODEL, winged.get(DataComponents.ITEM_MODEL));
        output.set(DataComponents.EQUIPPABLE, winged.get(DataComponents.EQUIPPABLE));
    }

    private static Cosmetic appliedSuit(
            Identifier model, Identifier asset, String part, String wingSuffix) {
        String suffix = "_" + part;
        String key = model.getPath();
        if (!key.startsWith(ARMOR_MODEL)
                || !key.endsWith(suffix)
                || key.length() <= ARMOR_MODEL.length() + suffix.length()) return null;
        String set = key.substring(ARMOR_MODEL.length(), key.length() - suffix.length());
        if (!asset.equals(Identifier.fromNamespaceAndPath("contribution", set + wingSuffix)))
            return null;
        return Cosmetic.catalog().get("skin/armor/" + set);
    }

    /** A suit is one entitlement. Only the target part's two visual components are changed. */
    private static ItemStack armor(ItemStack stack, Identifier type, Cosmetic skin) {
        if (stack.getCount() != 1 || !type.getNamespace().equals("minecraft"))
            return ItemStack.EMPTY;
        if (skin != null && !skin.equals(Cosmetic.catalog().get(skin.key())))
            return ItemStack.EMPTY;
        String path = type.getPath();
        int separator = path.indexOf('_');
        if (separator < 1) return ItemStack.EMPTY;
        String material = path.substring(0, separator);
        String part = path.substring(separator + 1);
        switch (material) {
            case "leather", "chainmail", "copper", "iron", "golden", "diamond", "netherite" -> {}
            case "turtle" -> {
                if (!part.equals("helmet")) return ItemStack.EMPTY;
            }
            default -> {
                return ItemStack.EMPTY;
            }
        }
        switch (part) {
            case "helmet", "chestplate", "leggings", "boots" -> {}
            default -> {
                return ItemStack.EMPTY;
            }
        }

        boolean helmet = part.equals("helmet");
        if (skin != null && skin.hat() && !helmet) return ItemStack.EMPTY;
        boolean wings = stack.has(DataComponents.GLIDER);
        if (wings && !part.equals("chestplate")) return ItemStack.EMPTY;
        var defaults = stack.getItem().components();
        var base = defaults.get(DataComponents.EQUIPPABLE);
        var current = stack.get(DataComponents.EQUIPPABLE);
        var model = stack.get(DataComponents.ITEM_MODEL);
        if (base == null
                || current == null
                || model == null
                || current.slot() != base.slot()
                || base.assetId().isEmpty()) return ItemStack.EMPTY;
        Identifier asset = current.assetId().map(ResourceKey::identifier).orElse(null);
        Identifier baseModel =
                wings
                        ? Identifier.fromNamespaceAndPath("contribution", "winged/" + material)
                        : defaults.get(DataComponents.ITEM_MODEL);
        Identifier baseAsset = wings ? baseModel : base.assetId().get().identifier();
        String wingSuffix = wings ? "_winged" : "";
        boolean wearing = inWardrobe(model);
        // A vanilla smithing upgrade copies the component patch from the diamond item.
        boolean oldWings =
                wings
                        && material.equals("netherite")
                        && model.equals(asset)
                        && model.equals(Identifier.parse("contribution:winged/diamond"));
        if (wearing) {
            if (asset == null) {
                if (!helmet || !appliedHead(model)) return ItemStack.EMPTY;
            } else {
                var previous = appliedSuit(model, asset, part, wingSuffix);
                if (previous == null || (helmet && previous.modeledHead())) return ItemStack.EMPTY;
            }
        } else if (skin == null
                || (!oldWings && (!model.equals(baseModel) || !baseAsset.equals(asset)))) {
            // Do not overwrite hats, gesture items, themed suits or other custom armor assets.
            return ItemStack.EMPTY;
        }

        if (skin != null) {
            String pathForPart = PREFIX + skin.key() + (skin.hat() ? "" : "_" + part);
            baseModel = Identifier.fromNamespaceAndPath("contribution", pathForPart);
            // With no equipment asset, vanilla's CustomHeadLayer renders the item in HEAD
            // context. Keep the slot, sound, durability and all other components unchanged.
            baseAsset =
                    helmet && skin.modeledHead()
                            ? null
                            : Identifier.fromNamespaceAndPath(
                                    "contribution",
                                    skin.key().substring("skin/armor/".length()) + wingSuffix);
        }
        var sound = current.equipSound();
        if (material.equals("netherite") && sound.equals(SoundEvents.ARMOR_EQUIP_DIAMOND)) {
            if (!wearing && !oldWings) return ItemStack.EMPTY;
            sound = base.equipSound();
        }
        return withVisuals(stack, baseModel, baseAsset, current, sound);
    }

    static ItemStack withVisuals(
            ItemStack stack,
            Identifier baseModel,
            Identifier baseAsset,
            Equippable current,
            net.minecraft.core.Holder<net.minecraft.sounds.SoundEvent> sound) {
        ItemStack result = stack.copy();
        result.set(DataComponents.ITEM_MODEL, baseModel);
        result.set(
                DataComponents.EQUIPPABLE,
                new Equippable(
                        current.slot(),
                        sound,
                        Optional.ofNullable(baseAsset)
                                .map(id -> ResourceKey.create(EquipmentAssets.ROOT_ID, id)),
                        current.cameraOverlay(),
                        current.allowedEntities(),
                        current.dispensable(),
                        current.swappable(),
                        current.damageOnHurt(),
                        current.equipOnInteract(),
                        current.canBeSheared(),
                        current.shearingSound()));
        return result;
    }

    private static boolean appliedHead(Identifier model) {
        String path = model.getPath();
        if (path.startsWith(ARMOR_MODEL) && path.endsWith("_helmet")) {
            path = path.substring(0, path.length() - "_helmet".length());
        } else if (!path.startsWith(HAT_MODEL)) return false;
        var previous = Cosmetic.catalog().get(path.substring(PREFIX.length()));
        return previous != null && previous.modeledHead();
    }

    private static boolean inWardrobe(Identifier model) {
        return model != null
                && model.getNamespace().equals("contribution")
                && model.getPath().startsWith(PREFIX + "skin/");
    }
}
