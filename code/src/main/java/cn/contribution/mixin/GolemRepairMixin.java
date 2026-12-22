package cn.contribution.mixin;

import cn.contribution.runtime.ContributionRuntime;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.player.Player;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 26.3 consumes the ingot only after the golem's health increases. */
@Mixin(IronGolem.class)
public abstract class GolemRepairMixin {
    @Inject(
            method = "mobInteract",
            at =
                    @At(
                            value = "INVOKE",
                            shift = At.Shift.AFTER,
                            target =
                                    "Lnet/minecraft/world/item/ItemStack;consume(ILnet/minecraft/world/entity/LivingEntity;)V"))
    private void contribution$repair(
            Player player,
            InteractionHand hand,
            CallbackInfoReturnable<InteractionResult> callback) {
        if (player instanceof ServerPlayer actor && ContributionRuntime.statistics() != null)
            ContributionRuntime.statistics()
                    .activityAt(
                            actor,
                            ((IronGolem) (Object) this).blockPosition(),
                            "contribution:farm/tool");
    }
}
