package cn.contribution.mixin;

import cn.contribution.runtime.ContributionRuntime;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(ItemStack.class)
public abstract class ItemUseCompletionMixin {
    @WrapMethod(method = "finishUsingItem")
    private ItemStack contribution$consumed(
            Level level, LivingEntity user, Operation<ItemStack> original) {
        ItemStack stack = (ItemStack) (Object) this;
        if (!(user instanceof ServerPlayer player)) return original.call(level, user);
        ItemStack before = stack.copy();
        ItemStack result = original.call(level, user);
        int consumed = Math.max(0, before.getCount() - stack.getCount());
        cn.contribution.items.SpecialItems.consumed(player, before, consumed);
        var service = ContributionRuntime.statistics();
        if (consumed > 0 && service != null) {
            if (before.is(Items.GUNPOWDER) || before.is(Items.FIREWORK_STAR)) {
                var data = before.get(DataComponents.CUSTOM_DATA);
                if (data != null
                        && data.copyTag()
                                .getString("contribution:item")
                                .orElse("")
                                .equals(before.is(Items.GUNPOWDER) ? "dud" : "speaker"))
                    service.activity(player, "contribution:culture/novelty", consumed);
            } else {
                service.usedItem(player, before, consumed);
            }
        }
        return result;
    }
}
