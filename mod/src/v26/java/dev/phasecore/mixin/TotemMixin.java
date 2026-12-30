package dev.phasecore.mixin;

import dev.phasecore.Features;
//? if >=26.3 {
/*import net.minecraft.client.player.LocalPlayer;
*///?} else {
import net.minecraft.client.renderer.GameRenderer;
//?}
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Clean view: the totem does its work without covering the screen. */
//? if >=26.3 {
/*@Mixin(LocalPlayer.class)
*///?} else {
@Mixin(GameRenderer.class)
//?}
public abstract class TotemMixin {
    @Inject(method = "displayItemActivation", at = @At("HEAD"), cancellable = true)
    private void phasecore$noTotem(ItemStack stack, CallbackInfo ci) {
        if (!stack.is(Items.TOTEM_OF_UNDYING)) {
            return;
        }
        Features.island.totemUsed();
        if (Features.on(Features.cleanView) && Features.cleanView.totem.on()) {
            ci.cancel();
        }
    }
}
