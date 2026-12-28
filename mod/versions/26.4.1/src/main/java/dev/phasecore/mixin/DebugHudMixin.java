package dev.phasecore.mixin;

import dev.phasecore.module.impl.StreamerModule;
import net.minecraft.client.gui.components.debug.DebugGroupContents;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import com.llamalad7.mixinextras.sugar.Local;

/** Streamer mode: the debug screen does not give the place away. It shows names with values here instead of lines. */
@Mixin(DebugGroupContents.class)
public abstract class DebugHudMixin {
    @ModifyVariable(method = "addFact", at = @At("HEAD"), argsOnly = true)
    private Component phasecore$places(Component value, @Local(argsOnly = true) String name) {
        return StreamerModule.fact(name, value);
    }
}
