package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.phasecore.compat.HitOverlay;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureResources;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hit colour: entities are drawn with the painted texture while there is one. */
@Mixin(OverlayTexture.class)
public abstract class OverlayTextureMixin implements HitOverlay.Holder {
    @Unique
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
}
