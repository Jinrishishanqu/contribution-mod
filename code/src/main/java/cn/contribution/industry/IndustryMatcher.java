package cn.contribution.industry;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.Optional;

public final class IndustryMatcher {
    public enum Action {
        CRAFT,
        PLACE,
        MINE,
        USE,
        INTERACT;

        private final String ruleName = name().toLowerCase(java.util.Locale.ROOT);
    }

    private IndustryMatcher() {}

    // A snapshot stays immutable for an entire rules epoch. Cache both hits and misses by
    // registry identity, so repeated digging does not format identifiers or walk sorted maps.
    private static final ThreadLocal<MatchCache> CACHE = ThreadLocal.withInitial(MatchCache::new);

    private static final class MatchCache {
        RuleSnapshot snapshot;
        final EnumMap<Action, IdentityHashMap<Object, Optional<BuiltInIndustry>>> actions =
                new EnumMap<>(Action.class);

        Optional<BuiltInIndustry> lookup(
                RuleSnapshot current, Action action, ItemStack item, BlockState block) {
            if (snapshot != current) {
                snapshot = current;
                actions.clear();
            }
            var cache = actions.computeIfAbsent(action, unused -> new IdentityHashMap<>());
            Object value = item != null ? item.getItem() : block.getBlock();
            var hit = cache.get(value);
            if (hit != null) return hit;
            String id =
                    item != null
                            ? net.minecraft.core.registries.BuiltInRegistries.ITEM
                                    .getKey(item.getItem())
                                    .toString()
                            : net.minecraft.core.registries.BuiltInRegistries.BLOCK
                                    .getKey(block.getBlock())
                                    .toString();
            var result = current.match(action.ruleName, id);
            cache.put(value, result);
            return result;
        }
    }

    public static Optional<BuiltInIndustry> match(Action action, ItemStack item, BlockState block) {
        RuleSnapshot snapshot = RuleManager.current();
        if (snapshot != null) return CACHE.get().lookup(snapshot, action, item, block);
        for (var entry : IndustryRegistry.builtIns().entrySet()) {
            IndustryTagSet tags = entry.getValue();
            boolean matched =
                    switch (action) {
                        case CRAFT ->
                                item != null
                                        && item.getItem().builtInRegistryHolder().is(tags.craft());
                        case PLACE ->
                                block != null
                                        && block.getBlock()
                                                .builtInRegistryHolder()
                                                .is(tags.place());
                        case MINE ->
                                block != null
                                        && block.getBlock().builtInRegistryHolder().is(tags.mine());
                        case USE, INTERACT -> false;
                    };
            if (matched) {
                return Optional.of(entry.getKey());
            }
        }
        return Optional.empty();
    }
}
