package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.phasecore.Features;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import net.minecraft.world.effect.MobEffects;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Clean view: first-person fire is lowered, or hidden when it cannot hurt; no water texture on the screen. */
@Mixin(ScreenEffectRenderer.class)
public abstract class InGameOverlayRendererMixin {
    @Unique
    //? if >=26.2 {
    private static final String FIRE = "submitFire";
    //?} else
    /*private static final String FIRE = "renderFire";*/

    @Unique
    //? if >=26.2 {
    private static final String WATER = "submitWater";
    //?} else
    /*private static final String WATER = "renderWater";*/

    @Inject(method = FIRE, at = @At("HEAD"), cancellable = true)
    private static void phasecore$fireStart(CallbackInfo ci, @Local(argsOnly = true) PoseStack matrices) {
        Minecraft client = Minecraft.getInstance();
        Features.fireShifted = false;
        if (Features.on(Features.cleanView) && Features.cleanView.safeFire.on() && client.player != null
                && (client.player.hasEffect(MobEffects.FIRE_RESISTANCE) || client.player.isCreative())) {
            ci.cancel();
            return;
        }
        if (Features.on(Features.cleanView) && Features.cleanView.lowFire.on()) {
            matrices.pushPose();
            matrices.translate(0f, -Features.cleanView.fireOffset.value(), 0f);
            Features.fireShifted = true;
        }
    }

    @Inject(method = WATER, at = @At("HEAD"), cancellable = true)
    private static void phasecore$noWater(CallbackInfo ci) {
        if (Features.on(Features.cleanView) && Features.cleanView.water.on()) {
            ci.cancel();
        }
    }

    @Inject(method = FIRE, at = @At("RETURN"))
    private static void phasecore$fireEnd(CallbackInfo ci, @Local(argsOnly = true) PoseStack matrices) {
        if (Features.fireShifted) {
            Features.fireShifted = false;
            matrices.popPose();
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
