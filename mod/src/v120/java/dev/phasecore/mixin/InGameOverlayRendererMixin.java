package dev.phasecore.mixin;

//? if <1.21.4 {
import com.mojang.blaze3d.vertex.PoseStack;
import dev.phasecore.Features;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import net.minecraft.world.effect.MobEffects;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Clean view: first-person fire is lowered, or hidden when it cannot hurt; no water texture on the screen. */
@Mixin(ScreenEffectRenderer.class)
public abstract class InGameOverlayRendererMixin {
    @Inject(method = "renderFire", at = @At("HEAD"), cancellable = true)
    private static void phasecore$fireStart(Minecraft client, PoseStack matrices, CallbackInfo ci) {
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
    private static void phasecore$noWater(Minecraft client, PoseStack matrices, CallbackInfo ci) {
        if (Features.on(Features.cleanView) && Features.cleanView.water.on()) {
            ci.cancel();
        }
    }

    @Inject(method = "renderFire", at = @At("RETURN"))
    private static void phasecore$fireEnd(Minecraft client, PoseStack matrices, CallbackInfo ci) {
        if (Features.fireShifted) {
            Features.fireShifted = false;
            matrices.popPose();
        }
    }
}
//?}
