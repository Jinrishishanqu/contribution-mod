package cn.contribution.mixin;

import cn.contribution.raid.RaidEngine;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;

import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * During initial pairing Minecraft sends the mount list both with the vehicle and with each
 * passenger. A late observer may receive a display first. Let the vehicle send its own list when it
 * arrives. Later parts still send their lists, just like normal vanilla passengers.
 */
@Mixin(ServerEntity.class)
public abstract class RaidPairingMixin {
    @Shadow @Final private Entity entity;

    @ModifyExpressionValue(
            method = "sendPairingData",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/Entity;isPassenger()Z"))
    private boolean contribution$knownMount(boolean passenger, ServerPlayer viewer) {
        return passenger
                && (!(entity instanceof Display) || RaidEngine.vehicleKnown(entity, viewer));
    }
}
