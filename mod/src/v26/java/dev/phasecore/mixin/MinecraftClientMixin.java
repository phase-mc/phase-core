package dev.phasecore.mixin;

import dev.phasecore.ui.screen.ScreenReplacer;
//? if >=26.2 {
import net.minecraft.client.gui.Gui;
//?} else
/*import net.minecraft.client.Minecraft;*/
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

//? if >=26.2 {
@Mixin(Gui.class)
//?} else
/*@Mixin(Minecraft.class)*/
public abstract class MinecraftClientMixin {
    @ModifyVariable(method = "setScreen", at = @At("HEAD"), argsOnly = true)
    private Screen phasecore$replaceScreen(Screen screen) {
        return ScreenReplacer.replace(screen);
    }
}
