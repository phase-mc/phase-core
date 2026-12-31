package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.phasecore.Features;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.ScreenEffectRenderer;
//? if >=1.21.9
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.world.effect.MobEffects;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Clean view: first-person fire is lowered, or hidden when it cannot hurt; no water texture on the screen. */
@Mixin(ScreenEffectRenderer.class)
public abstract class InGameOverlayRendererMixin {
    @Inject(method = "renderFire", at = @At("HEAD"), cancellable = true)
    private static void phasecore$fireStart(PoseStack matrices, MultiBufferSource consumers, /*? if >=1.21.9 {*/TextureAtlasSprite sprite, /*?}*/CallbackInfo ci) {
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

    @Inject(method = "renderWater", at = @At("HEAD"), cancellable = true)
    private static void phasecore$noWater(Minecraft client, PoseStack matrices, MultiBufferSource consumers, CallbackInfo ci) {
        if (Features.on(Features.cleanView) && Features.cleanView.water.on()) {
            ci.cancel();
        }
    }

    @Inject(method = "renderFire", at = @At("RETURN"))
    private static void phasecore$fireEnd(PoseStack matrices, MultiBufferSource consumers, /*? if >=1.21.9 {*/TextureAtlasSprite sprite, /*?}*/CallbackInfo ci) {
        if (Features.fireShifted) {
            Features.fireShifted = false;
            matrices.popPose();
        }
    }

    //? if >=1.21.6 {
    /** Totem: the game's totem on screen at the chosen size (the whole animation stays, only smaller). */
    @WrapOperation(method = "renderItemActivationAnimation", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/PoseStack;scale(FFF)V"))
    private void phasecore$totemSize(PoseStack matrices, float x, float y, float z, Operation<Void> original) {
        float k = Features.totem == null ? 1f : Features.totem.screenScale();
        original.call(matrices, x * k, y * k, z * k);
    }
    //?}
}
