package cn.contribution.mixin;

import cn.contribution.raid.RaidEngine;

import net.minecraft.server.level.ServerPlayer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayer.class)
public abstract class RaidDropMixin {
    @Inject(method = "drop(Z)V", at = @At("HEAD"), cancellable = true)
    private void contribution$keepKit(boolean all, CallbackInfo ci) {
        var p = (ServerPlayer) (Object) this;
        if (RaidEngine.locked(p)) {
            p.inventoryMenu.broadcastFullState();
            ci.cancel();
        }
    }
}
