package dev.phasecore.mixin;

import dev.phasecore.visual.Nametags;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The player's own name in the third person. */
@Mixin(LivingEntityRenderer.class)
public abstract class LivingEntityRendererMixin {
    //? if >=1.21.11 {
    /*@Inject(method = "shouldShowName(Lnet/minecraft/world/entity/LivingEntity;D)Z", at = @At("RETURN"), cancellable = true)
    private void phasecore$ownName(LivingEntity entity, double distance, CallbackInfoReturnable<Boolean> cir) {
    *///?} else {
    @Inject(method = "shouldShowName(Lnet/minecraft/world/entity/LivingEntity;)Z", at = @At("RETURN"), cancellable = true)
    private void phasecore$ownName(LivingEntity entity, CallbackInfoReturnable<Boolean> cir) {
    //?}
        if (!cir.getReturnValueZ() && Nametags.ownShown(entity)) {
            cir.setReturnValue(true);
        }
    }
}
