package dev.phasecore.mixin;

//? if <26.1 {
import dev.phasecore.Features;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The drop key does not throw an item out of a locked slot. */
@Mixin(LocalPlayer.class)
public abstract class ClientPlayerEntityMixin {
    @Inject(method = "drop(Z)Z", at = @At("HEAD"), cancellable = true)
    private void phasecore$keepLocked(boolean entireStack, CallbackInfoReturnable<Boolean> cir) {
        if (!Features.lockSlot.allowsDrop((LocalPlayer) (Object) this)) {
            cir.setReturnValue(false);
        }
    }
}
//?}
