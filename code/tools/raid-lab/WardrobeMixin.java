package smoke.wardrobe;

import cn.contribution.raid.WardrobeFixture;

import net.minecraft.server.level.ServerPlayer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayer.class)
abstract class WardrobeMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void checkIssuedEquipment(CallbackInfo ci) {
        WardrobeFixture.poll((ServerPlayer) (Object) this);
    }
}
