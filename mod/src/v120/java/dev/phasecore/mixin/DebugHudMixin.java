package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.phasecore.module.impl.StreamerModule;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/** Streamer mode: the debug screen does not give the place away. */
@Mixin(DebugScreenOverlay.class)
public abstract class DebugHudMixin {
    @ModifyReturnValue(method = {"getGameInformation", "getSystemInformation"}, at = @At("RETURN"))
    private List<String> phasecore$places(List<String> lines) {
        return StreamerModule.debug(lines);
    }
}
