package dev.phasecore.mixin;

import dev.phasecore.Features;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.world.BlockView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Freelook turns the camera instead of the player; Smooth UI eases it out of the first person. */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @ModifyArg(method = "update", index = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/Camera;setRotation(FF)V", ordinal = 0))
    private float phasecore$freelookYaw(float yaw) {
        return Features.freelook != null && Features.freelook.active() ? Features.freelook.yaw() : yaw;
    }

    @ModifyArg(method = "update", index = 1, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/Camera;setRotation(FF)V", ordinal = 0))
    private float phasecore$freelookPitch(float pitch) {
        return Features.freelook != null && Features.freelook.active() ? Features.freelook.pitch() : pitch;
    }

    @Inject(method = "update", at = @At("HEAD"))
    private void phasecore$perspective(BlockView area, Entity focused, boolean thirdPerson, boolean inverse, float tickDelta,
                                       CallbackInfo ci) {
        Features.smooth.perspective(thirdPerson);
    }

    @ModifyArg(method = "update", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/Camera;clipToSpace(F)F"))
    private float phasecore$distance(float distance) {
        return distance * Features.smooth.cameraDistance();
    }
}
