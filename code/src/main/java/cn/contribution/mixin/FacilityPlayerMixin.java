package cn.contribution.mixin;

import cn.contribution.landmark.FacilityMonitor;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;

import org.spongepowered.asm.mixin.*;

@Mixin(ServerPlayerGameMode.class)
public abstract class FacilityPlayerMixin {
    @Shadow @Final protected ServerPlayer player;

    @WrapMethod(method = "destroyBlock")
    private boolean contribution$break(BlockPos pos, Operation<Boolean> original) {
        try (var scope = FacilityMonitor.begin(player, player.level(), pos)) {
            return original.call(pos);
        }
    }

    @WrapMethod(method = "useItemOn")
    private InteractionResult contribution$use(
            ServerPlayer user,
            Level level,
            ItemStack stack,
            InteractionHand hand,
            BlockHitResult hit,
            Operation<InteractionResult> original) {
        try (var scope = FacilityMonitor.begin(user, level, hit.getBlockPos())) {
            var result = original.call(user, level, stack, hand, hit);
            if (scope != null && result.consumesAction()) scope.completedUse(hit.getBlockPos());
            return result;
        }
    }
}
