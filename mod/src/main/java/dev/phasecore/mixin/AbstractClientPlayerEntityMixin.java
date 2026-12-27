package dev.phasecore.mixin;

import dev.phasecore.skin.LocalSkin;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The local player gets the skin and cape from skin.json; other players are untouched. */
@Mixin(AbstractClientPlayer.class)
public abstract class AbstractClientPlayerEntityMixin {
    @Inject(method = "getSkin", at = @At("RETURN"), cancellable = true)
    private void phasecore$localSkin(CallbackInfoReturnable<PlayerSkin> cir) {
        PlayerSkin replaced = LocalSkin.get().override((AbstractClientPlayer) (Object) this, cir.getReturnValue());
        if (replaced != null) {
            cir.setReturnValue(replaced);
        }
    }
}
