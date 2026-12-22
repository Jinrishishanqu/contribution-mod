package cn.contribution.mixin;

import cn.contribution.runtime.ContributionRuntime;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Bucketable;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

/** The optional is populated only once the entity has been successfully picked up. */
@Mixin(Bucketable.class)
public interface BucketCaptureMixin {
    @Inject(method = "bucketMobPickup", at = @At("RETURN"))
    private static void contribution$captured(
            Player player,
            InteractionHand hand,
            LivingEntity target,
            CallbackInfoReturnable<Optional<InteractionResult>> callback) {
        if (player instanceof ServerPlayer actor
                && callback.getReturnValue().isPresent()
                && ContributionRuntime.statistics() != null)
            ContributionRuntime.statistics()
                    .activityAt(actor, target.blockPosition(), "contribution:farm/fill_bucket_mob");
    }
}
