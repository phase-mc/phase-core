package dev.phasecore.mixin;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The screen the vanilla options return to, so the Phase settings go back to the same place. */
@Mixin(OptionsScreen.class)
public interface OptionsScreenAccessor {
    @Accessor("lastScreen")
    Screen phasecore$parent();
}
