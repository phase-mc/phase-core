package dev.phasecore.mixin;

//? if <1.21.6 {
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.phasecore.Features;
import dev.phasecore.visual.FogLight;
import dev.phasecore.visual.FogRules;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogParameters;
import net.minecraft.client.renderer.FogRenderer;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * «Туман и свет»: the distance and the colour of the fog. The game has already chosen the fog for the camera; the
 * rules of {@link FogRules} decide whether it may be changed, so blindness, darkness, lava and powder snow keep theirs.
 */
@Mixin(FogRenderer.class)
public abstract class FogMixin {
    @ModifyReturnValue(method = "setupFog", at = @At("RETURN"))
    private static FogParameters phasecore$fogDistance(FogParameters game, Camera camera, FogRenderer.FogMode type, Vector4f color,
                                                       float viewDistance, boolean thick, float tickDelta) {
        if (!FogLight.on() || game == FogParameters.NO_FOG) {
            return game;
        }
        FogRules.Fog fog = FogLight.fog(camera, type == FogRenderer.FogMode.FOG_SKY, thick);
        if (!Features.fogLight.movesDistance(fog)) {
            return game;
        }
        float end = Features.fogLight.end(game.end());
        // the fog never starts behind its own end
        float start = Math.min(Features.fogLight.start(game.start()), end - 1f);
        return new FogParameters(start, end, game.shape(), game.red(), game.green(), game.blue(), game.alpha());
    }

    @ModifyReturnValue(method = "computeFogColor", at = @At("RETURN"))
    private static Vector4f phasecore$fogColor(Vector4f color, Camera camera, float tickDelta, ClientLevel world, int viewDistance,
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
//?}
