package dev.phasecore.mixin;

//? if >=1.21.9 {
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.phasecore.visual.HandTint;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** While the hands are drawn, everything the game has collected for them goes through the tint (see HandTint). */
@Mixin(FeatureRenderDispatcher.class)
public abstract class FeatureRendererMixin {
    @Shadow
    @Final
    private SubmitNodeStorage submitNodeStorage;

    @ModifyExpressionValue(method = "renderAllFeatures", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
            target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher;bufferSource:Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;"))
    private MultiBufferSource.BufferSource phasecore$tint(MultiBufferSource.BufferSource consumers) {
        return HandTint.through(consumers, submitNodeStorage);
    }

    @Inject(method = "renderAllFeatures", at = @At("RETURN"))
    private void phasecore$tintDone(CallbackInfo ci) {
        HandTint.drawn(submitNodeStorage);
    }
}
//?}
