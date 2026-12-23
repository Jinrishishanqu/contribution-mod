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
        for (var entry : FunItems.catalog()) {
            check(
                    ids.add(entry.key()) && entry.key().matches("[a-z_]+") && entry.price() > 0,
                    "catalog key and price");
            ItemStack stack = ItemStackSpec.parse(lookup, entry.spec());
            check(FunItems.match(stack) == entry && stack.getMaxStackSize() == 1, "shop token");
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
            check(FunItems.match(wrongBase) == null, "wrong base");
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
                var basic = FunEffect.draw(entry, false, random);
                var alternate = FunEffect.draw(entry, true, random);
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
                    default -> throw new AssertionError(entry.key());
                }
            }
        }
        check(ids.size() == 4 && rolls.size() == 6 && faces.size() == 2, "catalog and outcomes");
        ItemStack first = ItemStackSpec.parse(lookup, FunItems.catalog().getFirst().spec());
        for (int i = 0; i < 29; i++) cooldowns.tick();
        check(cooldowns.isOnCooldown(first), "cooldown ended early");
        cooldowns.tick();
        check(!cooldowns.isOnCooldown(first), "cooldown never expired");
        System.out.println("FUN_ITEMS_PASS: four tokens, private outcomes and shared cooldown");
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
}
