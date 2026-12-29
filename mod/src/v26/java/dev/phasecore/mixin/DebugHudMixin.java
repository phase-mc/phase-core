package dev.phasecore.mixin;

import dev.phasecore.module.impl.StreamerModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
//? if >=26.4 {
/*import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.gui.components.debug.DebugGroupContents;
import net.minecraft.network.chat.Component;
*///?} else {
import net.minecraft.client.gui.components.DebugScreenOverlay;

import java.util.List;
//?}

/** Streamer mode: the debug screen does not give the place away. Since 26.4 it shows names with values instead of lines. */
//? if >=26.4 {
/*@Mixin(DebugGroupContents.class)
public abstract class DebugHudMixin {
    @ModifyVariable(method = "addFact", at = @At("HEAD"), argsOnly = true)
    private Component phasecore$places(Component value, @Local(argsOnly = true) String name) {
        return StreamerModule.fact(name, value);
    }
}
*///?} else {
@Mixin(DebugScreenOverlay.class)
public abstract class DebugHudMixin {
    @ModifyVariable(method = "extractLines", at = @At("HEAD"), argsOnly = true)
    private List<String> phasecore$places(List<String> lines) {
        return StreamerModule.debug(lines);
    }
}
//?}
