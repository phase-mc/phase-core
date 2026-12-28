package dev.phasecore.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.phasecore.Features;
import dev.phasecore.compat.Keys;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Locked slots in containers: the key that locks the slot under the cursor. The mark is in SlotMarkMixin. */
@Mixin(AbstractContainerScreen.class)
public abstract class ContainerKeyMixin {
    @Shadow
    protected abstract SlotWidget getHoveredSlot();

    /** After the screen's own widgets: typing in a search field must not lock anything. */
    @Inject(method = "keyPressed", cancellable = true, at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/KeyMapping;matches(Lnet/minecraft/client/input/KeyEvent;)Z"))
    private void phasecore$lock(KeyEvent event, CallbackInfoReturnable<Boolean> cir, @Local boolean used) {
        Minecraft client = Minecraft.getInstance();
        if (used || client.player == null || !Keys.matches(Features.lockSlot.key(), Keys.fromGame(event.key()), event.keycode())) {
            return;
        }
        SlotWidget hovered = getHoveredSlot();
        if (Features.lockSlot.toggle(client.player, hovered == null ? null : hovered.slot())) {
            cir.setReturnValue(true);
        }
    }
}
