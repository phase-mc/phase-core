package dev.phasecore.mixin;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import dev.phasecore.compat.WorldView;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The marked places are drawn on the HUD with the matrices of this very frame. */
@Mixin(LevelRenderer.class)
public abstract class WorldRendererMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void phasecore$view(GraphicsResourceAllocator allocator, DeltaTracker tickCounter, boolean outline, Camera camera,
                                Matrix4f position, Matrix4f projection, /*? if >=1.21.9 {*/Matrix4f cullProjection, /*?}*/GpuBufferSlice fog,
                                Vector4f fogColor, boolean sky, CallbackInfo ci) {
        WorldView.set(projection, position, camera.position());
    }
}
