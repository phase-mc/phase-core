package dev.phasecore.mixin;

//? if <1.21.4 {
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.phasecore.Features;
import dev.phasecore.visual.HandTint;
import dev.phasecore.visual.ViewModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hands: place, size, swing, tint and transparency. Everything here depends on the frame only, because shader packs
 * may ask for the hand in one of two passes.
 */
@Mixin(ItemInHandRenderer.class)
public abstract class HeldItemRendererMixin {
    @Inject(method = "renderArmWithItem", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/PoseStack;pushPose()V", ordinal = 0, shift = At.Shift.AFTER))
    private void phasecore$place(AbstractClientPlayer player, float tickDelta, float pitch, InteractionHand hand, float swing, ItemStack item,
                                 float equip, PoseStack matrices, MultiBufferSource consumers, int light, CallbackInfo ci) {
        if (Features.on(Features.viewModel)) {
            boolean main = hand == InteractionHand.MAIN_HAND;
            Features.viewModel.apply(matrices, main ? player.getMainArm() : player.getMainArm().getOpposite(), main, item);
        }
    }

    /** Tint and transparency: the hand is drawn through a tinting provider while it is asked for (see HandTint). */
    @ModifyVariable(method = "renderArmWithItem", at = @At("HEAD"), argsOnly = true)
    private MultiBufferSource phasecore$tint(MultiBufferSource consumers) {
        return HandTint.wrap(consumers);
    }

    @Inject(method = "renderArmWithItem", at = @At("RETURN"))
    private void phasecore$tintDone(CallbackInfo ci) {
        HandTint.end();
    }

    /** The seventh argument sinks the item after a hit and during a swap. */
    @ModifyVariable(method = "renderArmWithItem", at = @At("HEAD"), argsOnly = true, ordinal = 3)
    private float phasecore$steady(float equip) {
        return Features.on(Features.viewModel) && Features.viewModel.steady() ? 0f : equip;
    }

    /** A smaller swing is drawn here instead of the game's. */
    @WrapWithCondition(method = "renderArmWithItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ItemInHandRenderer;applyItemArmAttackTransform(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/entity/HumanoidArm;F)V"))
    private boolean phasecore$swing(ItemInHandRenderer renderer, PoseStack matrices, HumanoidArm arm, float progress) {
        float size = Features.on(Features.viewModel) ? Features.viewModel.swing() : 1f;
        if (size >= 1f || progress <= 0f) {
            return true;
        }
        ViewModel.smallSwing(matrices, arm, progress, size);
        return false;
    }
}
//?}
