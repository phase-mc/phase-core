package dev.phasecore.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.phasecore.compat.GuiShapes;
import dev.phasecore.ui.ContainerTooltip;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Marks the tooltips that hold a container preview, so only their frame is drawn in Regolith, and keeps shapes in their clip area. */
@Mixin(GuiGraphics.class)
public abstract class DrawContextMixin {
    private static final String DRAW_TOOLTIP = "tooltip(Lnet/minecraft/client/gui/Font;Ljava/util/List;"
            + "IILnet/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipPositioner;Lnet/minecraft/resources/Identifier;"
            //? if >=26.4 {
            /*+ "I)V";
            *///?} else if >=26.3 {
            /*+ "Z)V";
            *///?} else {
            + ")V";
            //?}

    @Inject(method = DRAW_TOOLTIP, at = @At("HEAD"), require = 0)
    private void phasecore$tooltipStart(CallbackInfo ci, @Local(argsOnly = true) List<ClientTooltipComponent> components) {
        ContainerTooltip.begin(components);
    }

    @Inject(method = DRAW_TOOLTIP, at = @At("RETURN"), require = 0)
    private void phasecore$tooltipEnd(CallbackInfo ci) {
        ContainerTooltip.end();
    }

    /** Phase shapes are collected in runs, and a run has one clip area. */
    @Inject(method = {"enableScissor", "disableScissor"}, at = @At("HEAD"))
    private void phasecore$clipChanges(CallbackInfo ci) {
        GuiShapes.send();
    }
}
