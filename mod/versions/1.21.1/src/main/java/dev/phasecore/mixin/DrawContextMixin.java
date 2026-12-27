package dev.phasecore.mixin;

import dev.phasecore.ui.ContainerTooltip;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Marks the tooltips that hold a container preview, so only their frame is drawn in Regolith. */
@Mixin(GuiGraphics.class)
public abstract class DrawContextMixin {
    private static final String DRAW_TOOLTIP = "renderTooltipInternal(Lnet/minecraft/client/gui/Font;Ljava/util/List;"
            + "IILnet/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipPositioner;)V";

    @Inject(method = DRAW_TOOLTIP, at = @At("HEAD"), require = 0)
    private void phasecore$tooltipStart(Font textRenderer, List<ClientTooltipComponent> components, int x, int y,
                                        ClientTooltipPositioner positioner, CallbackInfo ci) {
        ContainerTooltip.begin(components);
    }

    @Inject(method = DRAW_TOOLTIP, at = @At("RETURN"), require = 0)
    private void phasecore$tooltipEnd(Font textRenderer, List<ClientTooltipComponent> components, int x, int y,
                                      ClientTooltipPositioner positioner, CallbackInfo ci) {
        ContainerTooltip.end();
    }
}
