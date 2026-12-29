package dev.phasecore.mixin;

import dev.phasecore.visual.HandTint;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The frame that follows the hands is theirs alone; with its vertices made the tint is over (see HeldItemRendererMixin). */
@Mixin(FeatureRenderDispatcher.class)
public abstract class HandFrameMixin {
    @Inject(method = "prepareFrame", at = @At("RETURN"))
    private void phasecore$tintDone(CallbackInfoReturnable<?> cir) {
        HandTint.end();
    }
}
