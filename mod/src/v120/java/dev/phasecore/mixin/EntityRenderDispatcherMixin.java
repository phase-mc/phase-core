package dev.phasecore.mixin;

//? if <1.21.4 {
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.phasecore.Features;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.visual.WorldLayers;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Hitbox frames of the Hitboxes module; every check of the game around them stays. */
@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherMixin {
    /** Off while entities are drawn in menus and in shadow passes. */
    @Shadow
    private boolean shouldRenderShadow;

    @ModifyExpressionValue(method = "render", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
            target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;renderHitBoxes:Z"))
    private boolean phasecore$shown(boolean vanilla, @Local(argsOnly = true) Entity entity) {
        return Features.on(Features.hitboxes) ? shouldRenderShadow && Features.hitboxes.shows(entity) : vanilla;
    }

    //? if >=1.21 {
    /** The chosen line width, and a soft fill of the box after the frame. */
    @WrapOperation(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;renderHitbox(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/world/entity/Entity;FFFF)V"))
    private void phasecore$frame(PoseStack matrices, VertexConsumer vertices, Entity entity, float tickDelta, float red, float green,
                                 float blue, Operation<Void> original, @Local(argsOnly = true) MultiBufferSource consumers) {
        original.call(matrices, phasecore$lines(vertices, consumers), entity, tickDelta, red, green, blue);
        phasecore$fill(matrices, entity, consumers);
    }
    //?} else {
    /*/^* The chosen line width, and a soft fill of the box after the frame. ^/
    @WrapOperation(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;renderHitbox(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/world/entity/Entity;F)V"))
    private void phasecore$frame(PoseStack matrices, VertexConsumer vertices, Entity entity, float tickDelta,
                                 Operation<Void> original, @Local(argsOnly = true) MultiBufferSource consumers) {
        original.call(matrices, phasecore$lines(vertices, consumers), entity, tickDelta);
        phasecore$fill(matrices, entity, consumers);
    }
    *///?}

    @Unique
    private static VertexConsumer phasecore$lines(VertexConsumer vanilla, MultiBufferSource consumers) {
        if (!Features.on(Features.hitboxes)) {
            return vanilla;
        }
        float scale = Math.max(1f, Minecraft.getInstance().getWindow().getHeight() / 1080f);
        return consumers.getBuffer(WorldLayers.lines(Features.hitboxes.width() * scale));
    }

    @Unique
    private static void phasecore$fill(PoseStack matrices, Entity entity, MultiBufferSource consumers) {
        if (Features.on(Features.hitboxes) && Features.hitboxes.fill.on()) {
            AABB box = entity.getBoundingBox().move(-entity.getX(), -entity.getY(), -entity.getZ());
            WorldLayers.fillBox(consumers, matrices, box,
                    Colors.withAlpha(Features.hitboxes.color(entity), Features.hitboxes.fillOpacity()));
        }
    }

    @WrapWithCondition(method = "renderHitbox", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLineBox(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/world/phys/AABB;FFFF)V"))
    private static boolean phasecore$box(PoseStack matrices, VertexConsumer vertices, AABB box, float red, float green, float blue,
                                         float alpha, @Local(argsOnly = true) Entity entity) {
        if (!Features.on(Features.hitboxes)) {
            return true;
        }
        int c = Features.hitboxes.color(entity);
        LevelRenderer.renderLineBox(matrices, vertices, box, (c >> 16 & 255) / 255f, (c >> 8 & 255) / 255f, (c & 255) / 255f, alpha);
        return false;
    }

    @WrapWithCondition(method = "renderHitbox", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLineBox(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;DDDDDDFFFF)V"))
    private static boolean phasecore$eyes(PoseStack matrices, VertexConsumer vertices, double x1, double y1, double z1, double x2,
                                          double y2, double z2, float red, float green, float blue, float alpha) {
        return !Features.on(Features.hitboxes) || Features.hitboxes.eyes.on();
    }

    //? if >=1.21 {
    /** The look line: off by default, and in the cold light of the palette instead of the pure blue of the game. */
    @WrapOperation(method = "renderHitbox", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;renderVector(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lorg/joml/Vector3f;Lnet/minecraft/world/phys/Vec3;I)V"))
    private static void phasecore$look(PoseStack matrices, VertexConsumer vertices, Vector3f offset, Vec3 vec, int color,
                                       Operation<Void> original) {
        if (!Features.on(Features.hitboxes)) {
            original.call(matrices, vertices, offset, vec, color);
        } else if (Features.hitboxes.look.on()) {
            original.call(matrices, vertices, offset, vec, Colors.ICE);
        }
    }
    //?} else {
    /*/^* The look line: off by default, and in the cold light of the palette instead of the pure blue of the game. ^/
    @WrapOperation(method = "renderHitbox", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/VertexConsumer;color(IIII)Lcom/mojang/blaze3d/vertex/VertexConsumer;"))
    private static VertexConsumer phasecore$look(VertexConsumer vertices, int red, int green, int blue, int alpha,
                                                 Operation<VertexConsumer> original) {
        if (!Features.on(Features.hitboxes)) {
            return original.call(vertices, red, green, blue, alpha);
        }
        int c = Colors.ICE;
        return original.call(vertices, c >> 16 & 255, c >> 8 & 255, c & 255, Features.hitboxes.look.on() ? 255 : 0);
    }
    *///?}
}
//?}
