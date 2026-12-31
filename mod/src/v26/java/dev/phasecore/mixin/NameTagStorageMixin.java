package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.phasecore.compat.NameTags;
//? if >=26.3 {
/*import net.minecraft.client.gui.Font;
*///?}
//? if >=26.2 {
import net.minecraft.client.renderer.SubmitNodeCollection;
//?} else
/*import net.minecraft.client.renderer.SubmitNodeStorage;*/
//? if <26.3 {
import net.minecraft.client.renderer.feature.NameTagFeatureRenderer;
//?}
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
//? if >=26.3 {
/*import org.spongepowered.asm.mixin.injection.ModifyArg;
*///?}
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Names above players (Nametags): size, plate and shadow of a name when the game takes it for drawing. */
//? if >=26.2 {
@Mixin(SubmitNodeCollection.class)
//?} else
/*@Mixin(NameTagFeatureRenderer.Storage.class)*/
public abstract class NameTagStorageMixin {
    @Unique
    //? if >=26.2 {
    private static final String TAKE = "submitNameTag";
    //?} else
    /*private static final String TAKE = "add";*/

    @Inject(method = TAKE, at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;scale(FFF)V",
            shift = At.Shift.AFTER))
    private void phasecore$size(CallbackInfo ci, @Local(argsOnly = true) PoseStack matrices) {
        float size = NameTags.size();
        if (size != 1f) {
            // the text hangs from its upper edge; growing upwards keeps it clear of the head
            matrices.translate(0f, 9f * (1f - size), 0f);
            matrices.scale(size, size, size);
        }
    }

    @ModifyExpressionValue(method = TAKE, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/state/OptionsRenderState;getBackgroundOpacity(F)F"))
    private float phasecore$plate(float opacity) {
        return NameTags.plate(opacity);
    }

    //? if >=26.3 {
    /*/^* Only the bright text has a shadow, the one drawn without a plate; a name seen through walls has it. ^/
    @ModifyArg(method = "nameTag", index = 3, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/feature/TextFeatureRenderer$Content$Text;<init>(FFLnet/minecraft/util/FormattedCharSequence;ZIII)V"))
    private static boolean phasecore$shadow(boolean shadow, @Local(argsOnly = true, ordinal = 2) int plate,
                                            @Local(argsOnly = true) Font.DisplayMode mode) {
        return plate == 0 && mode == Font.DisplayMode.NORMAL ? NameTags.shadow(shadow) : shadow;
    }
    *///?} else {
    /** The first text made here is the bright one, drawn without its plate; only a name seen through walls has it. */
    //? if >=26.2 {
    @ModifyExpressionValue(method = TAKE, at = @At(value = "NEW", ordinal = 0,
            target = "net/minecraft/client/renderer/feature/NameTagFeatureRenderer$Submit"))
    private NameTagFeatureRenderer.Submit phasecore$shadow(NameTagFeatureRenderer.Submit bright) {
        NameTags.bright(bright);
        return bright;
    }
    //?} else {
    /*@ModifyExpressionValue(method = TAKE, at = @At(value = "NEW", ordinal = 0,
            target = "net/minecraft/client/renderer/SubmitNodeStorage$NameTagSubmit"))
    private SubmitNodeStorage.NameTagSubmit phasecore$shadow(SubmitNodeStorage.NameTagSubmit bright) {
        NameTags.bright(bright);
        return bright;
    }
    *///?}
    //?}
}
