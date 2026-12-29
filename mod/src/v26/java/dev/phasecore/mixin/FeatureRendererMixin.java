package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.phasecore.visual.HandTint;
import net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** While the vertices of the hands are made, they go through the tint (see HandTint). */
@Mixin(RenderTypeFeatureRenderer.class)
public abstract class FeatureRendererMixin {
    @ModifyVariable(method = "getVertexBuilder", at = @At("HEAD"), argsOnly = true)
    private RenderType phasecore$layer(RenderType layer) {
        return HandTint.layer(layer);
    }

    @ModifyReturnValue(method = "getVertexBuilder", at = @At("RETURN"))
    private VertexConsumer phasecore$tint(VertexConsumer vertices, @Local(argsOnly = true) RenderType layer) {
        return HandTint.through(layer, vertices);
    }
}
