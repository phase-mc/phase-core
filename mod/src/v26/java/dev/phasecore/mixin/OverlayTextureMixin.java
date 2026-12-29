package dev.phasecore.mixin;

import dev.phasecore.compat.HitOverlay;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.spongepowered.asm.mixin.Mixin;
//? if >=26.4 {
/*import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.texture.TextureResources;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?} else {
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
//?}

/** Hit colour: the texture entities are tinted with; since 26.4 a painted one takes its place while there is one. */
@Mixin(OverlayTexture.class)
public abstract class OverlayTextureMixin implements HitOverlay.Holder {
    //? if >=26.4 {
    /*@Unique
    private TextureResources phasecore$painted;

    @Override
    public void phasecore$paint(TextureResources painted) {
        TextureResources old = phasecore$painted;
        phasecore$painted = painted;
        if (old != null) {
            old.close();
        }
    }

    @ModifyReturnValue(method = "getTextureView", at = @At("RETURN"))
    private GpuTextureView phasecore$view(GpuTextureView game) {
        return phasecore$painted == null ? game : phasecore$painted.textureView();
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void phasecore$free(CallbackInfo ci) {
        phasecore$paint(null);
    }
    *///?} else {
    @Shadow
    @Final
    private net.minecraft.client.renderer.texture.DynamicTexture texture;

    @Override
    public net.minecraft.client.renderer.texture.DynamicTexture phasecore$texture() {
        return texture;
    }
    //?}
}
