package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.phasecore.Features;
//? if >=26.1 {
/*import net.minecraft.client.renderer.LightmapRenderStateExtractor;
*///?} else {
import net.minecraft.client.renderer.LightTexture;
//?}
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Fullbright: the lightmap sees a very high gamma, so every light level maps to full brightness. «Туман и свет» lifts
 * the gamma a little instead. Only the value read is changed: the option itself stays the player's.
 */
//? if >=26.1 {
/*@Mixin(LightmapRenderStateExtractor.class)
*///?} else {
@Mixin(LightTexture.class)
//?}
public abstract class LightmapTextureManagerMixin {
    /** Which option read by the update is the gamma: it comes after the darkness effect. */
    //? if >=1.21.11 && <26.1 {
    /*private static final int GAMMA = 2;
    *///?} else {
    private static final int GAMMA = 1;
    //?}

    @Unique
    private static final Double phasecore$FULL = 16.0;

    //? if >=26.1 {
    /*@ModifyExpressionValue(method = "extract", at = @At(value = "INVOKE",
    *///?} else {
    @ModifyExpressionValue(method = "updateLightTexture", at = @At(value = "INVOKE",
    //?}
            target = "Lnet/minecraft/client/OptionInstance;get()Ljava/lang/Object;", ordinal = GAMMA))
    private Object phasecore$fullbright(Object gamma) {
        if (Features.on(Features.fullbright)) {
            return phasecore$FULL;
        }
        return Features.fogLight != null ? Features.fogLight.gamma(gamma) : gamma;
    }
}
