package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.phasecore.Features;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.visual.WorldLayers;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import org.joml.Vector3f;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Hitbox frames of the Hitboxes module; every check of the game around them stays. */
@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherMixin {
    /** Off while entities are drawn in menus and in shadow passes. */
    @Shadow
    private boolean renderShadows;

    @ModifyExpressionValue(method = "render", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
            target = "Lnet/minecraft/client/render/entity/EntityRenderDispatcher;renderHitboxes:Z"))
    private boolean phasecore$shown(boolean vanilla, @Local(argsOnly = true) Entity entity) {
        return Features.on(Features.hitboxes) ? renderShadows && Features.hitboxes.shows(entity) : vanilla;
    }

    /** The chosen line width, and a soft fill of the box after the frame. */
    @WrapOperation(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/entity/EntityRenderDispatcher;renderHitbox(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumer;Lnet/minecraft/entity/Entity;FFFF)V"))
    private void phasecore$frame(MatrixStack matrices, VertexConsumer vertices, Entity entity, float tickDelta, float red, float green,
                                 float blue, Operation<Void> original, @Local(argsOnly = true) VertexConsumerProvider consumers) {
        if (!Features.on(Features.hitboxes)) {
            original.call(matrices, vertices, entity, tickDelta, red, green, blue);
            return;
        }
        float scale = Math.max(1f, MinecraftClient.getInstance().getWindow().getFramebufferHeight() / 1080f);
        original.call(matrices, consumers.getBuffer(WorldLayers.lines(Features.hitboxes.width() * scale)), entity, tickDelta, red,
                green, blue);
        if (Features.hitboxes.fill.on()) {
            Box box = entity.getBoundingBox().offset(-entity.getX(), -entity.getY(), -entity.getZ());
            WorldLayers.fillBox(consumers, matrices, box,
                    Colors.withAlpha(Features.hitboxes.color(entity), Features.hitboxes.fillOpacity()));
        }
    }

    @WrapWithCondition(method = "renderHitbox", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/render/WorldRenderer;drawBox(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumer;Lnet/minecraft/util/math/Box;FFFF)V"))
    private static boolean phasecore$box(MatrixStack matrices, VertexConsumer vertices, Box box, float red, float green, float blue,
                                         float alpha, @Local(argsOnly = true) Entity entity) {
        if (!Features.on(Features.hitboxes)) {
            return true;
        }
        int c = Features.hitboxes.color(entity);
        WorldRenderer.drawBox(matrices, vertices, box, (c >> 16 & 255) / 255f, (c >> 8 & 255) / 255f, (c & 255) / 255f, alpha);
        return false;
    }

    @WrapWithCondition(method = "renderHitbox", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/render/WorldRenderer;drawBox(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumer;DDDDDDFFFF)V"))
    private static boolean phasecore$eyes(MatrixStack matrices, VertexConsumer vertices, double x1, double y1, double z1, double x2,
                                          double y2, double z2, float red, float green, float blue, float alpha) {
        return !Features.on(Features.hitboxes) || Features.hitboxes.eyes.on();
    }

    /** The look line: off by default, and in the cold light of the palette instead of the pure blue of the game. */
    @WrapOperation(method = "renderHitbox", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/entity/EntityRenderDispatcher;drawVector(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumer;Lorg/joml/Vector3f;Lnet/minecraft/util/math/Vec3d;I)V"))
    private static void phasecore$look(MatrixStack matrices, VertexConsumer vertices, Vector3f offset, Vec3d vec, int color,
                                       Operation<Void> original) {
        if (!Features.on(Features.hitboxes)) {
            original.call(matrices, vertices, offset, vec, color);
        } else if (Features.hitboxes.look.on()) {
            original.call(matrices, vertices, offset, vec, Colors.ICE);
        }
    }
}
