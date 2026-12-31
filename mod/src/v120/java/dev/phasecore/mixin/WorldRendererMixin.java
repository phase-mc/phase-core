package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.phasecore.Features;
import dev.phasecore.compat.WorldView;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.world.level.biome.Biome;
//? if <1.21
/*import com.mojang.blaze3d.vertex.PoseStack;*/
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The view of the frame for the marked places. Atmosphere: snow instead of rain, with no splashes and no sound of drops. Dry biomes stay dry. */
@Mixin(LevelRenderer.class)
public abstract class WorldRendererMixin {
    /** The marked places are drawn on the HUD with the matrices of this very frame. */
    @Inject(method = "renderLevel", at = @At("HEAD"))
    //? if >=1.21 {
    private void phasecore$view(CallbackInfo ci, @Local(argsOnly = true) Camera camera, @Local(argsOnly = true, ordinal = 0) Matrix4f position,
                                @Local(argsOnly = true, ordinal = 1) Matrix4f projection) {
        WorldView.set(projection, position, camera.getPosition());
    }
    //?} else {
    /*private void phasecore$view(CallbackInfo ci, @Local(argsOnly = true) Camera camera, @Local(argsOnly = true) PoseStack matrices,
                                @Local(argsOnly = true) Matrix4f projection) {
        WorldView.set(projection, matrices.last().pose(), camera.getPosition());
    }
    *///?}

    //? if <1.21.4 {
    @ModifyExpressionValue(method = {"renderSnowAndRain", "tickRain"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/biome/Biome;getPrecipitationAt(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/biome/Biome$Precipitation;"))
    private Biome.Precipitation phasecore$snow(Biome.Precipitation precipitation) {
        return precipitation == Biome.Precipitation.RAIN && Features.on(Features.atmosphere) && Features.atmosphere.snow()
                ? Biome.Precipitation.SNOW : precipitation;
    }
    //?}
}
