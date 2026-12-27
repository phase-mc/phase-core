package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.phasecore.Features;
import dev.phasecore.visual.FogLight;
import dev.phasecore.visual.FogRules;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.joml.Vector4f;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * «Туман и свет»: the distance and the colour of the fog. The game has already chosen the fog for the camera; the
 * rules of {@link FogRules} decide whether it may be changed, so blindness, darkness, lava and powder snow keep theirs.
 */
@Mixin(FogRenderer.class)
public abstract class BackgroundRendererMixin {
    /** The game keeps two fogs apart, the one of the place and the one of the render distance; the nearer one shows. */
    @Inject(method = "setupFog", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER,
            target = "Lnet/minecraft/client/renderer/fog/FogData;renderDistanceEnd:F"))
    private void phasecore$fogDistance(Camera camera, int viewDistance, DeltaTracker tickCounter, float skyDarkness, ClientLevel world,
                                       CallbackInfoReturnable<Vector4f> cir, @Local FogData data) {
        if (!FogLight.on()) {
            return;
        }
        FogRules.Fog fog = FogLight.fog(camera, false, false);
        if (!Features.fogLight.movesDistance(fog)) {
            return;
        }
        data.environmentalEnd = Features.fogLight.end(data.environmentalEnd);
        // the fog never starts behind its own end
        data.environmentalStart = Math.min(Features.fogLight.start(data.environmentalStart), data.environmentalEnd - 1f);
        if (fog != FogRules.Fog.WATER) {
            data.renderDistanceEnd = Features.fogLight.end(data.renderDistanceEnd);
            data.renderDistanceStart = Math.min(Features.fogLight.start(data.renderDistanceStart), data.renderDistanceEnd - 1f);
        }
    }

    @ModifyReturnValue(method = "computeFogColor", at = @At("RETURN"))
    private Vector4f phasecore$fogColor(Vector4f color, Camera camera, float tickDelta, ClientLevel world, int viewDistance,
                                        float skyDarkness) {
        if (!FogLight.on()) {
            return color;
        }
        float k = Features.fogLight.tint(FogLight.fog(camera, false, false));
        if (k <= 0f) {
            return color;
        }
        int c = Features.fogLight.tintColor();
        color.x += (((c >> 16) & 0xFF) / 255f - color.x) * k;
        color.y += (((c >> 8) & 0xFF) / 255f - color.y) * k;
        color.z += ((c & 0xFF) / 255f - color.z) * k;
        return color;
    }
}
