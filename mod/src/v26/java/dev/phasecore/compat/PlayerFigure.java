package dev.phasecore.compat;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import net.fabricmc.fabric.api.client.rendering.v1.PictureInPictureRendererRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerCapeModel;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.PlayerModelPart;
import org.joml.Matrix3x2f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryStack;

import java.util.function.Predicate;

/**
 * The player model in the GUI, drawn straight from its parts, so it needs neither a world nor an entity. The game draws
 * such things into a picture of their own, which then lies in the GUI like any other image.
 */
public final class PlayerFigure {
    private static final Vector3f KEY_LIGHT = new Vector3f(-0.55f, -0.45f, 0.7f).normalize();
    private static final Vector3f FILL_LIGHT = new Vector3f(0.6f, -0.25f, 0.75f).normalize();
    /** Half of the picture around the centre of the figure, in blocks: room for a raised arm and a flying cape. */
    private static final float HALF_WIDTH = 1.1f;
    private static final float HALF_HEIGHT = 1.35f;

    private PlayerModel wide;
    private PlayerModel slim;
    private PlayerCapeModel capeModel;

    /** Tells the game how to draw the picture; once, at the start of the client. */
    public static void register() {
        //? if >=26.2 {
        PictureInPictureRendererRegistry.register(context -> new Renderer());
        //?} else
        /*PictureInPictureRendererRegistry.register(context -> new Renderer(context.bufferSource()));*/
    }

    /**
     * How the figure stands now.
     *
     * @param size  units per block
     * @param yaw   turn of the body, degrees; {@code headYaw} and {@code headPitch} are relative to it
     * @param time  ticks for the breathing of the arms
     * @param raise -1 the left arm comes forward, 1 the right one, 0 neither
     * @param cape  angle of the cape away from the back, degrees
     * @param shown skin layers to draw
     */
    public record Look(float cx, float centerY, float size, float yaw, float headYaw, float headPitch, float time, float raise, float cape,
                       Predicate<PlayerModelPart> shown) {
    }

    private PlayerModel model(boolean thin) {
        Minecraft client = Minecraft.getInstance();
        if (thin) {
            if (slim == null) {
                slim = new PlayerModel(client.getEntityModels().bakeLayer(ModelLayers.PLAYER_SLIM), true);
            }
            return slim;
        }
        if (wide == null) {
            wide = new PlayerModel(client.getEntityModels().bakeLayer(ModelLayers.PLAYER), false);
        }
        return wide;
    }

    /** {@code cape} is its texture, or null for none. */
    public void draw(GuiGraphics context, Look look, Identifier skin, boolean thin, Identifier cape) {
        Matrix3x2f m = new Matrix3x2f(context.pose());
        float x = m.m00 * look.cx() + m.m20;
        float y = m.m11 * look.centerY() + m.m21;
        float size = m.m11 * look.size();
        int x0 = Mth.floor(x - HALF_WIDTH * size);
        int y0 = Mth.floor(y - HALF_HEIGHT * size);
        int x1 = Mth.ceil(x + HALF_WIDTH * size);
        int y1 = Mth.ceil(y + HALF_HEIGHT * size);
        if (x1 <= x0 || y1 <= y0) {
            return;
        }
        ScreenRectangle clip = context.scissorStack.peek();
        context.guiRenderState.addPicturesInPictureState(new Picture(this, look, skin, thin, cape,
                (x - (x0 + x1) / 2f) / size, (y - (y0 + y1) / 2f) / size, x0, y0, x1, y1, size, clip,
                PictureInPictureRenderState.getBounds(x0, y0, x1, y1, clip)));
    }

    /** {@code dx, dy}: the centre of the figure from the centre of the picture, in blocks. */
    private record Picture(PlayerFigure figure, Look look, Identifier skin, boolean thin, Identifier cape, float dx, float dy,
                           int x0, int y0, int x1, int y1, float scale, ScreenRectangle scissorArea,
                           ScreenRectangle bounds) implements PictureInPictureRenderState {
    }

    /** Takes the parts of the figure: since 26.2 the game wants their vertices later, before it at once. */
    private interface Shapes {
        void add(PoseStack at, RenderType layer, SubmitNodeCollector.CustomGeometryRenderer shape);
    }

    private static final class Renderer extends PictureInPictureRenderer<Picture> {
        private GpuBuffer studio;

        //? if <26.2 {
        /*Renderer(net.minecraft.client.renderer.MultiBufferSource.BufferSource consumers) {
            super(consumers);
        }
        *///?}

        @Override
        public Class<Picture> getRenderStateClass() {
            return Picture.class;
        }

        @Override
        protected String getTextureLabel() {
            return "phase player figure";
        }

        @Override
        protected float getTranslateY(int height, int guiScale) {
            return height / 2f;
        }

        @Override
        //? if >=26.2 {
        protected void renderToTexture(Picture p, PoseStack m, SubmitNodeCollector collector) {
            Shapes shapes = collector::submitCustomGeometry;
        //?} else {
        /*protected void renderToTexture(Picture p, PoseStack m) {
            Shapes shapes = (at, layer, shape) -> {
                shape.render(at.last(), bufferSource.getBuffer(layer));
                bufferSource.endBatch(layer);
            };
        *///?}
            m.translate(p.dx(), p.dy(), 0f);
            m.translate(0f, 0.9f, 0f);
            m.mulPose(new Quaternionf().rotateZ((float) Math.PI));
            m.mulPose(new Quaternionf().rotateX((float) Math.toRadians(-6f)));
            studioLight();
            p.figure().submit(m, shapes, p);
        }

        /**
         * Soft studio light: a key from the upper left and a fill from the right, both from the front, so the skin reads
         * bright and round instead of the dark, flat inventory look.
         */
        private void studioLight() {
            if (studio == null) {
                try (MemoryStack stack = MemoryStack.stackPush()) {
                    studio = RenderSystem.getDevice().createBuffer(() -> "Phase figure light", GpuBuffer.USAGE_UNIFORM,
                            Std140Builder.onStack(stack, Lighting.UBO_SIZE).putVec3(KEY_LIGHT).putVec3(FILL_LIGHT).get());
                }
            }
            RenderSystem.setShaderLights(studio.slice());
        }

        @Override
        public void close() {
            super.close();
            if (studio != null) {
                studio.close();
                studio = null;
            }
        }
    }

    /** The game takes the shapes now and their vertices later, when another figure may have moved the same model: so it is posed there. */
    private void submit(PoseStack m, Shapes shapes, Picture p) {
        Look look = p.look();
        m.mulPose(Axis.YP.rotationDegrees(180f - (180f + look.yaw())));
        m.scale(-1f, -1f, 1f);
        m.scale(0.9375f, 0.9375f, 0.9375f);
        m.translate(0f, -1.501f, 0f);
        int light = 0xF000F0;
        shapes.add(m, RenderTypes.entityTranslucent(p.skin()), (at, out) -> {
            PlayerModel model = model(p.thin());
            pose(model, look);
            model.renderToBuffer(stack(at), out, light, OverlayTexture.NO_OVERLAY, -1);
        });
        if (p.cape() != null && look.shown().test(PlayerModelPart.CAPE)) {
            shapes.add(m, RenderTypes.entitySolid(p.cape()), (at, out) -> {
                if (capeModel == null) {
                    capeModel = new PlayerCapeModel(Minecraft.getInstance().getEntityModels().bakeLayer(ModelLayers.PLAYER_CAPE));
                }
                ModelPart part = capeModel.body.getChild("cape");
                part.resetPose();
                // the part already looks backwards, so the angle is taken in the frame before that turn
                part.rotateBy(new Quaternionf().rotateY((float) -Math.PI).rotateX((float) Math.toRadians(look.cape())).rotateY((float) Math.PI));
                capeModel.renderToBuffer(stack(at), out, light, OverlayTexture.NO_OVERLAY, -1);
            });
        }
    }

    private static PoseStack stack(PoseStack.Pose at) {
        PoseStack m = new PoseStack();
        m.last().set(at);
        return m;
    }

    private static void pose(PlayerModel model, Look look) {
        // the second layer of the skin hangs on the parts themselves and follows them
        model.head.resetPose();
        model.head.yRot = (float) Math.toRadians(look.headYaw());
        model.head.xRot = (float) Math.toRadians(look.headPitch());
        model.body.resetPose();
        model.rightArm.resetPose();
        model.leftArm.resetPose();
        model.rightLeg.resetPose();
        model.leftLeg.resetPose();
        float bob = Mth.cos(look.time() * 0.09f) * 0.05f + 0.05f;
        float swing = Mth.sin(look.time() * 0.067f) * 0.05f;
        model.rightArm.zRot += bob;
        model.leftArm.zRot -= bob;
        model.rightArm.xRot += swing;
        model.leftArm.xRot -= swing;
        float right = Math.max(0f, look.raise());
        float left = Math.max(0f, -look.raise());
        model.rightArm.xRot -= 0.42f * right;
        model.rightArm.yRot -= 0.12f * right;
        model.leftArm.xRot -= 0.42f * left;
        model.leftArm.yRot += 0.12f * left;
        Predicate<PlayerModelPart> shown = look.shown();
        model.hat.visible = shown.test(PlayerModelPart.HAT);
        model.jacket.visible = shown.test(PlayerModelPart.JACKET);
        model.leftSleeve.visible = shown.test(PlayerModelPart.LEFT_SLEEVE);
        model.rightSleeve.visible = shown.test(PlayerModelPart.RIGHT_SLEEVE);
        model.leftPants.visible = shown.test(PlayerModelPart.LEFT_PANTS_LEG);
        model.rightPants.visible = shown.test(PlayerModelPart.RIGHT_PANTS_LEG);
    }
}
