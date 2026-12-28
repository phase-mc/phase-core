package dev.phasecore.mixin;

import dev.phasecore.Features;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.BossHealthOverlay;
import net.minecraft.world.BossEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Boss bars on glass; the name above the bar stays the server's own. */
@Mixin(BossHealthOverlay.class)
public abstract class BossBarHudMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    //? if >=26.1 {
    /*@Inject(method = "extractBar(Lnet/minecraft/client/gui/GuiGraphics;IILnet/minecraft/world/BossEvent;)V",
    *///?} else {
    @Inject(method = "drawBar(Lnet/minecraft/client/gui/GuiGraphics;IILnet/minecraft/world/BossEvent;)V",
    //?}
            at = @At("HEAD"), cancellable = true)
    private void phasecore$glass(GuiGraphics context, int x, int y, BossEvent bar, CallbackInfo ci) {
        if (Features.glass.bossBarOn()) {
            Features.glass.bossBar(context, minecraft, x, y, bar);
            ci.cancel();
        }
    }
}
