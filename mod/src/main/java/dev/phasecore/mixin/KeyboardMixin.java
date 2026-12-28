package dev.phasecore.mixin;

import dev.phasecore.PhaseCoreClient;
import dev.phasecore.compat.GameCompat;
import dev.phasecore.compat.Keys;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
//? if >=1.21.11
/*import net.minecraft.client.input.KeyEvent;*/
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Module toggle hotkeys from the ClickGUI; in game only, never while a screen is open. */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardMixin {
    //? if >=1.21.11 {
    /*@Inject(method = "keyPress", at = @At("HEAD"))
    private void phasecore$moduleKeys(long window, int action, KeyEvent event, CallbackInfo ci) {
        int key = Keys.fromGame(event.key());
    *///?} else {
    @Inject(method = "keyPress", at = @At("HEAD"))
    private void phasecore$moduleKeys(long window, int key, int scancode, int action, int modifiers, CallbackInfo ci) {
    //?}
        Minecraft client = Minecraft.getInstance();
        if (action != GLFW.GLFW_PRESS || window != GameCompat.window(client.getWindow()) || client.screen != null
                || client.player == null || PhaseCoreClient.get() == null) {
            return;
        }
        PhaseCoreClient.get().onModuleKey(key);
    }
}
