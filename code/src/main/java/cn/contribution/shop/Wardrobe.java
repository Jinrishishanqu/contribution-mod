package cn.contribution.shop;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/**
 * Pure stack transformations, called on the server thread only after ownership has been checked.
 */
public final class Wardrobe {
    private static final String PREFIX = "wardrobe/";
    private static final String BACKUP = "contribution:wardrobe_original_model";

    private Wardrobe() {}

    public static ItemStack apply(ItemStack original, Cosmetic skin) {
        if (original.isEmpty() || original.getCount() != 1 || !skin.skin()) return ItemStack.EMPTY;
        Identifier type = BuiltInRegistries.ITEM.getKey(original.getItem());
        if (!type.getNamespace().equals("minecraft")
                || !type.getPath()
                        .matches(
                                "(wooden|stone|copper|iron|golden|diamond|netherite)_"
                                        + skin.family())) return ItemStack.EMPTY;
        ItemStack changed = original.copy();
        var model = original.get(DataComponents.ITEM_MODEL);
        if (!inWardrobe(model)) {
            var tags =
                    original.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
            if (tags.contains(BACKUP)) return ItemStack.EMPTY;
            // Ordinary tools need no marker. This also restores their own new material after
            // a vanilla upgrade, rather than re-introducing a stale diamond model.
            if (model == null
                    || !model.equals(
                            original.getItem().components().get(DataComponents.ITEM_MODEL))) {
                tags.putString(BACKUP, model == null ? "" : model.toString());
                changed.set(DataComponents.CUSTOM_DATA, CustomData.of(tags));
            }
        }
        changed.set(
                DataComponents.ITEM_MODEL,
                Identifier.fromNamespaceAndPath("contribution", PREFIX + skin.key()));
        return changed;
    }

    public static ItemStack restore(ItemStack original) {
        if (original.isEmpty() || !inWardrobe(original.get(DataComponents.ITEM_MODEL)))
            return ItemStack.EMPTY;
        ItemStack changed = original.copy();
        var tags = original.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        Identifier previous = original.getItem().components().get(DataComponents.ITEM_MODEL);
        if (tags.contains(BACKUP)) {
            var raw = tags.getString(BACKUP);
            if (raw.isEmpty()) return ItemStack.EMPTY;
            previous = raw.get().isEmpty() ? null : Identifier.tryParse(raw.get());
            if (!raw.get().isEmpty() && previous == null) return ItemStack.EMPTY;
            tags.remove(BACKUP);
            if (tags.isEmpty()) changed.remove(DataComponents.CUSTOM_DATA);
            else changed.set(DataComponents.CUSTOM_DATA, CustomData.of(tags));
        }
        if (previous == null) changed.remove(DataComponents.ITEM_MODEL);
        else changed.set(DataComponents.ITEM_MODEL, previous);
        return changed;
    }

    private static boolean inWardrobe(Identifier model) {
        return model != null
                && model.getNamespace().equals("contribution")
                && model.getPath().startsWith(PREFIX + "skin/");
    }
}
