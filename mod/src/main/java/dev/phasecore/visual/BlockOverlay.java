package dev.phasecore.visual;

import dev.phasecore.Features;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.module.setting.ColorSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.ui.core.Anim;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.Motion;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;

import java.util.Arrays;

/**
 * The outline of the block under the crosshair in a chosen colour, with an optional soft fill, along the block's shape
 * or as the full cube, and a soft pulse if wanted. Drawn from the game's own outline event, which fires only when the
 * game would draw the outline: with the HUD hidden (F1), in adventure mode or a spectator's view there is none.
 */
public final class BlockOverlay extends Module {
    private static final float FILL_GROW = 0.002f;

    private final ColorSetting color = add(ColorSetting.themed("outline_color", ColorSetting.THEME));
    private final FloatSetting thickness = add(new FloatSetting("outline_thickness", 2.5f, 1f, 5f, 0.5f, FloatSetting.Format.NUMBER));
    private final FloatSetting opacity = add(new FloatSetting("outline_opacity", 0.8f, 0.2f, 1f, 0.05f, FloatSetting.Format.PERCENT));
    private final BoolSetting fill = add(new BoolSetting("outline_fill", true));
    private final FloatSetting fillOpacity = add(new FloatSetting("outline_fill_opacity", 0.12f, 0.05f, 0.4f, 0.01f, FloatSetting.Format.PERCENT));
    private final BoolSetting progress = add(new BoolSetting("outline_progress", true));
    private final BoolSetting smooth = add(new BoolSetting("outline_smooth", true));
    /** «Только грани» follows the block's own shape; «Полный куб» outlines the whole block space. */
    private final ChoiceSetting shapeMode = add(new ChoiceSetting("outline_shape", "edges", "edges", "cube"));
    private final BoolSetting pulse = add(new BoolSetting("outline_pulse", false));

    private final Anim slide = Anim.hud(1f, 110f);
    private final BlockPos.Mutable pos = new BlockPos.Mutable();
    private BlockState state;
    private VoxelShape shape;
    private int age = -1;
    private float fromX;
    private float fromY;
    private float fromZ;
    /** Six numbers per edge and per box, rebuilt only when the shape changes. */
    private float[] edges = new float[12 * 6];
    private int edgeCount;
    private float[] boxes = new float[6];
    private int boxCount;

    public BlockOverlay() {
        super(ModuleIds.BLOCK_OVERLAY, ModuleCategory.WORLD, false);
        fillOpacity.visibleWhen(fill::on);
        progress.visibleWhen(fill::on);
    }

    public static void register() {
        WorldRenderEvents.BLOCK_OUTLINE.register((context, outline) -> {
            if (!Features.on(Features.blockOverlay)) {
                return true;
            }
            return Features.blockOverlay.draw(context, outline);
        });
    }

    /** Returns true to leave the outline to the game. */
    private boolean draw(WorldRenderContext context, WorldRenderContext.BlockOutlineContext outline) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (context.consumers() == null || context.matrixStack() == null || client.player == null) {
            return true;
        }
        update(context, outline, client.player.age);
        if (edgeCount == 0) {
            return true;
        }
        Vec3d camera = context.camera().getPos();
        float k = smooth.on() ? 1f - slide.get() : 0f;
        MatrixStack m = context.matrixStack();
        m.push();
        m.translate(pos.getX() - camera.x + fromX * k, pos.getY() - camera.y + fromY * k, pos.getZ() - camera.z + fromZ * k);
        MatrixStack.Entry entry = m.peek();
        int c = color.argb();
        float glow = pulse.on() && !Motion.reduced() ? 0.78f + 0.22f * MathHelper.sin(Motion.seconds() * 2.4f) : 1f;
        if (fill.on()) {
            float a = fillOpacity.value() * glow;
            if (progress.on() && client.interactionManager != null) {
                int stage = client.interactionManager.getBlockBreakingProgress();
                a += stage > 0 ? (stage + 1) / 10f * 0.3f : 0f;
            }
            VertexConsumer quads = context.consumers().getBuffer(WorldLayers.QUADS);
            int tint = Colors.withAlpha(c, a);
            for (int i = 0; i < boxCount * 6; i += 6) {
                box(quads, entry, boxes[i] - FILL_GROW, boxes[i + 1] - FILL_GROW, boxes[i + 2] - FILL_GROW,
                        boxes[i + 3] + FILL_GROW, boxes[i + 4] + FILL_GROW, boxes[i + 5] + FILL_GROW, tint);
            }
        }
        float scale = client.getWindow().getFramebufferHeight() / 1080f;
        VertexConsumer lines = context.consumers().getBuffer(WorldLayers.lines(thickness.value() * Math.max(1f, scale)));
        int tint = Colors.withAlpha(c, opacity.value() * glow);
        for (int i = 0; i < edgeCount * 6; i += 6) {
            float dx = edges[i + 3] - edges[i];
            float dy = edges[i + 4] - edges[i + 1];
            float dz = edges[i + 5] - edges[i + 2];
            float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            lines.vertex(entry, edges[i], edges[i + 1], edges[i + 2]).color(tint).normal(entry, dx / len, dy / len, dz / len);
            lines.vertex(entry, edges[i + 3], edges[i + 4], edges[i + 5]).color(tint).normal(entry, dx / len, dy / len, dz / len);
        }
        m.pop();
        return false;
    }

    private void update(WorldRenderContext context, WorldRenderContext.BlockOutlineContext outline, int playerAge) {
        BlockPos next = outline.blockPos();
        boolean moved = state == null || !pos.equals(next);
        if (!moved && outline.blockState() == state && age == playerAge) {
            return;
        }
        if (moved) {
            float dx = pos.getX() - next.getX();
            float dy = pos.getY() - next.getY();
            float dz = pos.getZ() - next.getZ();
            boolean near = state != null && Math.abs(playerAge - age) <= 4 && Math.abs(dx) + Math.abs(dy) + Math.abs(dz) <= 3f;
            float k = near ? 1f - slide.get() : 0f;
            fromX = near ? dx + fromX * k : 0f;
            fromY = near ? dy + fromY * k : 0f;
            fromZ = near ? dz + fromZ * k : 0f;
            slide.snap(near ? 0f : 1f);
            slide.set(1f);
            pos.set(next);
        }
        age = playerAge;
        state = outline.blockState();
        // some shapes follow the player (scaffolding) or the block entity, so the shape is asked once per tick
        VoxelShape now = shapeMode.is("cube") ? VoxelShapes.fullCube()
                : state.getOutlineShape(context.world(), pos, ShapeContext.of(outline.entity()));
        if (now != shape) {
            shape = now;
            edgeCount = 0;
            boxCount = 0;
            now.forEachEdge((x1, y1, z1, x2, y2, z2) -> edges = put(edges, edgeCount++, x1, y1, z1, x2, y2, z2));
            now.forEachBox((x1, y1, z1, x2, y2, z2) -> boxes = put(boxes, boxCount++, x1, y1, z1, x2, y2, z2));
        }
    }

    static float[] put(float[] array, int index, double... values) {
        int at = index * 6;
        float[] out = at + 6 > array.length ? Arrays.copyOf(array, array.length * 2) : array;
        for (int i = 0; i < 6; i++) {
            out[at + i] = (float) values[i];
        }
        return out;
    }

    private static void box(VertexConsumer v, MatrixStack.Entry e, float x1, float y1, float z1, float x2, float y2, float z2, int c) {
        quad(v, e, x1, y1, z1, x2, y1, z1, x2, y1, z2, x1, y1, z2, c);
        quad(v, e, x1, y2, z1, x1, y2, z2, x2, y2, z2, x2, y2, z1, c);
        quad(v, e, x1, y1, z1, x1, y2, z1, x2, y2, z1, x2, y1, z1, c);
        quad(v, e, x1, y1, z2, x2, y1, z2, x2, y2, z2, x1, y2, z2, c);
        quad(v, e, x1, y1, z1, x1, y1, z2, x1, y2, z2, x1, y2, z1, c);
        quad(v, e, x2, y1, z1, x2, y2, z1, x2, y2, z2, x2, y1, z2, c);
    }

    private static void quad(VertexConsumer v, MatrixStack.Entry e, float x1, float y1, float z1, float x2, float y2, float z2,
                             float x3, float y3, float z3, float x4, float y4, float z4, int c) {
        v.vertex(e, x1, y1, z1).color(c);
        v.vertex(e, x2, y2, z2).color(c);
        v.vertex(e, x3, y3, z3).color(c);
        v.vertex(e, x4, y4, z4).color(c);
    }
}
