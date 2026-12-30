package dev.phasecore.mixin;

import dev.phasecore.Features;
import dev.phasecore.PhaseCoreClient;
import dev.phasecore.compat.GameCompat;
import dev.phasecore.compat.Keys;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
//? if >=1.21.11 {
/*import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
*///?}
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Module toggle hotkeys from the ClickGUI, in game only; with a screen open, the keys of the search and of clips. */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardMixin {
    //? if >=1.21.11 {
    /*@Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void phasecore$moduleKeys(long window, int action, KeyEvent event, CallbackInfo ci) {
        int key = Keys.fromGame(event.key());
        int modifiers = Keys.modifiersFromGame(event.modifiers());
    *///?} else {
    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void phasecore$moduleKeys(long window, int key, int scancode, int action, int modifiers, CallbackInfo ci) {
    //?}
        Minecraft client = Minecraft.getInstance();
        if (window != GameCompat.window(client.getWindow())) {
            return;
        }
        Screen screen = client.screen ;
        if (action == GLFW.GLFW_PRESS && screen != null && Features.clips != null) {
            // the screen gets the key too, or it could not be chosen for anything in the controls
            Features.clips.screenKey(key);
        }
        if (action != 0 && screen != null && Features.search != null) {
            //? if >=1.21.11 {
            /*if (Features.search.key(screen, key, modifiers, action != GLFW.GLFW_PRESS, field -> field.keyPressed(event))) {
            *///?} else {
            if (Features.search.key(screen, key, modifiers, action != GLFW.GLFW_PRESS,
                    field -> field.keyPressed(key, scancode, modifiers))) {
            //?}
                ci.cancel();
            }
            return;
        }
        if (action != GLFW.GLFW_PRESS || client.screen != null || client.player == null || PhaseCoreClient.get() == null) {
            return;
        }
        PhaseCoreClient.get().onModuleKey(key);
    }

    /** While the cursor is in the search field, typed characters go there and nowhere else. */
    @Inject(method = "charTyped", at = @At("HEAD"), cancellable = true)
    //? if >=1.21.11 {
    /*private void phasecore$searchText(long window, CharacterEvent event, CallbackInfo ci) {
    *///?} else {
    private void phasecore$searchText(long window, int codePoint, int modifiers, CallbackInfo ci) {
    //?}
        Minecraft client = Minecraft.getInstance();
        Screen screen = client.screen ;
        if (window != GameCompat.window(client.getWindow()) || screen == null || Features.search == null) {
            return;
        }
        EditBox field = Features.search.typing(screen);
        if (field == null) {
            return;
        }
        //? if >=1.21.11 {
        /*field.charTyped(event);
        *///?} else {
        for (char c : Character.toChars(codePoint)) {
            field.charTyped(c, modifiers);
        }
        //?}
        ci.cancel();
    }
}
