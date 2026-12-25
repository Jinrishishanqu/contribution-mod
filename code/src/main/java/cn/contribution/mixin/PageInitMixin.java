package cn.contribution.mixin;

import cn.contribution.client.ServerPageScreen;

import net.minecraft.client.gui.screens.dialog.DialogScreen;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * DialogScreen.init is final. Keep its connection/action handling without constructing a second,
 * hidden widget tree.
 */
@Mixin(DialogScreen.class)
abstract class PageInitMixin {
    @Inject(method = "init()V", at = @At("HEAD"), cancellable = true, require = 1)
    private void contribution$initPage(CallbackInfo ci) {
        if ((Object) this instanceof ServerPageScreen page) {
            page.initPage();
            ci.cancel();
        }
    }
}
