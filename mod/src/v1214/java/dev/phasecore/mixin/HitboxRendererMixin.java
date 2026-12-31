package dev.phasecore.mixin;

import dev.phasecore.Features;
//? if >=1.21.11 {
/*import net.minecraft.client.renderer.debug.EntityHitboxDebugRenderer;
*///?} else if >=1.21.9 {
/*import net.minecraft.client.renderer.feature.HitboxFeatureRenderer;
*///?} else
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game's own hitbox frames (F3+B) make room for those of the Hitboxes module, see EntityFrames. */
//? if >=1.21.11 {
/*@Mixin(EntityHitboxDebugRenderer.class)
*///?} else if >=1.21.9 {
/*@Mixin(HitboxFeatureRenderer.class)
*///?} else
@Mixin(EntityRenderDispatcher.class)
public abstract class HitboxRendererMixin {
    //? if >=1.21.11 {
    /*@Inject(method = "emitGizmos", at = @At("HEAD"), cancellable = true)
    private void phasecore$ownFrames(CallbackInfo ci) {
    *///?} else if >=1.21.9 {
    /*@Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void phasecore$ownFrames(CallbackInfo ci) {
    *///?} else if >=1.21.5 {
    @Inject(method = "renderHitboxes", at = @At("HEAD"), cancellable = true)
    private void phasecore$ownFrames(CallbackInfo ci) {
    //?} else {
    /*@Inject(method = "renderHitbox", at = @At("HEAD"), cancellable = true)
    private static void phasecore$ownFrames(CallbackInfo ci) {
    *///?}
        if (Features.on(Features.hitboxes)) {
            ci.cancel();
        }
    }
}
