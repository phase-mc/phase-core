package dev.phasecore.mixin;

import dev.phasecore.policy.ServerGuard;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.multiplayer.ConnectScreen;
import net.minecraft.client.network.CookieStorage;
import net.minecraft.client.network.ServerAddress;
import net.minecraft.client.network.ServerInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The address the client really opens, also after a server transfer that keeps the old server entry. */
@Mixin(ConnectScreen.class)
public abstract class ConnectScreenMixin {
    @Inject(method = "connect(Lnet/minecraft/client/gui/screen/Screen;Lnet/minecraft/client/MinecraftClient;"
            + "Lnet/minecraft/client/network/ServerAddress;Lnet/minecraft/client/network/ServerInfo;Z"
            + "Lnet/minecraft/client/network/CookieStorage;)V", at = @At("HEAD"))
    private static void phasecore$address(Screen parent, MinecraftClient client, ServerAddress address, ServerInfo info,
                                          boolean quickPlay, CookieStorage cookies, CallbackInfo ci) {
        ServerGuard.connecting(address.getAddress());
    }
}
