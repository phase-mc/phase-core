package dev.phasecore.mixin;

import dev.phasecore.Features;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.function.Consumer;

/** Lets the Screenshots module and the Island know when the file is written. */
@Mixin(Screenshot.class)
public abstract class ScreenshotRecorderMixin {
    //? if >=1.21.6 {
    /*@ModifyVariable(method = "grab(Ljava/io/File;Ljava/lang/String;Lcom/mojang/blaze3d/pipeline/RenderTarget;ILjava/util/function/Consumer;)V",
            at = @At("HEAD"), argsOnly = true)
    *///?} else if >=1.21.5 {
    /*@ModifyVariable(method = "grab(Ljava/io/File;Ljava/lang/String;Lcom/mojang/blaze3d/pipeline/RenderTarget;Ljava/util/function/Consumer;)V",
            at = @At("HEAD"), argsOnly = true)
    *///?} else {
    @ModifyVariable(method = "_grab", at = @At("HEAD"), argsOnly = true)
    //?}
    private static Consumer<Component> phasecore$watch(Consumer<Component> receiver) {
        if (Features.on(Features.screenshots)) {
            return Features.screenshots.watch(receiver);
        }
        // without the module the chat line stays, and the Island still tells about the shot
        return Features.on(Features.island) ? Features.island.watch(receiver) : receiver;
    }
}
