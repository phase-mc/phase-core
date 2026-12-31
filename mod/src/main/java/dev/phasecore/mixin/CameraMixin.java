package dev.phasecore.mixin;

//? if <26.1
import com.llamalad7.mixinextras.sugar.Local;
import dev.phasecore.Features;
import net.minecraft.client.Camera;
//? if >=26.1
/*import net.minecraft.client.Minecraft;*/
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
//? if >=1.21.4
/*import org.spongepowered.asm.mixin.injection.Slice;*/
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Freelook turns the camera instead of the player; Smooth UI eases it out of the first person. */
@Mixin(Camera.class)
public abstract class CameraMixin {
    //? if >=26.1 {
    /*@ModifyArg(method = "alignWithEntity", index = 0, slice = @Slice(to = @At(value = "CONSTANT", args = "floatValue=180.0", ordinal = 0)),
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setRotation(FF)V"))
    *///?} else if >=1.21.4 {
    /*@ModifyArg(method = "setup", index = 0, slice = @Slice(to = @At(value = "CONSTANT", args = "floatValue=180.0", ordinal = 0)),
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setRotation(FF)V"))
    *///?} else {
    @ModifyArg(method = "setup", index = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Camera;setRotation(FF)V", ordinal = 0))
    //?}
    private float phasecore$freelookYaw(float yaw) {
        return Features.freelook != null && Features.freelook.active() ? Features.freelook.yaw() : yaw;
    }

    //? if >=26.1 {
    /*@ModifyArg(method = "alignWithEntity", index = 1, slice = @Slice(to = @At(value = "CONSTANT", args = "floatValue=180.0", ordinal = 0)),
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setRotation(FF)V"))
    *///?} else if >=1.21.4 {
    /*@ModifyArg(method = "setup", index = 1, slice = @Slice(to = @At(value = "CONSTANT", args = "floatValue=180.0", ordinal = 0)),
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setRotation(FF)V"))
    *///?} else {
    @ModifyArg(method = "setup", index = 1, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Camera;setRotation(FF)V", ordinal = 0))
    //?}
    private float phasecore$freelookPitch(float pitch) {
        return Features.freelook != null && Features.freelook.active() ? Features.freelook.pitch() : pitch;
    }

    //? if >=26.1 {
    /*@Inject(method = "alignWithEntity", at = @At("HEAD"))
    private void phasecore$perspective(CallbackInfo ci) {
        Features.smooth.perspective(!Minecraft.getInstance().options.getCameraType().isFirstPerson());
    }
    *///?} else {
    @Inject(method = "setup", at = @At("HEAD"))
    private void phasecore$perspective(CallbackInfo ci, @Local(argsOnly = true, ordinal = 0) boolean thirdPerson) {
        Features.smooth.perspective(thirdPerson);
    }
    //?}

    //? if >=26.1 {
    /*@ModifyArg(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;getMaxZoom(F)F"))
    private float phasecore$distance(float distance) {
        return distance * Features.smooth.cameraDistance();
    }
    *///?} else if >=1.21 {
    @ModifyArg(method = "setup", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;getMaxZoom(F)F"))
    private float phasecore$distance(float distance) {
        return distance * Features.smooth.cameraDistance();
    }
    //?} else {
    /*@ModifyArg(method = "setup", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;getMaxZoom(D)D"))
    private double phasecore$distance(double distance) {
        return distance * Features.smooth.cameraDistance();
    }
    *///?}
}
