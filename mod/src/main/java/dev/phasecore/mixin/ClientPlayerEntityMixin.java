package dev.phasecore.mixin;

import dev.phasecore.Features;
import net.minecraft.client.network.ClientPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The drop key does not throw an item out of a locked slot. */
@Mixin(ClientPlayerEntity.class)
public abstract class ClientPlayerEntityMixin {
    @Inject(method = "dropSelectedItem", at = @At("HEAD"), cancellable = true)
    private void phasecore$keepLocked(boolean entireStack, CallbackInfoReturnable<Boolean> cir) {
        if (!Features.lockSlot.allowsDrop((ClientPlayerEntity) (Object) this)) {
            cir.setReturnValue(false);
        }
    }
}
