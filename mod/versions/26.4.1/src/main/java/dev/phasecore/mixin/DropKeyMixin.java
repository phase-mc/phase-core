package dev.phasecore.mixin;

import dev.phasecore.Features;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The drop key does not throw an item out of a locked slot. */
@Mixin(MultiPlayerGameMode.class)
public abstract class DropKeyMixin {
    @Inject(method = "dropItem", at = @At("HEAD"), cancellable = true)
    private void phasecore$keepLocked(LocalPlayer player, boolean entireStack, CallbackInfo ci) {
        if (!Features.lockSlot.allowsDrop(player)) {
            ci.cancel();
        }
    }
}
