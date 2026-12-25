package cn.contribution.mixin;

import cn.contribution.landmark.FacilityMonitor;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelChunk.class)
public abstract class FacilityBlockMixin {
    @Shadow @Final private Level level;

    // Observe the old state returned by the actual palette write, before recursive updates.
    @ModifyExpressionValue(
            method = "setBlockState",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/chunk/LevelChunkSection;setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState contribution$watch(
            BlockState previous, BlockPos pos, BlockState next, int flags) {
        if (previous != next) FacilityMonitor.block(level, pos, previous, next);
        return previous;
    }
}
