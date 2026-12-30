package dev.phasecore.mixin;

import dev.phasecore.Features;
import dev.phasecore.compat.Keys;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
//? if >=26.4 {
/*import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.gui.components.inventory.SlotWidget;
*///?}

/** Locked slots in containers: the key that locks the slot under the cursor. The mark is in SlotMarkMixin. */
@Mixin(AbstractContainerScreen.class)
public abstract class ContainerKeyMixin {
    @Shadow
    //? if >=26.4 {
    /*protected abstract SlotWidget getHoveredSlot();
    *///?} else {
    protected Slot hoveredSlot;
    //?}

    /** After the screen's own widgets: typing in a search field must not lock anything. */
    @Inject(method = "keyPressed", cancellable = true, at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/KeyMapping;matches(Lnet/minecraft/client/input/KeyEvent;)Z"))
    //? if >=26.4 {
    /*private void phasecore$lock(KeyEvent event, CallbackInfoReturnable<Boolean> cir, @Local boolean used) {
        if (used) {
            return;
        }
        SlotWidget hovered = getHoveredSlot();
        Slot hoveredSlot = hovered == null ? null : hovered.slot();
    *///?} else {
    private void phasecore$lock(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
    //?}
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || !Keys.matches(Features.lockSlot.key(), Keys.fromGame(event.key()), Keys.place(event))) {
            return;
        }
        if (Features.lockSlot.toggle(client.player, hoveredSlot)) {
            cir.setReturnValue(true);
        }
    }
}
