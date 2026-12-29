package dev.phasecore.mixin;

import dev.phasecore.Features;
import net.minecraft.client.renderer.debug.EntityHitboxDebugRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game's own hitbox frames (F3+B) make room for those of the Hitboxes module, see EntityFrames. */
@Mixin(EntityHitboxDebugRenderer.class)
public abstract class HitboxRendererMixin {
    @Inject(method = "emitGizmos", at = @At("HEAD"), cancellable = true)
    private void phasecore$ownFrames(CallbackInfo ci) {
        if (Features.on(Features.hitboxes)) {
            ci.cancel();
        }
    }
}
