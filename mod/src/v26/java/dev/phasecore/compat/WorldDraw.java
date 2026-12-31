package dev.phasecore.compat;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Where Phase draws in the world: together with the entities, and in place of the game's block outline. */
public final class WorldDraw {
    /** One frame of the world: the stack is relative to the camera, {@code delta} is the part of the tick passed. */
    public record Frame(PoseStack matrices, MultiBufferSource.BufferSource consumers, Camera camera, float delta) {
    }

    /** The outline the game is about to draw around the block under the crosshair. */
    public record Outline(PoseStack matrices, MultiBufferSource consumers, Camera camera, Level level, Entity entity, BlockPos pos,
                          BlockState state) {
    }

    private static final MultiBufferSource.BufferSource SHAPES = new MultiBufferSource.BufferSource();
    private static final MultiBufferSource.BufferSource OUTLINE = new MultiBufferSource.BufferSource();
    private static final List<Consumer<Frame>> DRAWS = new ArrayList<>();

    private WorldDraw() {
    }

    public static void afterEntities(Consumer<Frame> draw) {
        if (DRAWS.isEmpty()) {
            LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
                SHAPES.begin(context.submitNodeCollector());
                Frame frame = new Frame(context.poseStack(), SHAPES, GameCompat.camera(Minecraft.getInstance()),
                        GameCompat.partialTick(Minecraft.getInstance()));
                for (Consumer<Frame> one : DRAWS) {
                    one.accept(frame);
                    SHAPES.endBatch();
                }
            });
        }
        DRAWS.add(draw);
    }

    /** {@code draw} returns true to leave the outline to the game. */
    public static void blockOutline(Predicate<Outline> draw) {
        LevelRenderEvents.BEFORE_BLOCK_OUTLINE.register((context, outline) -> {
            Level level = Minecraft.getInstance().level;
            if (level == null || outline == null) {
                return true;
            }
            OUTLINE.begin(context.submitNodeCollector());
            Camera camera = GameCompat.camera(Minecraft.getInstance());
            boolean game = draw.test(new Outline(context.poseStack(), OUTLINE, camera, level, camera.entity(), outline.pos(),
                    level.getBlockState(outline.pos())));
            OUTLINE.endBatch();
            return game;
        });
    }
}
