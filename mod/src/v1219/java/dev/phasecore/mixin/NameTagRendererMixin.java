package dev.phasecore.mixin;

//? if >=1.21.9 {
import com.llamalad7.mixinextras.sugar.Local;
import dev.phasecore.compat.NameTags;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.NameTagFeatureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Names above players (Nametags): the shadow of the bright text. */
@Mixin(NameTagFeatureRenderer.class)
public abstract class NameTagRendererMixin {
    @ModifyArg(method = "render", index = 4, at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/client/gui/Font;drawInBatch(Lnet/minecraft/network/chat/Component;FFIZLorg/joml/Matrix4f;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/gui/Font$DisplayMode;II)V"))
    private boolean phasecore$shadow(boolean shadow, @Local SubmitNodeStorage.NameTagSubmit tag) {
        return NameTags.shadow(tag, shadow);
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void phasecore$drawn(CallbackInfo ci) {
        NameTags.drawn();
    }
}
//?}
