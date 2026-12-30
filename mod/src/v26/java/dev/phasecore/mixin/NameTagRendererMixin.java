package dev.phasecore.mixin;

//? if <26.3 {
import com.llamalad7.mixinextras.sugar.Local;
import dev.phasecore.compat.NameTags;
import net.minecraft.client.renderer.feature.NameTagFeatureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Names above players (Nametags): the shadow of the bright text. Since 26.3 the names have no renderer of their own. */
@Mixin(NameTagFeatureRenderer.class)
public abstract class NameTagRendererMixin {
    @ModifyArg(method = "prepareText", index = 4, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/Font;prepareText(Lnet/minecraft/util/FormattedCharSequence;FFIZZI)Lnet/minecraft/client/gui/Font$PreparedText;"))
    private static boolean phasecore$shadow(boolean shadow, @Local(argsOnly = true) NameTagFeatureRenderer.Submit tag) {
        return NameTags.shadow(tag, shadow);
    }
}
//?}
