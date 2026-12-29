package dev.phasecore.mixin;

import dev.phasecore.Features;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
//? if >=26.4 {
/*import dev.phasecore.compat.GuiPose;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
*///?} else {
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
//?}

/** Slots of containers: the marks of the search and of locked slots. */
//? if >=26.4 {
/*@Mixin(SlotWidget.class)
public abstract class SlotMarkMixin {
    @Shadow
    @Final
    private Slot slot;

    @Inject(method = "extractWidgetRenderState", at = @At("RETURN"))
    private void phasecore$mark(GuiGraphics context, CallbackInfo ci) {
        if (!slot.isActive()) {
            return;
        }
        // the mark counts from the corner of the container, the widget from the corner of the screen
        AbstractWidget widget = (AbstractWidget) (Object) this;
        GuiPose.push(context);
        GuiPose.translate(context, widget.getX() + 1 - slot.x, widget.getY() + 1 - slot.y);
        Features.search.slot(context, Minecraft.getInstance(), slot);
        Features.lockSlot.slot(context, Minecraft.getInstance(), slot);
        GuiPose.pop(context);
    }
}
*///?} else {
@Mixin(AbstractContainerScreen.class)
public abstract class SlotMarkMixin {
    @Inject(method = "extractSlot", at = @At("TAIL"))
    private void phasecore$mark(GuiGraphics context, Slot slot, int mouseX, int mouseY, CallbackInfo ci) {
        Features.search.slot(context, Minecraft.getInstance(), slot);
        Features.lockSlot.slot(context, Minecraft.getInstance(), slot);
    }
}
//?}
