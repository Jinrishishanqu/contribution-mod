package cn.contribution.items;

import cn.contribution.shop.ItemStackSpec;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemCooldowns;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;

import java.util.HashSet;
import java.util.Random;

final class FunItemChecks {
    private FunItemChecks() {}

    static void run(HolderLookup.Provider lookup) throws Exception {
        var ids = new HashSet<String>();
        var cooldowns = new ItemCooldowns();
        var rolls = new HashSet<String>();
        var faces = new HashSet<String>();
        int[] uses = {0};
        Runnable effect = () -> uses[0]++;
        var random = new Random(2005);
        var id = java.util.UUID.randomUUID();
        var p = new net.minecraft.core.BlockPos(-1, 5, -16);
        var pose = new PocketTools.Pose(id, "test", p, 0, 90, 0);
        check(PocketTools.chunk(p, false).contains("-1, -1 · 局部 XZ 15, 0"), "negative chunks");
        check(PocketTools.chunk(p, true).equals("西 15 · 东 0 · 北 0 · 南 15"), "edge distances");
        PocketTools.measure(id, "overworld", p, false);
        check(
                PocketTools.measure(id, "overworld", p.offset(3, 4, 0), false).contains("5.00"),
                "3D distance");
        check(PocketTools.measure(id, "nether", p, false).contains("切换维度"), "dimension reset");
        PocketTools.watch(id, 0, 100, false);
        check(
                PocketTools.watch(id, 2_000_000_000L, 132, false).equals("2.00 秒 · 32 游戏刻"),
                "independent clocks");
        FunItems.forget(id);
        check(
                PocketTools.watch(id, 0, 200, false).startsWith("开始")
                        && PocketTools.measure(id, "nether", p, false).startsWith("起点"),
                "disconnect");
        FunItems.clear();
        check(
                PocketTools.play(0, 2).endsWith("你赢了") && PocketTools.play(2, 0).endsWith("对手胜"),
                "rock scissors");
        for (var entry : FunItems.catalog()) {
            check(
                    ids.add(entry.key()) && entry.key().matches("[a-z_]+") && entry.price() > 0,
                    "catalog key and price");
            ItemStack stack = ItemStackSpec.parse(lookup, entry.spec());
            check(
                    FunItems.match(stack) == entry
                            && stack.getMaxStackSize() == 1
                            && stack.is(Items.FIREWORK_STAR),
                    "shop token");
            var delivered = stack.copy();
            delivered.set(DataComponents.CUSTOM_NAME, Component.literal("自定义"));
            FunItems.localizeDelivery(delivered);
            check(
                    FunItems.match(delivered) == entry
                            && "自定义".equals(delivered.get(DataComponents.CUSTOM_NAME).getString())
                            && delivered.get(DataComponents.ITEM_NAME).getContents()
                                    instanceof
                                    net.minecraft.network.chat.contents.TranslatableContents label
                            && label.getKey().equals("contribution.fun." + entry.key() + ".name")
                            && delivered.get(DataComponents.LORE).lines().stream()
                                    .allMatch(
                                            line ->
                                                    line.getContents()
                                                            instanceof
                                                            net.minecraft.network.chat.contents
                                                                    .TranslatableContents),
                    "localized delivery");
            var previous =
                    ItemStackSpec.parse(
                            lookup,
                            entry.previousItemId()
                                    + entry.spec().substring(entry.itemId().length()));
            previous.set(DataComponents.CUSTOM_NAME, Component.literal("旧款"));
            var upgraded = FunItems.upgrade(previous);
            check(
                    FunItems.match(previous) == entry
                            && FunItems.match(upgraded) == entry
                            && upgraded.is(Items.FIREWORK_STAR)
                            && upgraded.getCount() == 1
                            && upgraded.get(DataComponents.CUSTOM_NAME).getString().equals("旧款")
                            && FunItems.upgrade(upgraded) == upgraded,
                    "upgrade only the matching old token once");
            check(
                    BuiltInRegistries.ITEM
                            .getKey(stack.getItem())
                            .toString()
                            .equals(entry.itemId()),
                    "base");
            check(stack.get(DataComponents.ITEM_NAME).getString().equals(entry.name()), "name");
            check(
                    stack.get(DataComponents.ITEM_MODEL)
                            .toString()
                            .equals("contribution:fun/" + entry.key()),
                    "model");
            var copy = ItemStackSpec.parse(lookup, ItemStackSpec.serialize(lookup, stack));
            check(FunItems.match(copy) == entry, "component round trip");
            copy.set(DataComponents.CUSTOM_NAME, Component.literal("别名"));
            check(FunItems.match(copy) == entry, "anvil name must not change identity");
            copy.remove(DataComponents.CUSTOM_DATA);
            check(FunItems.match(copy) == null, "model-only forgery");
            copy = stack.copy();
            copy.set(DataComponents.ITEM_MODEL, Identifier.parse("contribution:fun/other"));
            check(FunItems.match(copy) == null, "token with foreign model");
            copy = stack.copy();
            copy.remove(DataComponents.USE_COOLDOWN);
            check(FunItems.match(copy) == null, "removed cooldown");
            copy = stack.copy();
            CustomData.update(
                    DataComponents.CUSTOM_DATA,
                    copy,
                    tag -> tag.putString("contribution:fun", "invalid"));
            check(FunItems.match(copy) == null, "invalid token");
            var wrongBase = new ItemStack(Items.STICK);
            wrongBase.applyComponents(stack.getComponentsPatch());
            check(
                    FunItems.match(wrongBase) == null && FunItems.upgrade(wrongBase) == wrongBase,
                    "wrong base");
            check(FunItems.match(new ItemStack(Items.FIREWORK_STAR)) == null, "ordinary star");
            check(
                    FunItems.match(
                                    ItemStackSpec.parse(
                                            lookup,
                                            "minecraft:firework_star[max_stack_size=1,item_model='contribution:weapon_skin/sword',item_name='原初剑']"))
                            == null,
                    "no right click on retired blanks");
            check(
                    FunItems.activate(stack, cooldowns, true, false, effect)
                            == InteractionResult.PASS,
                    "spectator");
            if (uses[0] == 0) {
                check(
                        FunItems.activate(stack, cooldowns, false, true, effect)
                                        == InteractionResult.SUCCESS
                                && uses[0] == 0
                                && !cooldowns.isOnCooldown(stack),
                        "client only forwards");
                check(
                        FunItems.activate(stack, cooldowns, false, false, effect)
                                        == InteractionResult.SUCCESS_SERVER
                                && uses[0] == 1,
                        "first server feedback");
            }
            check(
                    FunItems.activate(stack, cooldowns, false, false, effect)
                                    == InteractionResult.FAIL
                            && uses[0] == 1,
                    "duplicate callback or hand swap");
            check(
                    !cooldowns.isOnCooldown(new ItemStack(stack.getItem())),
                    "ordinary ingredient cooldown");
            for (int i = 0; i < 100; i++) {
                var basic = FunEffect.draw(entry, false, random, pose);
                var alternate = FunEffect.draw(entry, true, random, pose);
                check(
                        !basic.equals(alternate) && basic.pitch() > 0 && basic.pitch() < 2,
                        "two distinct actions");
                switch (entry.key()) {
                    case "sugar_die" -> {
                        rolls.add(basic.text());
                        var fields = alternate.text().split(" ");
                        int a = Integer.parseInt(fields[2]), b = Integer.parseInt(fields[4]);
                        check(
                                a >= 1
                                        && a <= 6
                                        && b >= 1
                                        && b <= 6
                                        && Integer.parseInt(fields[6]) == a + b,
                                "dice sum");
                    }
                    case "sun_coin" -> {
                        faces.add(basic.text());
                        var fields = alternate.text().split(" ");
                        int sun = 0;
                        for (int j = 2; j <= 4; j++) if (fields[j].equals("日")) sun++;
                        check(fields[6].equals(sun >= 2 ? "日面胜" : "月面胜"), "coin majority");
                    }
                    case "star_prism" ->
                            check(
                                    basic.pattern() == FunEffect.Pattern.RING
                                            && alternate.pattern() == FunEffect.Pattern.STAR,
                                    "prism");
                    case "wind_chime" ->
                            check(
                                    basic.pattern() == FunEffect.Pattern.MAJOR
                                            && alternate.pattern() == FunEffect.Pattern.MINOR,
                                    "chime");
                    case "heart_box" ->
                            check(
                                    basic.pattern() == FunEffect.Pattern.HEART
                                            && alternate.pattern() == FunEffect.Pattern.LOOP,
                                    "heart and infinity");
                    case "fold_rule",
                            "pocket_watch",
                            "chunk_dial",
                            "hand_game",
                            "palette_fan",
                            "reed_pipe",
                            "wind_rose" ->
                            check(
                                    basic.text().startsWith(entry.name())
                                            && alternate.text().startsWith(entry.name()),
                                    "private tool");
                    default -> throw new AssertionError(entry.key());
                }
            }
        }
        check(ids.size() == 12 && rolls.size() == 6 && faces.size() == 2, "catalog and outcomes");
        ItemStack first = ItemStackSpec.parse(lookup, FunItems.catalog().getFirst().spec());
        for (int i = 0; i < 29; i++) cooldowns.tick();
        check(cooldowns.isOnCooldown(first), "cooldown ended early");
        cooldowns.tick();
        check(!cooldowns.isOnCooldown(first), "cooldown never expired");
        System.out.println("FUN_ITEMS_PASS: twelve tokens, private outcomes and shared cooldown");
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
}
