package dev.phasecore.mixin;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Where the window of a container stands, for the search field beside it. */
@Mixin(AbstractContainerScreen.class)
public interface ContainerBoundsAccessor {
    @Accessor("leftPos")
    int phasecore$left();

    @Accessor("topPos")
    int phasecore$top();

    @Accessor("imageWidth")
    int phasecore$width();

    @Accessor("imageHeight")
    int phasecore$height();
}
