package dev.phasecore.mixin;

import dev.phasecore.module.impl.StreamerModule;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.List;

/** Streamer mode: the debug screen does not give the place away. */
@Mixin(DebugScreenOverlay.class)
public abstract class DebugHudMixin {
    @ModifyVariable(method = "renderLines", at = @At("HEAD"), argsOnly = true)
    private List<String> phasecore$places(List<String> lines) {
        return StreamerModule.debug(lines);
    }
}
