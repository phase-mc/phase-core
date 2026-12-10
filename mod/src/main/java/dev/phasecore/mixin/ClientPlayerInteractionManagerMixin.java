package dev.phasecore.mixin;

import dev.phasecore.Features;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.screen.slot.SlotActionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Clicks that would take an item out of a locked slot are not made at all, so the server never hears of them. */
@Mixin(ClientPlayerInteractionManager.class)
public abstract class ClientPlayerInteractionManagerMixin {
    @Inject(method = "clickSlot", at = @At("HEAD"), cancellable = true)
    private void phasecore$keepLocked(int syncId, int slotId, int button, SlotActionType action, PlayerEntity player, CallbackInfo ci) {
        if (syncId == player.currentScreenHandler.syncId
                && !Features.lockSlot.allowsClick(player, player.currentScreenHandler, slotId, button, action)) {
            ci.cancel();
        }
    }
}
