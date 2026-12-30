package cn.contribution.items;

import cn.contribution.text.DisplayText;

import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemCooldowns;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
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
    public static final String BASE = "minecraft:firework_star";
    private static final Map<String, String> PREVIOUS_BASES =
            Map.ofEntries(
                    Map.entry("sugar_die", "minecraft:clay_ball"),
                    Map.entry("sun_coin", "minecraft:brick"),
                    Map.entry("star_prism", "minecraft:flint"),
                    Map.entry("wind_chime", "minecraft:feather"),
                    Map.entry("fold_rule", "minecraft:copper_ingot"),
                    Map.entry("pocket_watch", "minecraft:gold_nugget"),
                    Map.entry("chunk_dial", "minecraft:quartz"),
                    Map.entry("reed_pipe", "minecraft:rabbit_foot"),
                    Map.entry("heart_box", "minecraft:rabbit_hide"),
                    Map.entry("hand_game", "minecraft:iron_nugget"),
                    Map.entry("palette_fan", "minecraft:paper"),
                    Map.entry("wind_rose", "minecraft:echo_shard"));
    private static final float SECONDS = 1.5f;

    public record Entry(String key, String name, String itemId, int price, String description) {
        public String previousItemId() {
            return PREVIOUS_BASES.get(key);
        }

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
                    new Entry("sugar_die", "方糖骰子", BASE, 40, "右键掷一颗六面骰，潜行右键掷两颗并求和。"),
                    new Entry("sun_coin", "日月硬币", BASE, 45, "右键抛一次看日月，潜行右键三投两胜。"),
                    new Entry("star_prism", "星屑棱镜", BASE, 60, "右键绽开一圈星屑，潜行右键折出双色星芒。"),
                    new Entry("wind_chime", "青羽风铃", BASE, 65, "右键奏出明亮的大三和弦，潜行右键改奏小三和弦。"),
                    new Entry("fold_rule", "折光卷尺", BASE, 65, "右键记录脚下坐标，再按测距。潜行清除，离线重置。"),
                    new Entry("pocket_watch", "滴答怀表", BASE, 65, "右键开始或读秒，同时显示经过的游戏刻。潜行清零，离线重置。"),
                    new Entry("chunk_dial", "区块怀仪", BASE, 50, "右键看区块与局部坐标，潜行查看到四边的格数。"),
                    new Entry("reed_pipe", "八音短笛", BASE, 55, "仰头升调，低头降调。右键奏出单音，潜行换音色。"),
                    new Entry("heart_box", "桃心烟匣", BASE, 60, "右键绽放桃心，潜行右键画出无限符号。"),
                    new Entry("hand_game", "口袋猜拳", BASE, 40, "抬头出剪刀，平视出石头，低头出布。潜行随机出手。"),
                    new Entry("palette_fan", "配色折扇", BASE, 45, "右键抽一组建筑配色，潜行抽一组点缀材料。"),
                    new Entry("wind_rose", "远行罗盘", BASE, 50, "右键抽一个方向和距离，潜行校对朝向。"));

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

    private record Token(Entry entry, Item previousBase, CustomData marker) {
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
                                .getOptional(Identifier.parse(entry.previousItemId()))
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
                || !(stack.is(Items.FIREWORK_STAR) || stack.is(token.previousBase()))
                || !token.marker().equals(data)
                || !Token.COOLDOWN.equals(stack.get(DataComponents.USE_COOLDOWN))) return null;
        return token.entry();
    }

    /**
     * Localize a newly delivered, validated shop token. Respect custom names and arbitrary lore.
     */
    public static void localizeDelivery(ItemStack stack) {
        var entry = match(stack);
        if (entry == null) return;
        var name = stack.get(DataComponents.ITEM_NAME);
        if (Component.literal(entry.name()).equals(name)) {
            stack.set(DataComponents.ITEM_NAME, DisplayText.label(entry.name()));
        }
        var lore = stack.get(DataComponents.LORE);
        if (lore == null) return;
        var lines = lore.lines().stream().map(line -> localizeLore(line, entry)).toList();
        stack.set(DataComponents.LORE, new ItemLore(lines));
    }

    private static Component localizeLore(Component line, Entry entry) {
        String raw = line.getString();
        if (!line.equals(Component.literal(raw))) return line;
        boolean standard =
                raw.equals(entry.description())
                        || raw.equals("仅自己可见可听 · 共用冷却 1.5 秒")
                        || raw.equals("请勿作为合成材料使用");
        return standard ? DisplayText.label(raw) : line;
    }

    /** Upgrade only a validated token, preserving names and component patches. */
    static ItemStack upgrade(ItemStack held) {
        return held.is(Items.FIREWORK_STAR) || match(held) == null
                ? held
                : held.transmuteCopy(Items.FIREWORK_STAR);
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
                    if (!held.is(Items.FIREWORK_STAR)) {
                        player.setItemInHand(hand, upgrade(held));
                        player.containerMenu.broadcastChanges();
                    }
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
