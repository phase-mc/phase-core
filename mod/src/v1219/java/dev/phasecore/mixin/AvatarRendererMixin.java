package dev.phasecore.mixin;

//? if >=1.21.9 {
import com.llamalad7.mixinextras.sugar.Local;
import dev.phasecore.compat.NameTags;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Names above players (Nametags): whose name is handed over now, and the room a score below it leaves for another size. */
@Mixin(AvatarRenderer.class)
public abstract class AvatarRendererMixin {
    private static final String TAG = "submitNameTag(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;"
            + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;"
            + "Lnet/minecraft/client/renderer/state/CameraRenderState;)V";

    @Inject(method = TAG, at = @At("HEAD"))
    private void phasecore$tagStart(CallbackInfo ci, @Local(argsOnly = true) AvatarRenderState state) {
        Minecraft client = Minecraft.getInstance();
        NameTags.begin(client.level == null ? null : client.level.getEntity(state.id));
    }

    @Inject(method = TAG, at = @At("RETURN"))
    private void phasecore$tagEnd(CallbackInfo ci) {
        NameTags.end();
    }

    @ModifyArg(method = TAG, index = 1, at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V"))
    private float phasecore$lineHeight(float y) {
        return y * NameTags.size();
    }
}
//?}
