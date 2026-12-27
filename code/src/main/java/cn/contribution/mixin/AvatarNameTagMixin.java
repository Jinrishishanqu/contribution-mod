package cn.contribution.mixin;

import cn.contribution.client.ClientTitleLabels;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.scores.Team;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Only decorate the in-world name. Vanilla measures and centers the complete component. */
@Mixin(AvatarRenderer.class)
abstract class AvatarNameTagMixin {
    @Inject(
            method =
                    "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
            at = @At("RETURN"))
    private void contribution$decorate(
            Avatar entity, AvatarRenderState state, float partialTick, CallbackInfo ci) {
        if (entity instanceof Player && state.nameTag != null)
            state.nameTag = ClientTitleLabels.decorate(entity.getUUID(), state.nameTag);
    }

    // Ordinary F5 suppresses the camera player's own name, even when the model is visible.
    // Free cameras and other players already pass through vanilla's visibility checks.
    @Inject(
            method = "shouldShowName(Lnet/minecraft/world/entity/Avatar;D)Z",
            at = @At("RETURN"),
            cancellable = true)
    private void contribution$self(
            Avatar entity, double distance, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) return;
        var mc = Minecraft.getInstance();
        if (entity != mc.player
                || entity != mc.getCameraEntity()
                || mc.options.getCameraType().isFirstPerson()
                || mc.gui.hud.isHidden()
                || entity.isInvisible()
                || entity.isSpectator()
                || entity.isVehicle()
                || !ClientTitleLabels.has(entity.getUUID())) return;
        var team = entity.getTeam();
        if (team == null
                || team.getNameTagVisibility() == Team.Visibility.ALWAYS
                || team.getNameTagVisibility() == Team.Visibility.HIDE_FOR_OTHER_TEAMS)
            cir.setReturnValue(true);
    }
}
