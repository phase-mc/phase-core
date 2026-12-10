package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.phasecore.Features;
import dev.phasecore.visual.HandTint;
import dev.phasecore.visual.ViewModel;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Arm;
import net.minecraft.util.Hand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hands: place, size, swing, tint and transparency. Everything here depends on the frame only, because shader packs
 * may ask for the hand in one of two passes.
 */
@Mixin(HeldItemRenderer.class)
public abstract class HeldItemRendererMixin {
    @Inject(method = "renderFirstPersonItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/util/math/MatrixStack;push()V", ordinal = 0, shift = At.Shift.AFTER))
    private void phasecore$place(AbstractClientPlayerEntity player, float tickDelta, float pitch, Hand hand, float swing, ItemStack item,
                                 float equip, MatrixStack matrices, VertexConsumerProvider consumers, int light, CallbackInfo ci) {
        if (Features.on(Features.viewModel)) {
            boolean main = hand == Hand.MAIN_HAND;
            Features.viewModel.apply(matrices, main ? player.getMainArm() : player.getMainArm().getOpposite(), main, item);
        }
    }

    /** Tint and transparency: the hand is drawn through a tinting provider while it is asked for (see HandTint). */
    @ModifyVariable(method = "renderFirstPersonItem", at = @At("HEAD"), argsOnly = true)
    private VertexConsumerProvider phasecore$tint(VertexConsumerProvider consumers) {
        return HandTint.wrap(consumers);
    }

    @Inject(method = "renderFirstPersonItem", at = @At("RETURN"))
    private void phasecore$tintDone(CallbackInfo ci) {
        HandTint.end();
    }

    /** The seventh argument sinks the item after a hit and during a swap. */
    @ModifyVariable(method = "renderFirstPersonItem", at = @At("HEAD"), argsOnly = true, ordinal = 3)
    private float phasecore$steady(float equip) {
        return Features.on(Features.viewModel) && Features.viewModel.steady() ? 0f : equip;
    }

    /** A smaller swing is drawn here instead of the game's. */
    @WrapWithCondition(method = "renderFirstPersonItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/item/HeldItemRenderer;applySwingOffset(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/util/Arm;F)V"))
    private boolean phasecore$swing(HeldItemRenderer renderer, MatrixStack matrices, Arm arm, float progress) {
        float size = Features.on(Features.viewModel) ? Features.viewModel.swing() : 1f;
        if (size >= 1f || progress <= 0f) {
            return true;
        }
        ViewModel.smallSwing(matrices, arm, progress, size);
        return false;
    }
}
