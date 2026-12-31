package dev.phasecore.mixin;

//? if <1.21.4 {
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.phasecore.Features;
import dev.phasecore.visual.FogLight;
import dev.phasecore.visual.FogRules;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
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
@Mixin(FogRenderer.class)
public abstract class BackgroundRendererMixin {
    @Shadow
    private static float fogRed;
    @Shadow
    private static float fogGreen;
    @Shadow
    private static float fogBlue;

    @Unique
    private static boolean phasecore$moved;
    @Unique
    private static float phasecore$start;

    @ModifyArg(method = "setupFog", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;setShaderFogStart(F)V"))
    private static float phasecore$fogStart(float start, @Local(argsOnly = true) Camera camera,
                                            @Local(argsOnly = true) FogRenderer.FogMode type, @Local(argsOnly = true) boolean thick) {
        phasecore$moved = false;
        if (!FogLight.on()) {
            return start;
        }
        FogRules.Fog fog = FogLight.fog(camera, type == FogRenderer.FogMode.FOG_SKY, thick);
        phasecore$moved = Features.fogLight.movesDistance(fog);
        phasecore$start = phasecore$moved ? Features.fogLight.start(start) : start;
        return phasecore$start;
    }

    @ModifyArg(method = "setupFog", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;setShaderFogEnd(F)V"))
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

    @Inject(method = "setupColor", at = @At("TAIL"))
    private static void phasecore$fogColor(Camera camera, float tickDelta, ClientLevel world, int viewDistance, float skyDarkness,
                                           CallbackInfo ci) {
        if (!FogLight.on()) {
            return;
        }
        float k = Features.fogLight.tint(FogLight.fog(camera, false, false));
        if (k <= 0f) {
            return;
        }
        int c = Features.fogLight.tintColor();
        fogRed += (((c >> 16) & 0xFF) / 255f - fogRed) * k;
        fogGreen += (((c >> 8) & 0xFF) / 255f - fogGreen) * k;
        fogBlue += ((c & 0xFF) / 255f - fogBlue) * k;
        RenderSystem.clearColor(fogRed, fogGreen, fogBlue, 0f);
    }
}
//?}
