package cn.contribution.industry.activity;

import cn.contribution.industry.BuiltInIndustry;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.PitcherCropBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Compiles packaged personal reward rules once. Registry objects are bound separately, so database
 * replay, configuration hashing and event lookups work without starting Minecraft.
 */
public final class ActivityRules {
    private static final String RESOURCE = "/contribution/activity-rules.json";
    private static final Catalog RULES = load();

    private ActivityRules() {}

    public static byte[] hash() {
        return RULES.hash.clone();
    }

    public static ActivityRule byKey(String key) {
        return RULES.byKey.get(key);
    }

    public static ActivityRule event(String id) {
        return RULES.events.get(id);
    }

    public static ActivityRule distance(String mode) {
        return RULES.distances.get(mode);
    }

    /** Resolve and validate the registry bindings at startup, off the first player action. */
    public static void bootstrap() {
        Holder.INDEX.getClass();
    }

    public static ActivityRule mine(BlockState state) {
        Block block = state.getBlock();
        if (!mature(block, state)) return null;
        return Holder.INDEX.mine.get(block);
    }

    public static ActivityRule premium(BlockState state) {
        return Holder.INDEX.premium.get(state.getBlock());
    }

    public static ActivityRule place(BlockState state) {
        return Holder.INDEX.place.get(state.getBlock());
    }

    public static ActivityRule use(ItemStack stack) {
        return stack.isEmpty() ? null : Holder.INDEX.use.get(stack.getItem());
    }

    /** For cut stone and other outputs which cannot conceal a restricted recipe. */
    public static ActivityRule craft(ItemStack stack) {
        return craft(stack, null);
    }

    /**
     * Keyed recipes must match both the approved recipe and the actual output. Copying a pattern,
     * unpacking a storage block, repairing gear or tinting armour must not issue a fresh item
     * award.
     */
    public static ActivityRule craft(ItemStack stack, Identifier recipe) {
        if (stack.isEmpty()) return null;
        RegistryIndex index = Holder.INDEX;
        Item item = stack.getItem();
        if (recipe == null) {
            return stack.isDamageableItem() ? null : index.unambiguous.get(item);
        }
        ActivityRule expected = index.recipes.get(recipe);
        if (expected == null) return null;
        if (expected == index.speaker) {
            return item == Items.FIREWORK_STAR && matches(stack, index.speakerMarker)
                    ? expected
                    : null;
        }
        if (expected != index.craft.get(item)) return null;
        if (item == Items.GUNPOWDER && !matches(stack, index.dudMarker)) return null;
        return expected;
    }

    private static boolean matches(ItemStack stack, CompoundTag marker) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.matchedBy(marker);
    }

    private static boolean mature(Block block, BlockState state) {
        if (block instanceof CropBlock crop) return crop.isMaxAge(state);
        if (block instanceof CocoaBlock)
            return state.getValue(CocoaBlock.AGE) == CocoaBlock.MAX_AGE;
        if (block instanceof NetherWartBlock)
            return state.getValue(NetherWartBlock.AGE) == NetherWartBlock.MAX_AGE;
        if (block instanceof PitcherCropBlock)
            return state.getValue(PitcherCropBlock.AGE) == PitcherCropBlock.MAX_AGE;
        if (block instanceof SweetBerryBushBlock)
            return state.getValue(SweetBerryBushBlock.AGE) == SweetBerryBushBlock.MAX_AGE;
        return true;
    }

    private static final class Holder {
        static final RegistryIndex INDEX = new RegistryIndex();
    }

    /**
     * Reference-identity lookups avoid allocating registry names or traversing tags in game ticks.
     */
    private static final class RegistryIndex {
        final Map<Block, ActivityRule> mine = bind("mine", BuiltInRegistries.BLOCK);
        final Map<Block, ActivityRule> premium = bind("premium", BuiltInRegistries.BLOCK);
        final Map<Block, ActivityRule> place = bind("place", BuiltInRegistries.BLOCK);
        final Map<Item, ActivityRule> use = bind("use", BuiltInRegistries.ITEM);
        final Map<Item, ActivityRule> craft = bind("craft", BuiltInRegistries.ITEM);
        final Map<Item, ActivityRule> unambiguous = new IdentityHashMap<>(craft);
        final Map<Identifier, ActivityRule> recipes = new HashMap<>();
        final ActivityRule speaker = byKey("recipe/contribution:items/speaker");
        final CompoundTag speakerMarker = marker("speaker");
        final CompoundTag dudMarker = marker("dud");

        RegistryIndex() {
            if (!mine.keySet().containsAll(premium.keySet()))
                throw new IllegalStateException("Missing ordinary mining rule");
            for (String id : RULES.requiresRecipe) {
                Item item = BuiltInRegistries.ITEM.getOptional(Identifier.parse(id)).orElseThrow();
                if (unambiguous.remove(item) == null)
                    throw new IllegalStateException("Missing restricted craft rule: " + id);
            }
            RULES.recipes.forEach((id, rule) -> recipes.put(Identifier.parse(id), rule));
        }

        private static CompoundTag marker(String name) {
            var tag = new CompoundTag();
            tag.putString("contribution:item", name);
            return tag;
        }

        private static <T> Map<T, ActivityRule> bind(String action, Registry<T> registry) {
            var result = new IdentityHashMap<T, ActivityRule>();
            String prefix = action + "/";
            for (ActivityRule rule : RULES.byKey.values()) {
                if (!rule.key().startsWith(prefix)) continue;
                Identifier id = Identifier.parse(rule.key().substring(prefix.length()));
                T object =
                        registry.getOptional(id)
                                .orElseThrow(
                                        () ->
                                                new IllegalStateException(
                                                        "Unregistered " + rule.key()));
                if (result.put(object, rule) != null)
                    throw new IllegalStateException("Duplicate registry mapping " + rule.key());
            }
            return result;
        }
    }

    private static final class Catalog {
        final Map<String, ActivityRule> byKey = new HashMap<>();
        final Map<String, ActivityRule> events = new HashMap<>();
        final Map<String, ActivityRule> distances = new HashMap<>();
        final Map<String, ActivityRule> recipes = new HashMap<>();
        final Set<String> requiresRecipe = new HashSet<>();
        final byte[] hash;

        Catalog(JsonObject root, byte[] hash) {
            this.hash = hash;
            Map<String, BuiltInIndustry> industries = new HashMap<>();
            for (var value : BuiltInIndustry.values())
                industries.put("contribution:" + value.path(), value);
            Set<String> aliasesOnly = new HashSet<>();
            for (var id : root.getAsJsonArray("no_matching_recipe_name"))
                aliasesOnly.add(id.getAsString());
            for (var id : root.getAsJsonArray("requires_recipe"))
                requiresRecipe.add(id.getAsString());
            for (String action :
                    List.of("mine", "premium", "place", "craft", "use", "recipe", "event")) {
                for (var value : root.getAsJsonArray(action)) {
                    var tier = value.getAsJsonObject();
                    var industry = industries.get(tier.get("industry").getAsString());
                    var group = ActivityGroup.valueOf(tier.get("group").getAsString());
                    int unitSize = tier.get("unit_size").getAsBigDecimal().intValueExact();
                    int unitValue = tier.get("unit_value").getAsBigDecimal().intValueExact();
                    for (var name : tier.getAsJsonArray("ids")) {
                        String id = name.getAsString();
                        String key = action.equals("event") ? id : action + "/" + id;
                        var rule = new ActivityRule(key, industry, group, unitSize, unitValue);
                        if (byKey.putIfAbsent(key, rule) != null)
                            throw new IllegalStateException("Duplicate activity rule: " + key);
                        switch (action) {
                            case "event" -> {
                                if (!id.startsWith("contribution:"))
                                    throw new IllegalStateException("Invalid event: " + id);
                                events.put(id, rule);
                                if (id.startsWith("contribution:logistics/distance/")
                                        || id.startsWith("contribution:travel/")) {
                                    String mode = id.substring(id.lastIndexOf('/') + 1);
                                    if (unitSize != 100_000_000
                                            || distances.put(mode, rule) != null)
                                        throw new IllegalStateException(
                                                "Invalid distance rule: " + id);
                                }
                            }
                            case "craft" -> {
                                if (!aliasesOnly.remove(id)) addRecipe(id, rule);
                            }
                            case "recipe" -> addRecipe(id, rule);
                        }
                    }
                }
            }
            if (!aliasesOnly.isEmpty())
                throw new IllegalStateException("Missing crafts " + aliasesOnly);
            for (var alias : root.getAsJsonObject("recipe_aliases").entrySet()) {
                addRecipe(alias.getKey(), byKey.get("craft/" + alias.getValue().getAsString()));
            }
        }

        private void addRecipe(String id, ActivityRule rule) {
            if (rule == null || recipes.putIfAbsent(id, rule) != null)
                throw new IllegalStateException("Invalid or duplicate activity recipe " + id);
        }
    }

    private static Catalog load() {
        try (var stream = ActivityRules.class.getResourceAsStream(RESOURCE)) {
            if (stream == null) throw new IllegalStateException("Missing " + RESOURCE);
            byte[] bytes = stream.readAllBytes();
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(bytes);
            for (ActivityGroup group : ActivityGroup.values()) {
                String value =
                        group.name()
                                + ":"
                                + group.limit()
                                + ":"
                                + group.twentieths()
                                + ":"
                                + group.hourlyCap()
                                + ":"
                                + group.dailyCap();
                digest.update(value.getBytes(StandardCharsets.UTF_8));
            }
            return new Catalog(
                    JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8))
                            .getAsJsonObject(),
                    digest.digest());
        } catch (IOException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("Cannot load " + RESOURCE, e);
        }
    }
}
