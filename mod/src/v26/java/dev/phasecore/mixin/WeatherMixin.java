package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.phasecore.Features;
//? if >=26.2 {
import net.minecraft.client.multiplayer.ClientLevel;
//?} else
/*import net.minecraft.client.renderer.WeatherEffectRenderer;*/
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Atmosphere: snow instead of rain, with no splashes and no sound of drops. Dry biomes stay dry. */
//? if >=26.2 {
@Mixin(ClientLevel.class)
//?} else
/*@Mixin(WeatherEffectRenderer.class)*/
public abstract class WeatherMixin {
    @ModifyReturnValue(method = "getPrecipitationAt", at = @At("RETURN"))
    private Biome.Precipitation phasecore$snow(Biome.Precipitation precipitation) {
        return precipitation == Biome.Precipitation.RAIN && Features.on(Features.atmosphere) && Features.atmosphere.snow()
                ? Biome.Precipitation.SNOW : precipitation;
    }
}
