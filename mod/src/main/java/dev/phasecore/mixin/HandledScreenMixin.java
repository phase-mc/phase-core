package dev.phasecore.mixin;

//? if <26.1 {
import dev.phasecore.Features;
import dev.phasecore.compat.Keys;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import org.jetbrains.annotations.Nullable;
//? if >=1.21.11
/*import net.minecraft.client.input.KeyEvent;*/
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Slots of containers: the marks of the search and of locked slots, and the key that locks the slot under the cursor. */
@Mixin(AbstractContainerScreen.class)
public abstract class HandledScreenMixin {
    @Shadow
    @Nullable
    protected Slot hoveredSlot;

    @Inject(method = "renderSlot", at = @At("TAIL"))
    //? if >=1.21.11 {
    /*private void phasecore$mark(GuiGraphics context, Slot slot, int mouseX, int mouseY, CallbackInfo ci) {
    *///?} else {
    private void phasecore$mark(GuiGraphics context, Slot slot, CallbackInfo ci) {
    //?}
        Features.search.slot(context, Minecraft.getInstance(), slot);
        Features.lockSlot.slot(context, Minecraft.getInstance(), slot);
    }

    /** After the screen's own widgets: typing in a search field must not lock anything. */
    //? if >=1.21.11 {
    /*@Inject(method = "keyPressed", cancellable = true, at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/KeyMapping;matches(Lnet/minecraft/client/input/KeyEvent;)Z"))
    private void phasecore$lock(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
        int keyCode = event.key();
        int scanCode = event.scancode();
    *///?} else {
    @Inject(method = "keyPressed", cancellable = true, at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/KeyMapping;matches(II)Z"))
    private void phasecore$lock(int keyCode, int scanCode, int modifiers, CallbackInfoReturnable<Boolean> cir) {
    //?}
        Minecraft client = Minecraft.getInstance();
        if (client.player != null && Keys.matches(Features.lockSlot.key(), keyCode, scanCode)
                && Features.lockSlot.toggle(client.player, hoveredSlot)) {
            cir.setReturnValue(true);
        }
    }
}
//?}
