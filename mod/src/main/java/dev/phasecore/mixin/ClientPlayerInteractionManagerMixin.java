package dev.phasecore.mixin;

import dev.phasecore.Features;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Clicks that would take an item out of a locked slot are not made at all, so the server never hears of them. */
@Mixin(MultiPlayerGameMode.class)
public abstract class ClientPlayerInteractionManagerMixin {
    //? if >=26.1 {
    /*@Inject(method = "handleContainerInput", at = @At("HEAD"), cancellable = true)
    *///?} else {
    @Inject(method = "handleInventoryMouseClick", at = @At("HEAD"), cancellable = true)
    //?}
    private void phasecore$keepLocked(int syncId, int slotId, int button, ClickType action, Player player, CallbackInfo ci) {
        if (syncId == player.containerMenu.containerId
                && !Features.lockSlot.allowsClick(player, player.containerMenu, slotId, button, action)) {
            ci.cancel();
        }
    }
}
