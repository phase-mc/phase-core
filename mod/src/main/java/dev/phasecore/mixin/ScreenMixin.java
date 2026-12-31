package dev.phasecore.mixin;

import dev.phasecore.Features;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** "Fast screens": menus skip the full-screen blur pass. */
@Mixin(Screen.class)
public abstract class ScreenMixin {
    // before 1.21 the game draws no blur of its own, and MenuBlur looks at the module itself
    //? if >=1.21 {
    //? if >=26.1 {
    /*@Inject(method = "extractBlurredBackground", at = @At("HEAD"), cancellable = true)
    *///?} else {
    @Inject(method = "renderBlurredBackground", at = @At("HEAD"), cancellable = true)
    //?}
    private void phasecore$skipBlur(CallbackInfo ci) {
        if (Features.on(Features.fastScreens) && Features.fastScreens.noBlur.on()) {
            ci.cancel();
        }
    }
    //?}
}
