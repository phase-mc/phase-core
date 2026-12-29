package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.platform.FramerateLimitTracker;
import dev.phasecore.Features;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** "Quiet background": lower frame cap while the window is minimised or not focused. */
@Mixin(FramerateLimitTracker.class)
public abstract class FramerateLimitMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @ModifyReturnValue(method = "getFramerateLimit", at = @At("RETURN"))
    private int phasecore$quietBackground(int limit) {
        // also asked while the client is still being built
        if (!Features.on(Features.quiet) || minecraft.getWindow() == null) {
            return limit;
        }
        if (minecraft.getWindow().isIconified()) {
            return Math.min(limit, 5);
        }
        return minecraft.isWindowActive() ? limit : Math.min(limit, Math.round(Features.quiet.unfocused.value()));
    }
}
