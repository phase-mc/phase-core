package dev.phasecore.mixin;

import dev.phasecore.visual.HandTint;
//? if >=26.2 {
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
//?} else
/*import net.minecraft.client.renderer.ItemInHandRenderer;*/
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
//? if >=26.2 {
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
//?} else
/*import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;*/

/** The frame that follows the hands is theirs alone; with its vertices made the tint is over (see HeldItemRendererMixin). */
//? if >=26.2 {
@Mixin(FeatureRenderDispatcher.class)
//?} else
/*@Mixin(ItemInHandRenderer.class)*/
public abstract class HandFrameMixin {
    //? if >=26.2 {
    @Inject(method = "prepareFrame", at = @At("RETURN"))
    private void phasecore$tintDone(CallbackInfoReturnable<?> cir) {
    //?} else {
    /*@Inject(method = "renderHandsWithItems", at = @At("RETURN"))
    private void phasecore$tintDone(CallbackInfo ci) {
    *///?}
        HandTint.end();
    }
}
