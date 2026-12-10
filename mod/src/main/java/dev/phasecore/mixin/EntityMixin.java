package dev.phasecore.mixin;

import dev.phasecore.Features;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Mouse look of the local player: slower while zoomed, redirected to the camera in freelook. */
@Mixin(Entity.class)
public abstract class EntityMixin {
    private boolean phasecore$isLocalPlayer() {
        return (Object) this == MinecraftClient.getInstance().player;
    }

    @ModifyVariable(method = "changeLookDirection", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private double phasecore$zoomX(double dx) {
        return Features.zoom != null && phasecore$isLocalPlayer() ? dx * Features.zoom.mouseScale() : dx;
    }

    @ModifyVariable(method = "changeLookDirection", at = @At("HEAD"), argsOnly = true, ordinal = 1)
    private double phasecore$zoomY(double dy) {
        return Features.zoom != null && phasecore$isLocalPlayer() ? dy * Features.zoom.mouseScale() : dy;
    }

    @Inject(method = "changeLookDirection", at = @At("HEAD"), cancellable = true)
    private void phasecore$freelook(double dx, double dy, CallbackInfo ci) {
        if (Features.freelook != null && Features.freelook.active() && phasecore$isLocalPlayer()) {
            Features.freelook.look(dx, dy);
            ci.cancel();
        }
    }
}
