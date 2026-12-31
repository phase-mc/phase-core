package dev.phasecore.mixin;

import dev.phasecore.Features;
//? if >=1.21.11 {
/*import net.minecraft.client.renderer.debug.EntityHitboxDebugRenderer;
*///?} else
import net.minecraft.client.renderer.feature.HitboxFeatureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game's own hitbox frames (F3+B) make room for those of the Hitboxes module, see EntityFrames. */
//? if >=1.21.11 {
/*@Mixin(EntityHitboxDebugRenderer.class)
*///?} else
@Mixin(HitboxFeatureRenderer.class)
public abstract class HitboxRendererMixin {
    //? if >=1.21.11 {
    /*@Inject(method = "emitGizmos", at = @At("HEAD"), cancellable = true)
    *///?} else
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void phasecore$ownFrames(CallbackInfo ci) {
        if (Features.on(Features.hitboxes)) {
            ci.cancel();
        }
    }
}
