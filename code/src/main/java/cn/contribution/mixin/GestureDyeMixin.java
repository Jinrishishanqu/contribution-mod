package cn.contribution.mixin;

import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.FireworkStarFadeRecipe;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;

/** Keep the glove's dye interaction without adding ordinary firework stars to the dyeable tag. */
@Mixin(FireworkStarFadeRecipe.class)
public abstract class GestureDyeMixin {
    @Inject(
            method =
                    "assemble(Lnet/minecraft/world/item/crafting/CraftingInput;)Lnet/minecraft/world/item/ItemStack;",
            at = @At("RETURN"),
            cancellable = true)
    private void contribution$dyeGlove(
            CraftingInput input, CallbackInfoReturnable<ItemStack> result) {
        var output = result.getReturnValue();
        var data = output.get(DataComponents.CUSTOM_DATA);
        if (data == null
                || !output.is(Items.FIREWORK_STAR)
                || !Identifier.parse("contribution:middle_finger")
                        .equals(output.get(DataComponents.ITEM_MODEL))
                || !"middle_finger".equals(data.copyTag().getStringOr("contribution:item", "")))
            return;
        var colors = new ArrayList<DyeColor>();
        ItemStack glove = ItemStack.EMPTY;
        for (int i = 0; i < input.size(); i++) {
            var stack = input.getItem(i);
            if (stack.is(Items.FIREWORK_STAR)) glove = stack;
            else if (stack.has(DataComponents.DYE)) colors.add(stack.get(DataComponents.DYE));
        }
        if (!glove.isEmpty() && !colors.isEmpty())
            result.setReturnValue(DyedItemColor.applyDyes(glove, colors));
    }
}
