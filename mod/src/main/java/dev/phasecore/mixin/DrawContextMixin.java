package dev.phasecore.mixin;

import dev.phasecore.ui.ContainerTooltip;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.tooltip.TooltipComponent;
import net.minecraft.client.gui.tooltip.TooltipPositioner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Marks the tooltips that hold a container preview, so only their frame is drawn in Regolith. */
@Mixin(DrawContext.class)
public abstract class DrawContextMixin {
    private static final String DRAW_TOOLTIP = "drawTooltip(Lnet/minecraft/client/font/TextRenderer;Ljava/util/List;"
            + "IILnet/minecraft/client/gui/tooltip/TooltipPositioner;)V";

    @Inject(method = DRAW_TOOLTIP, at = @At("HEAD"), require = 0)
    private void phasecore$tooltipStart(TextRenderer textRenderer, List<TooltipComponent> components, int x, int y,
                                        TooltipPositioner positioner, CallbackInfo ci) {
        ContainerTooltip.begin(components);
    }

    @Inject(method = DRAW_TOOLTIP, at = @At("RETURN"), require = 0)
    private void phasecore$tooltipEnd(TextRenderer textRenderer, List<TooltipComponent> components, int x, int y,
                                      TooltipPositioner positioner, CallbackInfo ci) {
        ContainerTooltip.end();
    }
}
