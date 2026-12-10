package dev.phasecore.mixin;

import dev.phasecore.Features;
import dev.phasecore.ui.screen.ScreenReplacer;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.util.Window;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MinecraftClient.class)
public abstract class MinecraftClientMixin {
    @Shadow
    @Final
    private Window window;

    @Shadow
    public abstract boolean isWindowFocused();

    @ModifyVariable(method = "setScreen", at = @At("HEAD"), argsOnly = true)
    private Screen phasecore$replaceScreen(Screen screen) {
        return ScreenReplacer.replace(screen);
    }

    /** "Quiet background": lower frame cap while the window is minimised or not focused. */
    @Inject(method = "getFramerateLimit", at = @At("RETURN"), cancellable = true)
    private void phasecore$quietBackground(CallbackInfoReturnable<Integer> cir) {
        if (!Features.on(Features.quiet)) {
            return;
        }
        int limit = cir.getReturnValueI();
        if (GLFW.glfwGetWindowAttrib(window.getHandle(), GLFW.GLFW_ICONIFIED) == GLFW.GLFW_TRUE) {
            cir.setReturnValue(Math.min(limit, 5));
        } else if (!isWindowFocused()) {
            cir.setReturnValue(Math.min(limit, Math.round(Features.quiet.unfocused.value())));
        }
    }
}
