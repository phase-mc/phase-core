package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.phasecore.visual.Nametags;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Names above players (Nametags): size, plate and shadow. */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin {
    @Inject(method = "renderLabelIfPresent", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/util/math/MatrixStack;scale(FFF)V", shift = At.Shift.AFTER))
    private void phasecore$size(Entity entity, Text text, MatrixStack matrices, VertexConsumerProvider consumers, int light, float delta,
                                CallbackInfo ci) {
        float size = Nametags.size(entity);
        if (size != 1f) {
            // the text hangs from its upper edge; growing upwards keeps it clear of the head
            matrices.translate(0f, 9f * (1f - size), 0f);
            matrices.scale(size, size, size);
        }
    }

    @ModifyExpressionValue(method = "renderLabelIfPresent", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/option/GameOptions;getTextBackgroundOpacity(F)F"))
    private float phasecore$plate(float opacity, @Local(argsOnly = true) Entity entity) {
        return Nametags.plate(entity, opacity);
    }

    /** The second text is the bright one, drawn without its plate. */
    @ModifyArg(method = "renderLabelIfPresent", index = 4, at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/client/font/TextRenderer;draw(Lnet/minecraft/text/Text;FFIZLorg/joml/Matrix4f;Lnet/minecraft/client/render/VertexConsumerProvider;Lnet/minecraft/client/font/TextRenderer$TextLayerType;II)I"))
    private boolean phasecore$shadow(boolean shadow, @Local(argsOnly = true) Entity entity) {
        return Nametags.shadow(entity, shadow);
    }
}
