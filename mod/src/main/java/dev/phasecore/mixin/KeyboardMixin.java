package dev.phasecore.mixin;

import dev.phasecore.PhaseCoreClient;
import net.minecraft.client.Keyboard;
import net.minecraft.client.MinecraftClient;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Module toggle hotkeys from the ClickGUI; in game only, never while a screen is open. */
@Mixin(Keyboard.class)
public abstract class KeyboardMixin {
    @Inject(method = "onKey", at = @At("HEAD"))
    private void phasecore$moduleKeys(long window, int key, int scancode, int action, int modifiers, CallbackInfo ci) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (action != GLFW.GLFW_PRESS || window != client.getWindow().getHandle() || client.currentScreen != null
                || client.player == null || PhaseCoreClient.get() == null) {
            return;
        }
        PhaseCoreClient.get().onModuleKey(key);
    }
}
