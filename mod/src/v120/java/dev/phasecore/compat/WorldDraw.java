package dev.phasecore.compat;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.Camera;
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
            if (context.consumers() instanceof MultiBufferSource.BufferSource consumers && context.matrixStack() != null) {
                draw.accept(new Frame(context.matrixStack(), consumers, context.camera(),
                        //? if >=1.21 {
                        context.tickCounter().getGameTimeDeltaPartialTick(false)));
                        //?} else {
                        /*context.tickDelta()));
                        *///?}
            }
        });
    }

    /** {@code draw} returns true to leave the outline to the game. */
    public static void blockOutline(Predicate<Outline> draw) {
        WorldRenderEvents.BLOCK_OUTLINE.register((context, outline) -> context.consumers() == null || context.matrixStack() == null
                || draw.test(new Outline(context.matrixStack(), context.consumers(), context.camera(), context.world(), outline.entity(),
                outline.blockPos(), outline.blockState())));
    }
}
