package dev.phasecore.compat;

import com.mojang.blaze3d.vertex.PoseStack;
//? if >=1.21.9 {
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
//?} else
/*import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;*/
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.Consumer;
import java.util.function.Predicate;

/** Where Phase draws in the world: right after the entities, and in place of the game's block outline. */
public final class WorldDraw {
    /** One frame of the world: the stack is relative to the camera, {@code delta} is the part of the tick passed. */
    public record Frame(PoseStack matrices, MultiBufferSource.BufferSource consumers, Camera camera, float delta) {
    }

    /** The outline the game is about to draw around the block under the crosshair. */
    public record Outline(PoseStack matrices, MultiBufferSource consumers, Camera camera, Level level, Entity entity, BlockPos pos,
                          BlockState state) {
    }

    private WorldDraw() {
    }

    public static void afterEntities(Consumer<Frame> draw) {
        WorldRenderEvents.AFTER_ENTITIES.register(context -> {
            //? if >=1.21.9 {
            if (context.consumers() instanceof MultiBufferSource.BufferSource consumers && context.matrices() != null) {
                draw.accept(new Frame(context.matrices(), consumers, context.gameRenderer().getMainCamera(),
                        GameCompat.partialTick(Minecraft.getInstance())));
            }
            //?} else {
            /*if (context.consumers() instanceof MultiBufferSource.BufferSource consumers && context.matrixStack() != null) {
                draw.accept(new Frame(context.matrixStack(), consumers, context.camera(), context.tickCounter().getGameTimeDeltaPartialTick(false)));
            }
            *///?}
        });
    }

    /** {@code draw} returns true to leave the outline to the game. */
    public static void blockOutline(Predicate<Outline> draw) {
        //? if >=1.21.9 {
        WorldRenderEvents.BEFORE_BLOCK_OUTLINE.register((context, outline) -> {
            Level level = Minecraft.getInstance().level;
            if (level == null || context.consumers() == null || context.matrices() == null) {
                return true;
            }
            Camera camera = context.gameRenderer().getMainCamera();
            return draw.test(new Outline(context.matrices(), context.consumers(), camera, level, GameCompat.entity(camera), outline.pos(),
                    level.getBlockState(outline.pos())));
        });
        //?} else {
        /*WorldRenderEvents.BLOCK_OUTLINE.register((context, outline) -> context.consumers() == null || context.matrixStack() == null
                || draw.test(new Outline(context.matrixStack(), context.consumers(), context.camera(), context.world(), outline.entity(),
                outline.blockPos(), outline.blockState())));
        *///?}
    }
}
