package dev.phasecore.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The tilt and the swing of the camera, which the world gets on top of the camera's own projection. */
@Mixin(GameRenderer.class)
public interface GameRendererAccessor {
    @Invoker("bobHurt")
    void phasecore$bobHurt(CameraRenderState camera, PoseStack matrices);

    @Invoker("bobView")
    void phasecore$bobView(CameraRenderState camera, PoseStack matrices);
}
