package cn.contribution.mixin;

import cn.contribution.runtime.ContributionRuntime;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.FireworkRocketItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** use is the flight-only branch. Ground fireworks go through useOn. */
@Mixin(FireworkRocketItem.class)
public abstract class FireworkBoostMixin {
    @Inject(method = "use", at = @At("RETURN"))
    private void contribution$boost(
            Level level,
            Player player,
            InteractionHand hand,
            CallbackInfoReturnable<InteractionResult> callback) {
        if (player instanceof ServerPlayer actor
                && callback.getReturnValue().consumesAction()
                && actor.isFallFlying()
                && ContributionRuntime.statistics() != null)
            ContributionRuntime.statistics()
                    .usedItem(actor, Items.FIREWORK_ROCKET.getDefaultInstance(), 1);
    }
}
