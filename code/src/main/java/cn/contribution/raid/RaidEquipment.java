package cn.contribution.raid;

import net.minecraft.advancements.predicates.BlockPredicate;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.AdventureModePredicate;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.UseCooldown;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Vanilla components explain and apply the rules to either client. Never edit a player's base. */
final class RaidEquipment {
    static final String AXE = "field_axe";

    private RaidEquipment() {}

    static Identifier group(Goods tool) {
        return Identifier.fromNamespaceAndPath("contribution", "raid/" + tool.key());
    }

    private static AdventureModePredicate only(Block block) {
        var match = BlockPredicate.Builder.block().of(BuiltInRegistries.BLOCK, block).build();
        return new AdventureModePredicate(List.of(match));
    }

    static ItemStack axe(UUID run) {
        var axe = RaidGear.make(run, AXE, "stone_axe", "拆障短斧", "长按左键拆除红树木封板 · 不掉方块");
        axe.set(DataComponents.CAN_BREAK, only(Blocks.MANGROVE_PLANKS));
        axe.set(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        return axe;
    }

    static void prepare(ItemStack stack, Goods g) {
        if (g.cooldownSeconds() > 0)
            stack.set(
                    DataComponents.USE_COOLDOWN,
                    new UseCooldown(g.cooldownSeconds(), Optional.of(group(g))));
        if (g.installable())
            stack.set(
                    DataComponents.CAN_PLACE_ON, only(Blocks.CHISELED_COPPER.waxed().unaffected()));
        if (g == Goods.BORER) {
            stack.set(DataComponents.CAN_BREAK, only(Blocks.DEEPSLATE_COPPER_ORE));
            stack.set(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        }
        switch (g) {
            case STRIDER -> {
                bonus(stack, g, Attributes.STEP_HEIGHT, .5);
                bonus(stack, g, Attributes.SAFE_FALL_DISTANCE, 4);
            }
            case BALLAST -> {
                bonus(stack, g, Attributes.KNOCKBACK_RESISTANCE, .6);
                bonus(stack, g, Attributes.MOVEMENT_SPEED, -.1);
            }
            case REACH -> {
                bonus(stack, g, Attributes.BLOCK_INTERACTION_RANGE, 1.5);
                bonus(stack, g, Attributes.SNEAKING_SPEED, .2);
            }
            default -> {}
        }
    }

    private static void bonus(ItemStack stack, Goods g, Holder<Attribute> stat, double delta) {
        var op =
                stat == Attributes.MOVEMENT_SPEED
                        ? AttributeModifier.Operation.ADD_MULTIPLIED_BASE
                        : AttributeModifier.Operation.ADD_VALUE;
        var attrs =
                stack.getOrDefault(
                        DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        stack.set(
                DataComponents.ATTRIBUTE_MODIFIERS,
                attrs.withModifierAdded(
                        stat,
                        new AttributeModifier(group(g), delta, op),
                        EquipmentSlotGroup.CHEST));
    }
}
