package dev.phasecore.mixin;

import dev.phasecore.Features;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.hud.InGameOverlayRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.effect.StatusEffects;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Clean view: first-person fire is lowered, or hidden when it cannot hurt; no water texture on the screen. */
@Mixin(InGameOverlayRenderer.class)
public abstract class InGameOverlayRendererMixin {
    @Inject(method = "renderFireOverlay", at = @At("HEAD"), cancellable = true)
    private static void phasecore$fireStart(MinecraftClient client, MatrixStack matrices, CallbackInfo ci) {
        Features.fireShifted = false;
        if (Features.on(Features.cleanView) && Features.cleanView.safeFire.on() && client.player != null
                && (client.player.hasStatusEffect(StatusEffects.FIRE_RESISTANCE) || client.player.isCreative())) {
            ci.cancel();
            return;
        }
        if (Features.on(Features.cleanView) && Features.cleanView.lowFire.on()) {
            matrices.push();
            matrices.translate(0f, -Features.cleanView.fireOffset.value(), 0f);
            Features.fireShifted = true;
        }
    }

    @Inject(method = "renderUnderwaterOverlay", at = @At("HEAD"), cancellable = true)
    private static void phasecore$noWater(MinecraftClient client, MatrixStack matrices, CallbackInfo ci) {
        if (Features.on(Features.cleanView) && Features.cleanView.water.on()) {
            ci.cancel();
        }
    }

    @Inject(method = "renderFireOverlay", at = @At("RETURN"))
    private static void phasecore$fireEnd(MinecraftClient client, MatrixStack matrices, CallbackInfo ci) {
        if (Features.fireShifted) {
            Features.fireShifted = false;
            matrices.pop();
        }
    }
}
