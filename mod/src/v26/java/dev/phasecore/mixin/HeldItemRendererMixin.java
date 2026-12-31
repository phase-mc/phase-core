package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.phasecore.Features;
import dev.phasecore.visual.HandTint;
import dev.phasecore.visual.ViewModel;
//? if >=26.3 {
/*import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
*///?} else {
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
//?}
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hands: place, size, swing, tint and transparency. Everything here depends on the frame only, because shader packs
 * may ask for the hand in one of two passes.
 */
//? if >=26.3 {
/*@Mixin(FirstPersonHandsAndItemsRenderer.class)
*///?} else {
@Mixin(ItemInHandRenderer.class)
//?}
public abstract class HeldItemRendererMixin {
    @Unique
    //? if >=26.4 {
    /*private static final String SWING = "swingArmWithItem";
    *///?} else {
    private static final String SWING = "swingArm";
    //?}
    @Unique
    //? if >=26.2 {
    private static final String ARM = "submitArmWithItem";
    //?} else
    /*private static final String ARM = "renderArmWithItem";*/

    @Inject(method = ARM, at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/PoseStack;pushPose()V", ordinal = 0, shift = At.Shift.AFTER))
    //? if >=26.3 {
    /*private void phasecore$place(PlayerRenderState player, FirstPersonHandsAndItemsRenderState hands, float tickDelta, float pitch,
    *///?} else {
    private void phasecore$place(AbstractClientPlayer player, float tickDelta, float pitch,
    //?}
                                 InteractionHand hand, float swing, ItemStack item, float equip, PoseStack matrices,
                                 SubmitNodeCollector queue, int light, CallbackInfo ci) {
        if (Features.on(Features.viewModel)) {
            //? if >=26.3 {
            /*HumanoidArm arm = player.avatarRenderState.mainArm;
            *///?} else {
            HumanoidArm arm = player.getMainArm();
            //?}
            boolean main = hand == InteractionHand.MAIN_HAND;
            Features.viewModel.apply(matrices, main ? arm : arm.getOpposite(), main, item);
        }
    }

    /** Tint and transparency: the game makes the vertices of both hands right after this method, before 26.2 at its
     * end (see HandTint and HandFrameMixin). */
    //? if >=26.2 {
    @Inject(method = "submitHandsWithItems", at = @At("RETURN"))
    //?} else
    /*@Inject(method = "renderHandsWithItems", at = @At("HEAD"))*/
    private void phasecore$tint(CallbackInfo ci) {
        HandTint.start();
    }

    /** The seventh argument sinks the item after a hit and during a swap. */
    @ModifyVariable(method = ARM, at = @At("HEAD"), argsOnly = true, ordinal = 3)
    private float phasecore$steady(float equip) {
        return Features.on(Features.viewModel) && Features.viewModel.steady() ? 0f : equip;
    }

    /** A smaller swing is drawn here instead of the game's. */
    //? if >=26.3 {
    /*@WrapWithCondition(method = SWING, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/FirstPersonHandsAndItemsRenderer;applyItemArmAttackTransform(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/entity/HumanoidArm;F)V"))
    private boolean phasecore$swing(FirstPersonHandsAndItemsRenderer renderer,
    *///?} else {
    @WrapWithCondition(method = SWING, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ItemInHandRenderer;applyItemArmAttackTransform(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/entity/HumanoidArm;F)V"))
    private boolean phasecore$swing(ItemInHandRenderer renderer,
    //?}
                                    PoseStack matrices, HumanoidArm arm, float progress) {
        float size = Features.on(Features.viewModel) ? Features.viewModel.swing() : 1f;
        if (size >= 1f || progress <= 0f) {
            return true;
        }
        ViewModel.smallSwing(matrices, arm, progress, size);
        return false;
    }
}
