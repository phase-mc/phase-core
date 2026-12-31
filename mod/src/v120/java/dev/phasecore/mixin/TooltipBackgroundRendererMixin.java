package dev.phasecore.mixin;

import dev.phasecore.ui.ContainerTooltip;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil;
//? if >=1.21.4
/*import net.minecraft.resources.ResourceLocation;*/
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The frame of a tooltip with a container preview is drawn in Regolith; every other tooltip keeps the game's. */
@Mixin(TooltipRenderUtil.class)
public abstract class TooltipBackgroundRendererMixin {
    @Inject(method = "renderTooltipBackground", at = @At("HEAD"), cancellable = true, require = 0)
    private static void phasecore$previewFrame(GuiGraphics context, int x, int y, int width, int height, int z,
                                               /*? if >=1.21.4 {*//*ResourceLocation style, *//*?}*/CallbackInfo ci) {
        if (ContainerTooltip.frame(context, x, y, width, height, z)) {
            ci.cancel();
        }
    }
}
