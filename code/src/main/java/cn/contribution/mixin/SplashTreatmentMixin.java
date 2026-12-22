package cn.contribution.mixin;

import cn.contribution.industry.CompletedCombat;
import cn.contribution.runtime.ContributionRuntime;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownSplashPotion;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Reuse vanilla's selected splash targets. No extra radius query or general heal listener. */
@Mixin(ThrownSplashPotion.class)
public abstract class SplashTreatmentMixin {
    @Unique private boolean contribution$rewarded;

    @WrapOperation(
            method = "onHitAsPotion",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/effect/MobEffect;applyInstantaneousEffect(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/LivingEntity;ID)V"))
    private void contribution$treatment(
            MobEffect effect,
            ServerLevel level,
            Entity direct,
            Entity owner,
            LivingEntity target,
            int amplifier,
            double factor,
            Operation<Void> original) {
        if (contribution$rewarded
                || !(owner instanceof ServerPlayer actor)
                || !(target instanceof ServerPlayer recipient)
                || owner == target) {
            original.call(effect, level, direct, owner, target, amplifier, factor);
            return;
        }
        float health = recipient.getHealth();
        original.call(effect, level, direct, owner, target, amplifier, factor);
        if (recipient.getHealth() > health
                && ContributionRuntime.statistics() != null
                && CompletedCombat.treatmentAllowed(
                        recipient.getUUID(), level.getServer().getTickCount())) {
            contribution$rewarded = true;
            ContributionRuntime.statistics().activity(actor, "contribution:support/heal", 1);
        }
    }
}
