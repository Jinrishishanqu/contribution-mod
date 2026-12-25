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
                            "右键奏出明亮的大三和弦，潜行右键改奏小三和弦。"),
                    new Entry(
                            "fold_rule",
                            "折光卷尺",
                            "minecraft:copper_ingot",
                            65,
                            "右键记录脚下坐标，再按测距。潜行清除，离线重置。"),
                    new Entry(
                            "pocket_watch",
                            "滴答怀表",
                            "minecraft:gold_nugget",
                            65,
                            "右键开始或读秒，同时显示经过的游戏刻。潜行清零，离线重置。"),
                    new Entry(
                            "chunk_dial", "区块怀仪", "minecraft:quartz", 50, "右键看区块与局部坐标，潜行查看到四边的格数。"),
                    new Entry(
                            "reed_pipe",
                            "八音短笛",
                            "minecraft:rabbit_foot",
                            55,
                            "仰头升调，低头降调。右键奏出单音，潜行换音色。"),
                    new Entry(
                            "heart_box", "桃心烟匣", "minecraft:rabbit_hide", 60, "右键绽放桃心，潜行右键画出无限符号。"),
                    new Entry(
                            "hand_game",
                            "口袋猜拳",
                            "minecraft:iron_nugget",
                            40,
                            "抬头出剪刀，平视出石头，低头出布。潜行随机出手。"),
                    new Entry("palette_fan", "配色折扇", "minecraft:paper", 45, "右键抽一组建筑配色，潜行抽一组点缀材料。"),
                    new Entry(
                            "wind_rose", "远行罗盘", "minecraft:echo_shard", 50, "右键抽一个方向和距离，潜行校对朝向。"));

    private FunItems() {}

    public static void forget(java.util.UUID id) {
        PocketTools.forget(id);
    }

    public static void clear() {
        PocketTools.clear();
    }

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
                    FunEffect.draw(
                                    entry,
                                    player.isSecondaryUseActive(),
                                    random,
                                    PocketTools.Pose.of((ServerPlayer) player))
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
