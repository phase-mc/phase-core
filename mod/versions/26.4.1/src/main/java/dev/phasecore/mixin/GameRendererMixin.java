package dev.phasecore.mixin;

import dev.phasecore.Features;
import dev.phasecore.compat.GuiShapes;
import dev.phasecore.ui.core.Motion;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    /** One shared clock step per frame, before the world, the HUD and the screens draw. */
    @Inject(method = "update", at = @At("HEAD"))
    private void phasecore$clock(DeltaTracker tickCounter, CallbackInfo ci) {
        Motion.frame();
        GuiShapes.newFrame();
    }

    /** The sharp world cover: taken right after the game's own icon check, once the world is drawn and before the HUD. */
    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;tryTakeScreenshotIfNeeded()V", shift = At.Shift.AFTER))
    private void phasecore$worldCover(CallbackInfo ci) {
        dev.phasecore.visual.WorldCover.tick(Minecraft.getInstance());
    }

    /** Clean view: no camera tilt on damage (the death tilt stays). */
    @Inject(method = "bobHurt", at = @At("HEAD"), cancellable = true)
    private void phasecore$noHurtTilt(CallbackInfo ci) {
        if (Features.on(Features.cleanView) && Features.cleanView.hurtTilt.on()
                && Minecraft.getInstance().getCameraEntity() instanceof LivingEntity living && !living.isDeadOrDying()) {
            ci.cancel();
        }
    }
}
