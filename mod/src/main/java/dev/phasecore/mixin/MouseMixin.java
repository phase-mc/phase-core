package dev.phasecore.mixin;

import dev.phasecore.Features;
import dev.phasecore.PhaseCoreClient;
import dev.phasecore.compat.GameCompat;
import dev.phasecore.compat.Keys;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
//? if >=1.21.11
/*import net.minecraft.client.input.MouseButtonInfo;*/
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public abstract class MouseMixin {
    /** Counts clicks for CPS (only in game, not in menus). */
    //? if >=1.21.11 {
    /*@Inject(method = "onButton", at = @At("HEAD"))
    private void phasecore$clicks(long window, MouseButtonInfo info, int action, CallbackInfo ci) {
        int button = Keys.buttonFromGame(info.button());
    *///?} else {
    @Inject(method = "onPress", at = @At("HEAD"))
    private void phasecore$clicks(long window, int button, int action, int mods, CallbackInfo ci) {
    //?}
        Minecraft client = Minecraft.getInstance();
        if (action != GLFW.GLFW_PRESS || window != GameCompat.window(client.getWindow()) || client.screen != null
                || client.player == null || PhaseCoreClient.get() == null) {
            return;
        }
        if (Features.friends != null) {
            // the game's own use of the button (picking a block) stays; on a player it picks nothing anyway
            Features.friends.click(client, button);
        }
        long now = System.currentTimeMillis();
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            PhaseCoreClient.get().hud().leftClicks().click(now);
        } else if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            PhaseCoreClient.get().hud().rightClicks().click(now);
        }
    }

    /** While zooming, the wheel changes the zoom instead of the hotbar slot. */
    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void phasecore$zoomScroll(long window, double horizontal, double vertical, CallbackInfo ci) {
        Minecraft client = Minecraft.getInstance();
        if (window == GameCompat.window(client.getWindow()) && client.screen == null && Features.zoom != null
                && Features.zoom.onScroll(vertical)) {
            ci.cancel();
        }
    }
}
