package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.phasecore.Features;
import dev.phasecore.ui.core.Motion;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    /** One shared clock step per frame, before the world, the HUD and the screens draw. */
    @Inject(method = "render", at = @At("HEAD"))
    private void phasecore$clock(CallbackInfo ci) {
        Motion.frame();
    }

    /** Once the world is drawn and before the HUD: the sharp world cover, then motion blur. */
    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;tryTakeScreenshotIfNeeded()V", shift = At.Shift.AFTER))
    private void phasecore$worldCover(CallbackInfo ci) {
        dev.phasecore.visual.WorldCover.tick(Minecraft.getInstance());
        dev.phasecore.visual.MotionBlur.worldDrawn(Minecraft.getInstance());
    }

    /** Zoom narrows the world FOV only; the held item keeps its normal FOV. */
    @ModifyReturnValue(method = "getFov", at = @At("RETURN"))
    private /*? if >=1.21.4 {*//*float*//*?} else {*/double/*?}*/ phasecore$zoom(/*? if >=1.21.4 {*//*float*//*?} else {*/double/*?}*/ fov, Camera camera, float tickDelta, boolean changingFov) {
        if (!changingFov || Features.zoom == null) {
            return fov;
        }
        float divisor = Features.zoom.fovDivisor();
        return divisor > 1.0001f ? fov / divisor : fov;
    }

    /** Clean view: no camera tilt on damage (the death tilt stays). */
    @Inject(method = "bobHurt", at = @At("HEAD"), cancellable = true)
    private void phasecore$noHurtTilt(PoseStack matrices, float tickDelta, CallbackInfo ci) {
        if (Features.on(Features.cleanView) && Features.cleanView.hurtTilt.on()
                && Minecraft.getInstance().getCameraEntity() instanceof LivingEntity living && !living.isDeadOrDying()) {
            ci.cancel();
        }
    }

    /** Clean view: the totem does its work without covering the screen. */
    @Inject(method = "displayItemActivation", at = @At("HEAD"), cancellable = true)
    private void phasecore$noTotem(ItemStack stack, CallbackInfo ci) {
        if (!stack.is(Items.TOTEM_OF_UNDYING)) {
            return;
        }
        Features.island.totemUsed();
        if (Features.on(Features.cleanView) && Features.cleanView.totem.on()) {
            ci.cancel();
        }
    }

    /** Totem: the game's totem on screen at the chosen size (the whole animation stays, only smaller). */
    @WrapOperation(method = "renderItemActivationAnimation", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/PoseStack;scale(FFF)V"))
    private void phasecore$totemSize(PoseStack matrices, float x, float y, float z, Operation<Void> original) {
        float k = Features.totem == null ? 1f : Features.totem.screenScale();
        original.call(matrices, x * k, y * k, z * k);
    }
}
