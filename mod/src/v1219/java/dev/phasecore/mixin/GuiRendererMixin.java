package dev.phasecore.mixin;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import dev.phasecore.compat.GuiShapes;
import net.minecraft.client.gui.render.GuiRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The last Phase shapes of a frame go out when the game starts drawing what it has collected. */
@Mixin(GuiRenderer.class)
public abstract class GuiRendererMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void phasecore$lastShapes(GpuBufferSlice fog, CallbackInfo ci) {
        GuiShapes.send();
    }
}
