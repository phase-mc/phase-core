package dev.phasecore.mixin;

import com.mojang.blaze3d.platform.Window;
import dev.phasecore.Features;
import dev.phasecore.ui.screen.ScreenReplacer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
public abstract class MinecraftClientMixin {
    //? if <1.21.4 {
    @Shadow
    @Final
    private Window window;

    @Shadow
    public abstract boolean isWindowActive();
    //?}

    @ModifyVariable(method = "setScreen", at = @At("HEAD"), argsOnly = true)
    private Screen phasecore$replaceScreen(Screen screen) {
        return ScreenReplacer.replace(screen);
    }

    //? if <1.21.4 {
    /** "Quiet background": lower frame cap while the window is minimised or not focused. */
    @Inject(method = "getFramerateLimit", at = @At("RETURN"), cancellable = true)
    private void phasecore$quietBackground(CallbackInfoReturnable<Integer> cir) {
        if (!Features.on(Features.quiet)) {
            return;
        }
        int limit = cir.getReturnValueI();
        if (GLFW.glfwGetWindowAttrib(window.getWindow(), GLFW.GLFW_ICONIFIED) == GLFW.GLFW_TRUE) {
            cir.setReturnValue(Math.min(limit, 5));
        } else if (!isWindowActive()) {
            cir.setReturnValue(Math.min(limit, Math.round(Features.quiet.unfocused.value())));
        }
    }
    //?}
}
