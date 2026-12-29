package smoke.casting;

import cn.contribution.raid.CastFixture;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The laboratory installs this mod on a disposable server only. No such injector in the build. */
@Mixin(targets = "cn.contribution.raid.RaidCast", remap = false)
abstract class CastingMixin {
    @Inject(method = "draw", at = @At("RETURN"), cancellable = true)
    private static void fixture(CallbackInfoReturnable<Object> callback) {
        callback.setReturnValue(CastFixture.selected(callback.getReturnValue()));
    }
}
