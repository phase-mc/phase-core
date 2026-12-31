package dev.phasecore.mixin;

//? if <1.21.4 {
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.phasecore.visual.Nametags;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Names above players (Nametags): size, plate and shadow. */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin {
    @Inject(method = "renderNameTag", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/PoseStack;scale(FFF)V", shift = At.Shift.AFTER))
    private void phasecore$size(Entity entity, Component text, PoseStack matrices, MultiBufferSource consumers, int light,
                                /*? if >=1.21 {*/float delta, /*?}*/CallbackInfo ci) {
        float size = Nametags.size(entity);
        if (size != 1f) {
            // the text hangs from its upper edge; growing upwards keeps it clear of the head
            matrices.translate(0f, 9f * (1f - size), 0f);
            matrices.scale(size, size, size);
        }
    }

    @ModifyExpressionValue(method = "renderNameTag", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Options;getBackgroundOpacity(F)F"))
    private float phasecore$plate(float opacity, @Local(argsOnly = true) Entity entity) {
        return Nametags.plate(entity, opacity);
    }

    /** The second text is the bright one, drawn without its plate. */
    @ModifyArg(method = "renderNameTag", index = 4, at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/client/gui/Font;drawInBatch(Lnet/minecraft/network/chat/Component;FFIZLorg/joml/Matrix4f;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/gui/Font$DisplayMode;II)I"))
    private boolean phasecore$shadow(boolean shadow, @Local(argsOnly = true) Entity entity) {
        return Nametags.shadow(entity, shadow);
    }
}
//?}
