package dev.phasecore.mixin;

//? if <1.21
/*import com.llamalad7.mixinextras.injector.ModifyReturnValue;*/
import dev.phasecore.skin.LocalSkin;
import net.minecraft.client.player.AbstractClientPlayer;
//? if >=1.21 {
import net.minecraft.client.resources.PlayerSkin;
//?} else
/*import net.minecraft.resources.ResourceLocation;*/
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
//? if >=1.21 {
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
//?}

/** The local player gets the skin and cape from skin.json; other players are untouched. */
@Mixin(AbstractClientPlayer.class)
public abstract class AbstractClientPlayerEntityMixin {
    //? if >=1.21 {
    @Inject(method = "getSkin", at = @At("RETURN"), cancellable = true)
    private void phasecore$localSkin(CallbackInfoReturnable<PlayerSkin> cir) {
        PlayerSkin replaced = LocalSkin.get().override((AbstractClientPlayer) (Object) this, cir.getReturnValue());
        if (replaced != null) {
            cir.setReturnValue(replaced);
        }
    }
    //?} else {
    /*@ModifyReturnValue(method = "getSkinTextureLocation", at = @At("RETURN"))
    private ResourceLocation phasecore$skin(ResourceLocation original) {
        return LocalSkin.get().skin((AbstractClientPlayer) (Object) this, original);
    }

    @ModifyReturnValue(method = "getCloakTextureLocation", at = @At("RETURN"))
    private ResourceLocation phasecore$cape(ResourceLocation original) {
        return LocalSkin.get().cape((AbstractClientPlayer) (Object) this, original);
    }

    @ModifyReturnValue(method = "getElytraTextureLocation", at = @At("RETURN"))
    private ResourceLocation phasecore$elytra(ResourceLocation original) {
        return LocalSkin.get().elytra((AbstractClientPlayer) (Object) this, original);
    }

    @ModifyReturnValue(method = "getModelName", at = @At("RETURN"))
    private String phasecore$model(String original) {
        return LocalSkin.get().model((AbstractClientPlayer) (Object) this, original);
    }
    *///?}
}
