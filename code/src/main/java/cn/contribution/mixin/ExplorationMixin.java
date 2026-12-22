package cn.contribution.mixin;

import cn.contribution.industry.DiscoveryEvents;
import cn.contribution.runtime.ContributionRuntime;

import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerPlayer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The return value indicates a newly granted criterion, including each biome in a multi-goal
 * advancement.
 */
@Mixin(PlayerAdvancements.class)
public abstract class ExplorationMixin {
    @Shadow private ServerPlayer player;

    @Inject(method = "award", at = @At("RETURN"))
    private void contribution$discover(
            AdvancementHolder holder, String criterion, CallbackInfoReturnable<Boolean> callback) {
        if (!callback.getReturnValueZ() || !holder.id().getNamespace().equals("minecraft")) return;
        String event = DiscoveryEvents.event(holder.id().getPath());
        if (event == null) return;
        var service = ContributionRuntime.statistics();
        if (service != null) service.activity(player, event, 1);
    }
}
