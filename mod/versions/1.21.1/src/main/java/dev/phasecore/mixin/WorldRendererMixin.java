package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.phasecore.Features;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Atmosphere: snow instead of rain, with no splashes and no sound of drops. Dry biomes stay dry. */
@Mixin(LevelRenderer.class)
public abstract class WorldRendererMixin {
    @ModifyExpressionValue(method = {"renderSnowAndRain", "tickRain"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/biome/Biome;getPrecipitationAt(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/biome/Biome$Precipitation;"))
    private Biome.Precipitation phasecore$snow(Biome.Precipitation precipitation) {
        return precipitation == Biome.Precipitation.RAIN && Features.on(Features.atmosphere) && Features.atmosphere.snow()
                ? Biome.Precipitation.SNOW : precipitation;
    }
}
