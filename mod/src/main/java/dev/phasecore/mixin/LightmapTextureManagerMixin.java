package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.phasecore.Features;
import net.minecraft.client.render.LightmapTextureManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Fullbright: the lightmap sees a very high gamma, so every light level maps to full brightness. «Туман и свет» lifts
 * the gamma a little instead. Only the value read is changed: the option itself stays the player's.
 */
@Mixin(LightmapTextureManager.class)
public abstract class LightmapTextureManagerMixin {
    @Unique
    private static final Double phasecore$FULL = 16.0;

    /** The second option read by the update is the gamma, after the darkness effect. */
    @ModifyExpressionValue(method = "update", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/option/SimpleOption;getValue()Ljava/lang/Object;", ordinal = 1))
    private Object phasecore$fullbright(Object gamma) {
        if (Features.on(Features.fullbright)) {
            return phasecore$FULL;
        }
        return Features.fogLight != null ? Features.fogLight.gamma(gamma) : gamma;
    }
}
