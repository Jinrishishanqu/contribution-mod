package cn.contribution.mixin;

import cn.contribution.runtime.ContributionRuntime;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(BrewingStandBlockEntity.class)
public abstract class BrewingStandMixin {
    // 26.3 replaces each transformed bottle with the newly assembled result and leaves
    // unmatched bottles untouched. Only the separate reagent stack is shrunk in-place.
    @WrapMethod(method = "doBrew")
    private static void contribution$brew(
            ServerLevel level,
            BlockPos pos,
            BrewingStandBlockEntity stand,
            Operation<Void> original) {
        var service = ContributionRuntime.statistics();
        if (service == null) {
            original.call(level, pos, stand);
            return;
        }
        ItemStack first = stand.getItem(0), second = stand.getItem(1), third = stand.getItem(2);
        original.call(level, pos, stand);
        long produced =
                contribution$changed(first, stand.getItem(0))
                        + contribution$changed(second, stand.getItem(1))
                        + contribution$changed(third, stand.getItem(2));
        if (produced > 0)
            service.gameEvent(level.getServer(), "contribution:process/brewing", produced, null);
    }

    @Unique
    private static int contribution$changed(ItemStack before, ItemStack after) {
        return before == after
                        || after.isEmpty()
                        || ItemStack.isSameItemSameComponents(before, after)
                ? 0
                : after.getCount();
    }
}
