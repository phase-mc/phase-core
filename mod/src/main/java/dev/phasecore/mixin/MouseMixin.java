package dev.phasecore.mixin;

import dev.phasecore.Features;
import dev.phasecore.PhaseCoreClient;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.Mouse;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Mouse.class)
public abstract class MouseMixin {
    /** Counts clicks for CPS (only in game, not in menus). */
    @Inject(method = "onMouseButton", at = @At("HEAD"))
    private void phasecore$clicks(long window, int button, int action, int mods, CallbackInfo ci) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (action != GLFW.GLFW_PRESS || window != client.getWindow().getHandle() || client.currentScreen != null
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
    @Inject(method = "onMouseScroll", at = @At("HEAD"), cancellable = true)
    private void phasecore$zoomScroll(long window, double horizontal, double vertical, CallbackInfo ci) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (window == client.getWindow().getHandle() && client.currentScreen == null && Features.zoom != null
                && Features.zoom.onScroll(vertical)) {
            ci.cancel();
        }
    }
}
