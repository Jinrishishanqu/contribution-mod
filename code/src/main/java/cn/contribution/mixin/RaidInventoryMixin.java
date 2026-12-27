package cn.contribution.mixin;

import cn.contribution.raid.RaidEngine;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractContainerMenu.class)
public abstract class RaidInventoryMixin {
    @Inject(method = "clicked", at = @At("HEAD"), cancellable = true)
    private void contribution$keepKit(
            int slot, int button, ContainerInput type, Player player, CallbackInfo ci) {
        if (player instanceof ServerPlayer p
                && (Object) this == p.inventoryMenu
                && RaidEngine.locked(p)) {
            p.inventoryMenu.sendAllDataToRemote();
            ci.cancel();
        }
    }
}
