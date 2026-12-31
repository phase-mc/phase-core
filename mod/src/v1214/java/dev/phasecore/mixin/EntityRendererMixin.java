package dev.phasecore.mixin;

//? if <1.21.9 {
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.phasecore.compat.NameTags;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.PlayerRenderState;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Names above players (Nametags): size, plate and shadow. */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin {
    @Inject(method = "renderNameTag", at = @At("HEAD"))
    private void phasecore$start(EntityRenderState state, Component text, PoseStack matrices, MultiBufferSource consumers, int light,
                                 CallbackInfo ci) {
        Minecraft client = Minecraft.getInstance();
        NameTags.begin(client.level != null && state instanceof PlayerRenderState player ? client.level.getEntity(player.id) : null);
    }

    @Inject(method = "renderNameTag", at = @At("RETURN"))
    private void phasecore$end(CallbackInfo ci) {
        NameTags.end();
    }

    @Inject(method = "renderNameTag", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/PoseStack;scale(FFF)V", shift = At.Shift.AFTER))
    private void phasecore$size(EntityRenderState state, Component text, PoseStack matrices, MultiBufferSource consumers, int light,
                                CallbackInfo ci) {
        float size = NameTags.size();
        if (size != 1f) {
            // the text hangs from its upper edge; growing upwards keeps it clear of the head
            matrices.translate(0f, 9f * (1f - size), 0f);
            matrices.scale(size, size, size);
        }
    }

    @ModifyExpressionValue(method = "renderNameTag", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Options;getBackgroundOpacity(F)F"))
    private float phasecore$plate(float opacity) {
        return NameTags.plate(opacity);
    }

    /** The second text is the bright one, drawn without its plate. */
    @ModifyArg(method = "renderNameTag", index = 4, at = @At(value = "INVOKE", ordinal = 1,
            //? if >=1.21.6 {
            target = "Lnet/minecraft/client/gui/Font;drawInBatch(Lnet/minecraft/network/chat/Component;FFIZLorg/joml/Matrix4f;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/gui/Font$DisplayMode;II)V"))
            //?} else
            /*target = "Lnet/minecraft/client/gui/Font;drawInBatch(Lnet/minecraft/network/chat/Component;FFIZLorg/joml/Matrix4f;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/gui/Font$DisplayMode;II)I"))*/
    private boolean phasecore$shadow(boolean shadow) {
        return NameTags.shadow(shadow);
    }
}
//?}
