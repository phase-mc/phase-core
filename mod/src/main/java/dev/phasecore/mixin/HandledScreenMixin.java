package dev.phasecore.mixin;

import dev.phasecore.Features;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.screen.slot.Slot;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Locked slots in containers: the mark, and the key that locks the slot under the cursor. */
@Mixin(HandledScreen.class)
public abstract class HandledScreenMixin {
    @Shadow
    @Nullable
    protected Slot focusedSlot;

    @Inject(method = "drawSlot", at = @At("TAIL"))
    private void phasecore$mark(DrawContext context, Slot slot, CallbackInfo ci) {
        Features.lockSlot.slot(context, MinecraftClient.getInstance(), slot);
    }

    /** After the screen's own widgets: typing in a search field must not lock anything. */
    @Inject(method = "keyPressed", cancellable = true, at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/option/KeyBinding;matchesKey(II)Z"))
    private void phasecore$lock(int keyCode, int scanCode, int modifiers, CallbackInfoReturnable<Boolean> cir) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player != null && Features.lockSlot.key().matchesKey(keyCode, scanCode)
                && Features.lockSlot.toggle(client.player, focusedSlot)) {
            cir.setReturnValue(true);
        }
    }
}
