package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.phasecore.visual.HandTint;
//? if >=26.2 {
import net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer;
//?}
import net.minecraft.client.renderer.rendertype.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** While the vertices of the hands are made, they go through the tint (see HandTint). */
//? if >=26.2 {
@Mixin(RenderTypeFeatureRenderer.class)
//?} else
/*@Mixin(targets = "net.minecraft.client.renderer.MultiBufferSource$BufferSource")*/
public abstract class FeatureRendererMixin {
    @Unique
    //? if >=26.2 {
    private static final String VERTICES = "getVertexBuilder";
    //?} else
    /*private static final String VERTICES = "getBuffer";*/

    @ModifyVariable(method = VERTICES, at = @At("HEAD"), argsOnly = true)
    private RenderType phasecore$layer(RenderType layer) {
        return HandTint.layer(layer);
    }

    @ModifyReturnValue(method = VERTICES, at = @At("RETURN"))
    private VertexConsumer phasecore$tint(VertexConsumer vertices, @Local(argsOnly = true) RenderType layer) {
        return HandTint.through(layer, vertices);
    }
}
