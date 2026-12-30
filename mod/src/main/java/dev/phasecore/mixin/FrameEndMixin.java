package dev.phasecore.mixin;

import dev.phasecore.Features;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The moment a frame is complete, with the interface on it, and not yet on the screen: clips take it here. */
@Mixin(Minecraft.class)
public abstract class FrameEndMixin {
    //? if >=26.3 {
    /*@Inject(method = "renderFrame", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;render()V", shift = At.Shift.AFTER))
    *///?} else if >=26.1 {
    /*@Inject(method = "renderFrame", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;render(Lnet/minecraft/client/DeltaTracker;Z)V", shift = At.Shift.AFTER))
    *///?} else if >=1.21.11 {
    /*@Inject(method = "runTick", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/pipeline/RenderTarget;blitToScreen()V"))
    *///?} else {
    @Inject(method = "runTick", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/pipeline/RenderTarget;blitToScreen(II)V"))
    //?}
    private void phasecore$frameEnd(boolean tick, CallbackInfo ci) {
        if (Features.clips != null) {
            Features.clips.frame((Minecraft) (Object) this);
        }
    }
}
