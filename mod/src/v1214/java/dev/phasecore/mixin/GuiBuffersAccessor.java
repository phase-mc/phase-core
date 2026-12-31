package dev.phasecore.mixin;

//? if <1.21.6 {
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The buffers the GUI is drawn through; the game keeps them to itself in these versions. */
@Mixin(GuiGraphics.class)
public interface GuiBuffersAccessor {
    @Accessor("bufferSource")
    MultiBufferSource.BufferSource phasecore$bufferSource();
}
//?}
