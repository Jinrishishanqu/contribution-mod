package cn.contribution.industry;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.IdentityHashMap;
import java.util.Optional;

public final class ProductionClassifier {
    private static final ThreadLocal<FurnaceCache> FURNACE =
            ThreadLocal.withInitial(FurnaceCache::new);

    /** Match the active snapshot once per item, including outputs outside the four tags. */
    static final class FurnaceCache {
        private RuleSnapshot epoch;
        private final IdentityHashMap<Item, Optional<String>> values = new IdentityHashMap<>();

        String lookup(RuleSnapshot current, Item item) {
            if (epoch != current) {
                values.clear();
                epoch = current;
            }
            var result = values.get(item);
            if (result == null) {
                var id = BuiltInRegistries.ITEM.getKey(item);
                result = Optional.ofNullable(current.production.get(id.toString()));
                values.put(item, result);
            }
            return result.orElse(null);
        }
    }

    private static final TagKey<Item> MINERAL = tag("process_furnace_mineral");
    private static final TagKey<Item> CHEMICAL = tag("process_furnace_chemical");
    private static final TagKey<Item> MATERIAL = tag("process_furnace_material");
    private static final TagKey<Item> FOOD = tag("process_furnace_food");

    private ProductionClassifier() {}

    public static String furnaceEvent(ItemStack output) {
        RuleSnapshot current = RuleManager.current();
        if (current != null) return FURNACE.get().lookup(current, output.getItem());
        var holder = output.getItem().builtInRegistryHolder();
        if (holder.is(MINERAL)) return "contribution:process/furnace/mineral_output";
        if (holder.is(CHEMICAL)) return "contribution:process/furnace/chemical_output";
        if (holder.is(MATERIAL)) return "contribution:process/furnace/material_output";
        if (holder.is(FOOD)) return "contribution:process/furnace/food_output";
        return null;
    }

    private static TagKey<Item> tag(String path) {
        return TagKey.create(
                Registries.ITEM, Identifier.fromNamespaceAndPath("contribution", path));
    }
}
