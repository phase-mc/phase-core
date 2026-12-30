package dev.phasecore.mixin;

import dev.phasecore.Features;
//? if >=26.3 {
/*import net.minecraft.client.multiplayer.MultiPlayerGameMode;
*///?}
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
//? if >=26.3 {
/*import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?} else {
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
//?}

/** The drop key does not throw an item out of a locked slot. */
//? if >=26.3 {
/*@Mixin(MultiPlayerGameMode.class)
*///?} else {
@Mixin(LocalPlayer.class)
//?}
public abstract class DropKeyMixin {
    //? if >=26.3 {
    /*@Inject(method = "dropItem", at = @At("HEAD"), cancellable = true)
    private void phasecore$keepLocked(LocalPlayer player, boolean entireStack, CallbackInfo ci) {
        if (!Features.lockSlot.allowsDrop(player)) {
            ci.cancel();
        }
    }
    *///?} else {
    @Inject(method = "drop(Z)Z", at = @At("HEAD"), cancellable = true)
    private void phasecore$keepLocked(boolean entireStack, CallbackInfoReturnable<Boolean> cir) {
        if (!Features.lockSlot.allowsDrop((LocalPlayer) (Object) this)) {
            cir.setReturnValue(false);
        }
    }
    //?}
}
