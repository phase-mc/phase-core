package dev.phasecore.mixin;

import dev.phasecore.ui.ContainerTooltip;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The frame of a tooltip with a container preview is drawn in Regolith; every other tooltip keeps the game's. */
@Mixin(TooltipRenderUtil.class)
public abstract class TooltipBackgroundRendererMixin {
    @Inject(method = "extractTooltipBackground", at = @At("HEAD"), cancellable = true, require = 0)
    private static void phasecore$previewFrame(GuiGraphicsExtractor context, int x, int y, int width, int height, Identifier style,
                                               CallbackInfo ci) {
        if (ContainerTooltip.frame(context, x, y, width, height, 0)) {
            ci.cancel();
        }
    }
}
