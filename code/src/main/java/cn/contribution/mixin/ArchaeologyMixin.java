package cn.contribution.mixin;

import cn.contribution.runtime.ContributionRuntime;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BrushableBlockEntity;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BrushableBlockEntity.class)
public abstract class ArchaeologyMixin {
    @WrapOperation(
            method = "dropContent",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"))
    private boolean contribution$dug(
            ServerLevel level,
            Entity drop,
            Operation<Boolean> original,
            ServerLevel world,
            LivingEntity actor,
            ItemStack brush) {
        boolean spawned = original.call(level, drop);
        if (spawned
                && actor instanceof ServerPlayer player
                && ContributionRuntime.statistics() != null)
            ContributionRuntime.statistics()
                    .activity(player, "contribution:collect/archaeology", 1);
        return spawned;
    }
}
