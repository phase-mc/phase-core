package dev.phasecore.mixin;

import dev.phasecore.Features;
import dev.phasecore.compat.GuiPose;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Locked slots in containers: the mark. */
@Mixin(SlotWidget.class)
public abstract class SlotMarkMixin {
    @Shadow
    @Final
    private Slot slot;

    @Inject(method = "extractWidgetRenderState", at = @At("RETURN"))
    private void phasecore$mark(GuiGraphicsExtractor context, CallbackInfo ci) {
        if (!slot.isActive()) {
            return;
        }
        // the mark counts from the corner of the container, the widget from the corner of the screen
        AbstractWidget widget = (AbstractWidget) (Object) this;
        GuiPose.push(context);
        GuiPose.translate(context, widget.getX() + 1 - slot.x, widget.getY() + 1 - slot.y);
        Features.lockSlot.slot(context, Minecraft.getInstance(), slot);
        GuiPose.pop(context);
    }
}
