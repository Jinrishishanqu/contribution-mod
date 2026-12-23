package cn.contribution.items;

import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemCooldowns;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.UseCooldown;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Shop metadata stays available without Minecraft bootstrap. Only use events touch the registry.
 */
public final class FunItems {
    private static final String GROUP = "contribution:fun";
    private static final float SECONDS = 1.5f;

    public record Entry(String key, String name, String itemId, int price, String description) {
        public String spec() {
            return itemId
                    + "[max_stack_size=1,item_name='"
                    + name
                    + "',item_model='"
                    + GROUP
                    + "/"
                    + key
                    + "',custom_data={'"
                    + GROUP
                    + "':'"
                    + key
                    + "'},use_cooldown={seconds:"
                    + SECONDS
                    + "f,cooldown_group:'"
                    + GROUP
                    + "'},lore=['"
                    + description
                    + "','仅自己可见可听 · 共用冷却 1.5 秒','请勿作为合成材料使用']]";
        }
    }

    private static final List<Entry> CATALOG =
            List.of(
                    new Entry(
                            "sugar_die", "方糖骰子", "minecraft:clay_ball", 40, "右键掷一颗六面骰，潜行右键掷两颗并求和。"),
                    new Entry("sun_coin", "日月硬币", "minecraft:brick", 45, "右键抛一次看日月，潜行右键三投两胜。"),
                    new Entry("star_prism", "星屑棱镜", "minecraft:flint", 60, "右键绽开一圈星屑，潜行右键折出双色星芒。"),
                    new Entry(
                            "wind_chime",
                            "青羽风铃",
                            "minecraft:feather",
                            65,
                            "右键奏出明亮的大三和弦，潜行右键改奏小三和弦。"));

    private FunItems() {}

    public static List<Entry> catalog() {
        return CATALOG;
    }

    private record Token(Entry entry, Item base, CustomData marker) {
        private static final UseCooldown COOLDOWN =
                new UseCooldown(SECONDS, Optional.of(Identifier.parse(GROUP)));
        private static final Map<Identifier, Token> MODELS = models();

        private static Map<Identifier, Token> models() {
            var result = new HashMap<Identifier, Token>();
            for (Entry entry : CATALOG) {
                var data = new CompoundTag();
                data.putString(GROUP, entry.key());
                var base =
                        BuiltInRegistries.ITEM
                                .getOptional(Identifier.parse(entry.itemId()))
                                .orElseThrow();
                result.put(
                        Identifier.parse(GROUP + "/" + entry.key()),
                        new Token(entry, base, CustomData.of(data)));
            }
            return Map.copyOf(result);
        }
    }

    /** Neither the displayed name nor a model alone can trigger an effect. */
    static Entry match(ItemStack stack) {
        var data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null || stack.getCount() != 1 || stack.getMaxStackSize() != 1) return null;
        Identifier model = stack.get(DataComponents.ITEM_MODEL);
        if (model == null) return null;
        Token token = Token.MODELS.get(model);
        if (token == null
                || !stack.is(token.base())
                || !token.marker().equals(data)
                || !Token.COOLDOWN.equals(stack.get(DataComponents.USE_COOLDOWN))) return null;
        return token.entry();
    }

    public static void initialize() {
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> use(player, hand));
        UseItemCallback.EVENT.register((player, level, hand) -> use(player, hand));
    }

    private static InteractionResult use(Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        Entry entry = match(held);
        if (entry == null || !player.isAlive()) return InteractionResult.PASS;
        boolean client = player.level().isClientSide();
        if (!client && !(player instanceof ServerPlayer)) return InteractionResult.PASS;
        return activate(
                held,
                player.getCooldowns(),
                player.isSpectator(),
                client,
                () -> {
                    var random = ThreadLocalRandom.current();
                    FunEffect.draw(entry, player.isSecondaryUseActive(), random)
                            .show((ServerPlayer) player, random);
                });
    }

    // Vanilla clients may send both a block interaction and an air interaction for one click.
    // The shared group is applied before feedback and leaves plain ingredients unaffected.
    static InteractionResult activate(
            ItemStack held,
            ItemCooldowns cooldowns,
            boolean spectator,
            boolean client,
            Runnable feedback) {
        if (spectator) return InteractionResult.PASS;
        if (cooldowns.isOnCooldown(held)) return InteractionResult.FAIL;
        // Fabric's client hook forwards the item packet only for the exact SUCCESS constant.
        if (client) return InteractionResult.SUCCESS;
        cooldowns.addCooldown(held, Token.COOLDOWN.ticks());
        feedback.run();
        return InteractionResult.SUCCESS_SERVER;
    }
}
