package dev.phasecore.mixin;

import dev.phasecore.ui.ContainerTooltip;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.tooltip.TooltipBackgroundRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The frame of a tooltip with a container preview is drawn in Regolith; every other tooltip keeps the game's. */
@Mixin(TooltipBackgroundRenderer.class)
public abstract class TooltipBackgroundRendererMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true, require = 0)
    private static void phasecore$previewFrame(DrawContext context, int x, int y, int width, int height, int z,
                                               CallbackInfo ci) {
        if (ContainerTooltip.frame(context, x, y, width, height, z)) {
            ci.cancel();
        }
    }
}
