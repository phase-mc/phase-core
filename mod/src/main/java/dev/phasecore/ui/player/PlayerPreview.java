package dev.phasecore.ui.player;

import dev.phasecore.ui.core.Anim;
import dev.phasecore.ui.core.Motion;
import dev.phasecore.ui.render.Gfx;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.DiffuseLighting;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.entity.model.EntityModelLayers;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerModelPart;
import net.minecraft.util.Arm;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import com.mojang.blaze3d.systems.RenderSystem;

import java.util.function.Predicate;

/**
 * A player model drawn straight from the model parts, so it works in the lobby without a world.
 * Drag to turn it: the shown yaw eases after the cursor and stops with it (no fling, no body inertia),
 * the head follows the cursor and the arms breathe gently. The cape hangs still on the back at a fixed
 * angle whatever the turn, so it never flares out or shakes while the model is spun.
 */
public final class PlayerPreview {
    private PlayerEntityModel<LivingEntity> wide;
    private PlayerEntityModel<LivingEntity> slim;
    /** Shown yaw offset; it eases toward {@link #target} so the turn is never jerky. */
    private float spin;
    private float target;
    private boolean dragging;
    private float headYaw;
    private float headPitch;
    private final float baseYaw;
    /** Skin layers shown (null: all of them, like the lobby). */
    private Predicate<PlayerModelPart> parts;
    private Arm mainArm = Arm.RIGHT;
    private final Anim armPose = Anim.move(0f, 420f);

    private static final Vector3f KEY_LIGHT = new Vector3f(-0.55f, -0.45f, 0.7f).normalize();
    private static final Vector3f FILL_LIGHT = new Vector3f(0.6f, -0.25f, 0.75f).normalize();

    /** Degrees per UI unit of drag. */
    private static final float SENSITIVITY = 0.75f;
    /** How fast the shown yaw catches up with the target, 1/s. */
    private static final float FOLLOW = 12f;
    /** Angle of the cape away from the back, degrees: constant, like a cape at rest. */
    public static final float CAPE_TILT = 8f;

    public PlayerPreview(float baseYaw) {
        this.baseYaw = baseYaw;
    }

    private PlayerEntityModel<LivingEntity> model(boolean thin) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (thin) {
            if (slim == null) {
                slim = new PlayerEntityModel<>(client.getEntityModelLoader().getModelPart(EntityModelLayers.PLAYER_SLIM), true);
            }
            return slim;
        }
        if (wide == null) {
            wide = new PlayerEntityModel<>(client.getEntityModelLoader().getModelPart(EntityModelLayers.PLAYER), false);
        }
        return wide;
    }

    /**
     * Shows the skin layers the way the game options have them, and the main hand slightly raised
     * (the arm eases over when the hand changes).
     */
    public void parts(Predicate<PlayerModelPart> visible, Arm main) {
        this.parts = visible;
        this.mainArm = main == null ? Arm.RIGHT : main;
    }

    private boolean shown(PlayerModelPart part) {
        return parts == null || parts.test(part);
    }

    public void beginDrag() {
        dragging = true;
    }

    /** Horizontal drag in UI units: the model turns the way the cursor moves, like the launcher viewer. */
    public void drag(float dx) {
        target += -dx * SENSITIVITY;
    }

    public void endDrag() {
        dragging = false;
    }

    public boolean dragging() {
        return dragging;
    }

    public void resetSpin() {
        target = 0f;
    }

    /** Cape angle for any spin speed and time: always {@link #CAPE_TILT}. */
    public static float capeTilt(float spinSpeed, float seconds) {
        return CAPE_TILT;
    }

    /**
     * Draws the player standing on {@code feetY}, {@code height} units tall.
     * Mouse coordinates use the same units, for the head look.
     */
    public void render(Gfx g, float cx, float feetY, float height, float mouseX, float mouseY,
                       Identifier skin, boolean thin, Identifier cape) {
        float dt = Math.min(0.1f, Motion.frameSeconds());
        if (Motion.reduced()) {
            spin = target;
        } else {
            spin += (target - spin) * (1f - (float) Math.exp(-dt * FOLLOW));
        }
        float size = height / 1.8f;
        float centerY = feetY - height / 2f;

        // head looks toward the cursor in screen space, within neck limits
        float headY = feetY - height * 0.86f;
        float wantYaw = (float) Math.toDegrees(Math.atan((cx - mouseX) / (height * 0.9f))) * 0.9f;
        float wantPitch = (float) Math.toDegrees(Math.atan((headY - mouseY) / (height * 0.9f))) * -0.6f;
        float rel = MathHelper.wrapDegrees(wantYaw - spin);
        rel = MathHelper.clamp(rel, -45f, 45f);
        if (Motion.reduced()) {
            rel = 0f;
            wantPitch = 0f;
        }
        float k = 1f - (float) Math.exp(-dt * 10f);
        headYaw += (rel - headYaw) * k;
        headPitch += (MathHelper.clamp(wantPitch, -25f, 25f) - headPitch) * k;

        PlayerEntityModel<LivingEntity> model = model(thin);
        pose(model);

        g.flush();
        MatrixStack m = g.ctx().getMatrices();
        m.push();
        m.translate(cx, centerY, 150f);
        m.scale(size, size, -size);
        m.translate(0f, 0.9f, 0f);
        m.multiply(new Quaternionf().rotateZ((float) Math.PI));
        m.multiply(new Quaternionf().rotateX((float) Math.toRadians(-6f)));
        // soft studio light: a key from the upper left and a fill from the right, both from the front,
        // so the skin reads bright and round instead of the dark, flat inventory look
        RenderSystem.setShaderLights(KEY_LIGHT, FILL_LIGHT);
        m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180f - (180f + baseYaw + spin)));
        m.scale(-1f, -1f, 1f);
        m.scale(0.9375f, 0.9375f, 0.9375f);
        m.translate(0f, -1.501f, 0f);
        int light = 0xF000F0;
        VertexConsumer body = g.ctx().getVertexConsumers().getBuffer(RenderLayer.getEntityTranslucent(skin));
        model.render(m, body, light, OverlayTexture.DEFAULT_UV, -1);
        if (cape != null && shown(PlayerModelPart.CAPE)) {
            m.push();
            m.translate(0f, 0f, 0.125f);
            m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(capeTilt(0f, 0f)));
            m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180f));
            VertexConsumer capeBuffer = g.ctx().getVertexConsumers().getBuffer(RenderLayer.getEntitySolid(cape));
            model.renderCape(m, capeBuffer, light, OverlayTexture.DEFAULT_UV);
            m.pop();
        }
        g.ctx().draw();
        m.pop();
        DiffuseLighting.enableGuiDepthLighting();
    }

    private void pose(PlayerEntityModel<LivingEntity> model) {
        float t = Motion.reduced() ? 0f : Motion.seconds() * 20f;
        // EntityModel starts as a child model; without an entity nobody resets it, so do it here
        model.child = false;
        model.riding = false;
        model.sneaking = false;
        model.handSwingProgress = 0f;
        model.setVisible(true);
        model.head.resetTransform();
        model.head.yaw = (float) Math.toRadians(headYaw);
        model.head.pitch = (float) Math.toRadians(headPitch);
        model.hat.copyTransform(model.head);
        model.body.resetTransform();
        model.rightArm.resetTransform();
        model.leftArm.resetTransform();
        model.rightLeg.resetTransform();
        model.leftLeg.resetTransform();
        float bob = MathHelper.cos(t * 0.09f) * 0.05f + 0.05f;
        float swing = MathHelper.sin(t * 0.067f) * 0.05f;
        model.rightArm.roll += bob;
        model.leftArm.roll -= bob;
        model.rightArm.pitch += swing;
        model.leftArm.pitch -= swing;
        if (parts != null) {
            // the raised main hand: the arm comes forward a little, like holding an item
            armPose.set(mainArm == Arm.LEFT ? -1f : 1f);
            float side = armPose.get();
            float right = Math.max(0f, side);
            float left = Math.max(0f, -side);
            model.rightArm.pitch -= 0.42f * right;
            model.rightArm.yaw -= 0.12f * right;
            model.leftArm.pitch -= 0.42f * left;
            model.leftArm.yaw += 0.12f * left;
        }
        model.leftPants.copyTransform(model.leftLeg);
        model.rightPants.copyTransform(model.rightLeg);
        model.leftSleeve.copyTransform(model.leftArm);
        model.rightSleeve.copyTransform(model.rightArm);
        model.jacket.copyTransform(model.body);
        if (parts != null) {
            model.hat.visible = shown(PlayerModelPart.HAT);
            model.jacket.visible = shown(PlayerModelPart.JACKET);
            model.leftSleeve.visible = shown(PlayerModelPart.LEFT_SLEEVE);
            model.rightSleeve.visible = shown(PlayerModelPart.RIGHT_SLEEVE);
            model.leftPants.visible = shown(PlayerModelPart.LEFT_PANTS_LEG);
            model.rightPants.visible = shown(PlayerModelPart.RIGHT_PANTS_LEG);
        }
    }
}
