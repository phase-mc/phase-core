package dev.phasecore.mixin;

import dev.phasecore.Features;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.BossBarHud;
import net.minecraft.entity.boss.BossBar;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Boss bars on glass; the name above the bar stays the server's own. */
@Mixin(BossBarHud.class)
public abstract class BossBarHudMixin {
    @Shadow
    @Final
    private MinecraftClient client;

    @Inject(method = "renderBossBar(Lnet/minecraft/client/gui/DrawContext;IILnet/minecraft/entity/boss/BossBar;)V",
            at = @At("HEAD"), cancellable = true)
    private void phasecore$glass(DrawContext context, int x, int y, BossBar bar, CallbackInfo ci) {
        if (Features.glass.bossBarOn()) {
            Features.glass.bossBar(context, client, x, y, bar);
            ci.cancel();
        }
    }
}
