package dev.phasecore.mixin;

import dev.phasecore.Features;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.function.Consumer;

/** Lets the Screenshots module and the Island know when the file is written. */
@Mixin(ScreenshotRecorder.class)
public abstract class ScreenshotRecorderMixin {
    @ModifyVariable(method = "saveScreenshotInner", at = @At("HEAD"), argsOnly = true)
    private static Consumer<Text> phasecore$watch(Consumer<Text> receiver) {
        if (Features.on(Features.screenshots)) {
            return Features.screenshots.watch(receiver);
        }
        // without the module the chat line stays, and the Island still tells about the shot
        return Features.on(Features.island) ? Features.island.watch(receiver) : receiver;
    }
}
