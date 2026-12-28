package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.phasecore.Features;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Zoom narrows the world FOV only; the held item keeps its normal FOV. */
@Mixin(Camera.class)
public abstract class CameraFovMixin {
    @ModifyReturnValue(method = "calculateFov", at = @At("RETURN"))
    private float phasecore$zoom(float fov) {
        float divisor = Features.zoom == null ? 1f : Features.zoom.fovDivisor();
        return divisor > 1.0001f ? fov / divisor : fov;
    }
}
