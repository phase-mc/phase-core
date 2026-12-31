package dev.phasecore.mixin;

//? if >=1.21.9 {
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.phasecore.compat.NameTags;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.NameTagFeatureRenderer;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Names above players (Nametags): size and plate of a name when the game takes it for drawing. */
@Mixin(NameTagFeatureRenderer.Storage.class)
public abstract class NameTagStorageMixin {
    @Inject(method = "add", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;scale(FFF)V", shift = At.Shift.AFTER))
    private void phasecore$size(PoseStack matrices, Vec3 at, int line, Component text, boolean through, int light, double distance,
                                CameraRenderState camera, CallbackInfo ci) {
        float size = NameTags.size();
        if (size != 1f) {
            // the text hangs from its upper edge; growing upwards keeps it clear of the head
            matrices.translate(0f, 9f * (1f - size), 0f);
            matrices.scale(size, size, size);
        }
    }

    @ModifyExpressionValue(method = "add", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Options;getBackgroundOpacity(F)F"))
    private float phasecore$plate(float opacity) {
        return NameTags.plate(opacity);
    }

    /** The first text made here is the bright one, drawn without its plate; only a name seen through walls has it. */
    @ModifyExpressionValue(method = "add", at = @At(value = "NEW", ordinal = 0,
            target = "(Lorg/joml/Matrix4f;FFLnet/minecraft/network/chat/Component;IIID)Lnet/minecraft/client/renderer/SubmitNodeStorage$NameTagSubmit;"))
    private SubmitNodeStorage.NameTagSubmit phasecore$shadow(SubmitNodeStorage.NameTagSubmit bright) {
        NameTags.bright(bright);
        return bright;
    }
}
//?}
