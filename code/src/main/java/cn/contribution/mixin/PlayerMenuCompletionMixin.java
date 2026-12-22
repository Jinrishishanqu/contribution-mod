package cn.contribution.mixin;

import cn.contribution.runtime.ContributionRuntime;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.FilteredText;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class PlayerMenuCompletionMixin {
    @Shadow public ServerPlayer player;

    // This callback is after the packet's menu, slot and spectator checks.
    @WrapOperation(
            method = "handleContainerSlotStateChanged",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/entity/CrafterBlockEntity;setSlotState(IZ)V"))
    private void contribution$slot(
            CrafterBlockEntity crafter, int slot, boolean state, Operation<Void> original) {
        boolean before = crafter.isSlotDisabled(slot);
        original.call(crafter, slot, state);
        var service = ContributionRuntime.statistics();
        if (service != null && before != crafter.isSlotDisabled(slot))
            service.activityAt(player, crafter.getBlockPos(), "contribution:tech/crafter_slot");
    }

    @Inject(
            method = "signBook",
            at =
                    @At(
                            value = "INVOKE",
                            shift = At.Shift.AFTER,
                            target =
                                    "Lnet/minecraft/world/entity/player/Inventory;setItem(ILnet/minecraft/world/item/ItemStack;)V"))
    private void contribution$book(
            FilteredText title, List<FilteredText> pages, int slot, CallbackInfo callback) {
        var service = ContributionRuntime.statistics();
        if (service == null || title.raw().isBlank()) return;
        for (FilteredText page : pages) {
            if (!page.raw().isBlank()) {
                service.activityAt(
                        player, player.blockPosition(), "contribution:culture/write_book");
                return;
            }
        }
    }
}
