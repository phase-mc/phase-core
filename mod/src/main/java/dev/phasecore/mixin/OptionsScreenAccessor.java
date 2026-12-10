package dev.phasecore.mixin;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.option.OptionsScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The screen the vanilla options return to, so the Phase settings go back to the same place. */
@Mixin(OptionsScreen.class)
public interface OptionsScreenAccessor {
    @Accessor("parent")
    Screen phasecore$parent();
}
