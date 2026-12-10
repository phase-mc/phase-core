package dev.phasecore.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.phasecore.Features;
import dev.phasecore.visual.FogLight;
import dev.phasecore.visual.FogRules;
import net.minecraft.client.render.BackgroundRenderer;
import net.minecraft.client.render.Camera;
import net.minecraft.client.world.ClientWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * «Туман и свет»: the distance and the colour of the fog. The game has already chosen the fog for the camera; the
 * rules of {@link FogRules} decide whether it may be changed, so blindness, darkness, lava and powder snow keep theirs.
 */
@Mixin(BackgroundRenderer.class)
public abstract class BackgroundRendererMixin {
    @Shadow
    private static float red;
    @Shadow
    private static float green;
    @Shadow
    private static float blue;

    @Unique
    private static boolean phasecore$moved;
    @Unique
    private static float phasecore$start;

    @ModifyArg(method = "applyFog", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;setShaderFogStart(F)V"))
    private static float phasecore$fogStart(float start, @Local(argsOnly = true) Camera camera,
                                            @Local(argsOnly = true) BackgroundRenderer.FogType type, @Local(argsOnly = true) boolean thick) {
        phasecore$moved = false;
        if (!FogLight.on()) {
            return start;
        }
        FogRules.Fog fog = FogLight.fog(camera, type == BackgroundRenderer.FogType.FOG_SKY, thick);
        phasecore$moved = Features.fogLight.movesDistance(fog);
        phasecore$start = phasecore$moved ? Features.fogLight.start(start) : start;
        return phasecore$start;
    }

    @ModifyArg(method = "applyFog", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;setShaderFogEnd(F)V"))
    private static float phasecore$fogEnd(float end) {
        if (!phasecore$moved) {
            return end;
        }
        phasecore$moved = false;
        float e = Features.fogLight.end(end);
        // the fog never starts behind its own end
        if (phasecore$start > e - 1f) {
            RenderSystem.setShaderFogStart(Math.max(0f, e - 1f));
        }
        return e;
    }

    @Inject(method = "render", at = @At("TAIL"))
    private static void phasecore$fogColor(Camera camera, float tickDelta, ClientWorld world, int viewDistance, float skyDarkness,
                                           CallbackInfo ci) {
        if (!FogLight.on()) {
            return;
        }
        float k = Features.fogLight.tint(FogLight.fog(camera, false, false));
        if (k <= 0f) {
            return;
        }
        int c = Features.fogLight.tintColor();
        red += (((c >> 16) & 0xFF) / 255f - red) * k;
        green += (((c >> 8) & 0xFF) / 255f - green) * k;
        blue += ((c & 0xFF) / 255f - blue) * k;
        RenderSystem.clearColor(red, green, blue, 0f);
    }
}
