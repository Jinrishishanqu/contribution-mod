package cn.contribution.mixin;

import cn.contribution.runtime.ContributionRuntime;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BottleItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BottleItem.class)
public abstract class BottleFillMixin {
    @Inject(method = "turnBottleIntoItem", at = @At("HEAD"))
    private void contribution$filled(
            ItemStack input,
            Player player,
            ItemStack filled,
            CallbackInfoReturnable<ItemStack> callback) {
        if (player instanceof ServerPlayer actor
                && filled.is(Items.DRAGON_BREATH)
                && ContributionRuntime.statistics() != null)
            ContributionRuntime.statistics().activity(actor, "contribution:food/dragon_breath", 1);
    }
}
