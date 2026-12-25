package cn.contribution.mixin;

import cn.contribution.client.ServerPageScreen;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.dialog.*;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.dialog.MultiActionDialog;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Fabric screen events run after factory selection. Intercept only our marked multi-action pages.
 */
@Mixin(DialogScreens.class)
abstract class PageFactoryMixin {
    @Inject(method = "createFromData", at = @At("HEAD"), cancellable = true, require = 1)
    private static void contribution$page(
            Dialog data,
            Screen previous,
            DialogConnectionAccess access,
            CallbackInfoReturnable<DialogScreen<?>> result) {
        if (data instanceof MultiActionDialog page && ServerPageScreen.supports(page))
            result.setReturnValue(new ServerPageScreen(previous, page, access));
    }
}
