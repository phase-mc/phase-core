package dev.phasecore.mixin;

import dev.phasecore.compat.GuiShapes;
import dev.phasecore.ui.ContainerTooltip;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Marks the tooltips that hold a container preview, so only their frame is drawn in Regolith, and keeps shapes in their clip area. */
@Mixin(GuiGraphicsExtractor.class)
public abstract class DrawContextMixin {
    private static final String DRAW_TOOLTIP = "tooltip(Lnet/minecraft/client/gui/Font;Ljava/util/List;"
            + "IILnet/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipPositioner;Lnet/minecraft/resources/Identifier;I)V";

    @Inject(method = DRAW_TOOLTIP, at = @At("HEAD"), require = 0)
    private void phasecore$tooltipStart(Font textRenderer, List<ClientTooltipComponent> components, int x, int y,
                                        ClientTooltipPositioner positioner, Identifier style, int gap, CallbackInfo ci) {
        ContainerTooltip.begin(components);
    }

    @Inject(method = DRAW_TOOLTIP, at = @At("RETURN"), require = 0)
    private void phasecore$tooltipEnd(Font textRenderer, List<ClientTooltipComponent> components, int x, int y,
                                      ClientTooltipPositioner positioner, Identifier style, int gap, CallbackInfo ci) {
        ContainerTooltip.end();
    }

    /** Phase shapes are collected in runs, and a run has one clip area. */
    @Inject(method = {"enableScissor", "disableScissor"}, at = @At("HEAD"))
    private void phasecore$clipChanges(CallbackInfo ci) {
        GuiShapes.send();
    }
}
