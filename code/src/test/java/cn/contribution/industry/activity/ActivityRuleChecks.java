package cn.contribution.industry.activity;

import cn.contribution.industry.BuiltInIndustry;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.NetherWartBlock;

import java.util.List;

public final class ActivityRuleChecks {
    private ActivityRuleChecks() {}

    public static void main(String[] args) {
        // Journal and configuration checks run before any Minecraft registries are ready.
        byte[] fingerprint = ActivityRules.hash();
        fingerprint[0] ^= 1;
        check(fingerprint.length == 32 && fingerprint[0] != ActivityRules.hash()[0], "fingerprint");
        rule(ActivityRules.byKey("mine/minecraft:netherrack"), ActivityGroup.BULK, 16, 1);
        rule(ActivityRules.event("contribution:tech/repeater"), ActivityGroup.ENGINEERING, 1, 3);
        rule(ActivityRules.event("contribution:entity/kill"), ActivityGroup.INTERACTION, 1, 1);
        rule(
                ActivityRules.event("contribution:entity/kill_hostile"),
                ActivityGroup.INTERACTION,
                1,
                2);
        rule(ActivityRules.event("contribution:culture/bell"), ActivityGroup.INTERACTION, 1, 1);
        for (String mode :
                List.of(
                        "horse",
                        "pig",
                        "strider",
                        "boat",
                        "elytra",
                        "minecart",
                        "happy_ghast",
                        "nautilus",
                        "land",
                        "swim"))
            check(ActivityRules.distance(mode).unitSize() == 100_000_000, mode);
        check(ActivityRules.event("contribution:auto/piston") == null, "machine");
        check(ActivityRules.event("contribution:process/stonecutting") == null, "cut once");
        check(ActivityRules.event("mine/minecraft:stone") == null, "event namespace");

        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var lookup =
                VanillaRegistries.createReloadableLookup(VanillaRegistries.createWorldLookup());
        BuiltInRegistries.DATA_COMPONENT_INITIALIZERS
                .build(lookup)
                .forEach(
                        net.minecraft.core.component.DataComponentInitializers.PendingComponents
                                ::apply);
        ActivityRules.bootstrap();
        ActivityRules.bootstrap();
        verifyBlocks();
        verifyItems();
        System.out.println("ACTIVITY_RULES_PASS");
    }

    private static void verifyBlocks() {
        var debris = Blocks.ANCIENT_DEBRIS.defaultBlockState();
        rule(ActivityRules.mine(debris), ActivityGroup.BULK, 1, 1);
        rule(ActivityRules.premium(debris), ActivityGroup.EXPLORATION, 1, 250);
        rule(ActivityRules.place(debris), ActivityGroup.ENGINEERING, 1, 2);
        rule(ActivityRules.mine(Blocks.NETHERRACK.defaultBlockState()), ActivityGroup.BULK, 16, 1);
        check(ActivityRules.premium(Blocks.STONE.defaultBlockState()) == null, "ordinary stone");
        rule(ActivityRules.mine(Blocks.STONE.defaultBlockState()), ActivityGroup.BULK, 1, 1);
        rule(
                ActivityRules.place(Blocks.STONE.defaultBlockState()),
                ActivityGroup.ENGINEERING,
                1,
                3);
        var hopper = ActivityRules.place(Blocks.HOPPER.defaultBlockState());
        rule(hopper, ActivityGroup.ENGINEERING, 1, 8);
        check(hopper.industry() == BuiltInIndustry.CIRCULATION_SERVICES, "hopper industry");
        rule(
                ActivityRules.mine(Blocks.OBSERVER.defaultBlockState()),
                ActivityGroup.ENGINEERING,
                1,
                2);
        check(ActivityRules.mine(Blocks.WATER.defaultBlockState()) == null, "water");
        var wheat = Blocks.WHEAT.defaultBlockState();
        check(ActivityRules.mine(wheat) == null, "unripe crop");
        rule(ActivityRules.mine(wheat.setValue(CropBlock.AGE, 7)), ActivityGroup.BULK, 1, 4);
        var wart = Blocks.NETHER_WART.defaultBlockState();
        check(ActivityRules.mine(wart) == null, "unripe wart");
        rule(ActivityRules.mine(wart.setValue(NetherWartBlock.AGE, 3)), ActivityGroup.BULK, 1, 4);
        int ordinary = 0;
        int premium = 0;
        int place = 0;
        for (var block : BuiltInRegistries.BLOCK) {
            if (ActivityRules.mine(block.defaultBlockState()) != null) ordinary++;
            if (ActivityRules.premium(block.defaultBlockState()) != null) premium++;
            if (ActivityRules.place(block.defaultBlockState()) != null) place++;
        }
        check(ordinary > 1_200 && premium == 19 && place == 1_178, "block catalog");
    }

    private static void verifyItems() {
        var stoneBricks = new ItemStack(Items.STONE_BRICKS);
        var cut = ActivityRules.craft(stoneBricks);
        rule(cut, ActivityGroup.BULK, 4, 1);
        check(
                cut == ActivityRules.craft(stoneBricks, Identifier.parse("minecraft:stone_bricks")),
                "shared cut and craft remainder");
        check(ActivityRules.craft(new ItemStack(Items.IRON_INGOT)) == null, "iron");
        var alloy = new ItemStack(Items.NETHERITE_INGOT);
        check(ActivityRules.craft(alloy) == null, "unknown alloy");
        check(
                ActivityRules.craft(
                                alloy,
                                Identifier.parse("minecraft:netherite_ingot_from_netherite_block"))
                        == null,
                "unpacking");
        rule(
                ActivityRules.craft(alloy, Identifier.parse("minecraft:netherite_ingot")),
                ActivityGroup.BULK,
                1,
                24);
        check(
                ActivityRules.craft(
                                new ItemStack(Items.BONE_MEAL),
                                Identifier.parse("minecraft:bone_meal_from_bone_block"))
                        == null,
                "unpacking bone");
        check(
                ActivityRules.craft(alloy, Identifier.parse("minecraft:bone_meal")) == null,
                "wrong result");
        check(
                ActivityRules.craft(
                                new ItemStack(
                                        BuiltInRegistries.ITEM
                                                .getOptional(
                                                        Identifier.parse("minecraft:white_banner"))
                                                .orElseThrow()),
                                Identifier.parse("minecraft:white_banner_duplicate"))
                        == null,
                "banner duplication");
        check(
                ActivityRules.craft(
                                new ItemStack(Items.DIAMOND_PICKAXE),
                                Identifier.parse("minecraft:repair_item"))
                        == null,
                "repair");
        rule(
                ActivityRules.craft(
                        new ItemStack(Items.HEART_OF_THE_SEA),
                        Identifier.parse("contribution:items/heart_of_the_sea")),
                ActivityGroup.BULK,
                2,
                4);
        var dud = new ItemStack(Items.GUNPOWDER);
        var recipe = Identifier.parse("contribution:items/dud");
        check(ActivityRules.craft(dud, recipe) == null, "unmarked gunpowder");
        CustomData.update(
                DataComponents.CUSTOM_DATA, dud, tag -> tag.putString("contribution:item", "dud"));
        rule(ActivityRules.craft(dud, recipe), ActivityGroup.BULK, 8, 2);
        check(ActivityRules.use(dud) == null, "dedicated novelty event only");
        var speaker = new ItemStack(Items.FIREWORK_STAR);
        var speakerId = Identifier.parse("contribution:items/speaker");
        check(ActivityRules.craft(speaker, speakerId) == null, "unmarked speaker");
        CustomData.update(
                DataComponents.CUSTOM_DATA,
                speaker,
                tag -> tag.putString("contribution:item", "speaker"));
        check(
                ActivityRules.craft(speaker, speakerId).industry()
                        == BuiltInIndustry.CULTURE_EDUCATION_LIVELIHOOD,
                "speaker");
        check(ActivityRules.use(new ItemStack(Items.DIAMOND_PICKAXE)) == null, "durability");
        rule(
                ActivityRules.use(new ItemStack(Items.TROPICAL_FISH)),
                ActivityGroup.INTERACTION,
                1,
                2);
        rule(
                ActivityRules.use(new ItemStack(Items.OMINOUS_BOTTLE)),
                ActivityGroup.INTERACTION,
                1,
                12);
        int uses = 0;
        for (var item : BuiltInRegistries.ITEM) {
            if (ActivityRules.use(item.getDefaultInstance()) != null) uses++;
        }
        check(uses == 55, "use catalog");
    }

    private static void rule(ActivityRule rule, ActivityGroup group, int size, int value) {
        check(
                rule != null
                        && rule.group() == group
                        && rule.unitSize() == size
                        && rule.unitValue() == value
                        && ActivityRules.byKey(rule.key()) == rule,
                "rule " + rule);
    }

    private static void check(boolean ok, String description) {
        if (!ok) throw new AssertionError(description);
    }
}
