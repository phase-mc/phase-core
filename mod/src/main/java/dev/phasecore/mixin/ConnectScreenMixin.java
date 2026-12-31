package dev.phasecore.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.phasecore.policy.ServerGuard;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The address the client really opens, also after a server transfer that keeps the old server entry. */
@Mixin(ConnectScreen.class)
public abstract class ConnectScreenMixin {
    @Inject(method = "startConnecting", at = @At("HEAD"))
    private static void phasecore$address(CallbackInfo ci, @Local(argsOnly = true) ServerAddress address) {
        ServerGuard.connecting(address.getHost());
    }
}
