package dev.phasecore.mixin;

//? if <1.21.9 {
import com.llamalad7.mixinextras.sugar.Local;
import dev.phasecore.visual.Nametags;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.entity.state.PlayerRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(PlayerRenderer.class)
public abstract class PlayerEntityRendererMixin {
    /** A score below the name leaves room for a name of another size. */
    @ModifyArg(method = "renderNameTag(Lnet/minecraft/client/renderer/entity/state/PlayerRenderState;Lnet/minecraft/network/chat/Component;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            index = 1, at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V"))
    private float phasecore$lineHeight(float y, @Local(argsOnly = true) PlayerRenderState state) {
        Minecraft client = Minecraft.getInstance();
        return client.level == null ? y : y * Nametags.size(client.level.getEntity(state.id));
    }
}
//?}
