package dev.phasecore.compat;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
//? if >=1.21.4
/*import net.minecraft.client.model.PlayerCapeModel;*/
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
//? if >=1.21.4
/*import net.minecraft.client.model.geom.ModelPart;*/
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
//? if <1.21.4
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.PlayerModelPart;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.function.Predicate;

/** The player model in the GUI, drawn straight from its parts, so it needs neither a world nor an entity. */
public final class PlayerFigure {
    private static final Vector3f KEY_LIGHT = new Vector3f(-0.55f, -0.45f, 0.7f).normalize();
    private static final Vector3f FILL_LIGHT = new Vector3f(0.6f, -0.25f, 0.75f).normalize();

    private PlayerModel<LivingEntity> wide;
    private PlayerModel<LivingEntity> slim;
    //? if >=1.21.4
    /*private PlayerCapeModel<?> capeModel;*/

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

    private PlayerModel<LivingEntity> model(boolean thin) {
        Minecraft client = Minecraft.getInstance();
        if (thin) {
            if (slim == null) {
                slim = new PlayerModel<>(client.getEntityModels().bakeLayer(ModelLayers.PLAYER_SLIM), true);
            }
            return slim;
        }
        if (wide == null) {
            wide = new PlayerModel<>(client.getEntityModels().bakeLayer(ModelLayers.PLAYER), false);
        }
        return wide;
    }

    /** {@code cape} is its texture, or null for none. */
    public void draw(GuiGraphics context, Look look, ResourceLocation skin, boolean thin, ResourceLocation cape) {
        PlayerModel<LivingEntity> model = model(thin);
        pose(model, look);
        PoseStack m = context.pose();
        m.pushPose();
        m.translate(look.cx(), look.centerY(), 150f);
        m.scale(look.size(), look.size(), -look.size());
        m.translate(0f, 0.9f, 0f);
        m.mulPose(new Quaternionf().rotateZ((float) Math.PI));
        m.mulPose(new Quaternionf().rotateX((float) Math.toRadians(-6f)));
        // soft studio light: a key from the upper left and a fill from the right, both from the front,
        // so the skin reads bright and round instead of the dark, flat inventory look
        RenderSystem.setShaderLights(KEY_LIGHT, FILL_LIGHT);
        m.mulPose(Axis.YP.rotationDegrees(180f - (180f + look.yaw())));
        m.scale(-1f, -1f, 1f);
        m.scale(0.9375f, 0.9375f, 0.9375f);
        m.translate(0f, -1.501f, 0f);
        int light = 0xF000F0;
        VertexConsumer body = GuiShapes.source(context).getBuffer(RenderType.entityTranslucent(skin));
        //? if >=1.21.4 {
        /*model.renderToBuffer(m, body, light, OverlayTexture.NO_OVERLAY);
        *///?} else if >=1.21 {
        model.renderToBuffer(m, body, light, OverlayTexture.NO_OVERLAY, -1);
        //?} else
        /*model.renderToBuffer(m, body, light, OverlayTexture.NO_OVERLAY, 1f, 1f, 1f, 1f);*/
        if (cape != null && look.shown().test(PlayerModelPart.CAPE)) {
            VertexConsumer capeBuffer = GuiShapes.source(context).getBuffer(RenderType.entitySolid(cape));
            //? if >=1.21.4 {
            /*if (capeModel == null) {
                capeModel = new PlayerCapeModel<>(Minecraft.getInstance().getEntityModels().bakeLayer(ModelLayers.PLAYER_CAPE));
            }
            ModelPart part = capeModel.body.getChild("cape");
            part.resetPose();
            // the part already looks backwards, so the angle is taken in the frame before that turn
            part.rotateBy(new Quaternionf().rotateY((float) -Math.PI).rotateX((float) Math.toRadians(look.cape())).rotateY((float) Math.PI));
            capeModel.renderToBuffer(m, capeBuffer, light, OverlayTexture.NO_OVERLAY);
            *///?} else {
            m.pushPose();
            m.translate(0f, 0f, 0.125f);
            m.mulPose(Axis.XP.rotationDegrees(look.cape()));
            m.mulPose(Axis.YP.rotationDegrees(180f));
            model.renderCloak(m, capeBuffer, light, OverlayTexture.NO_OVERLAY);
            m.popPose();
            //?}
        }
        context.flush();
        m.popPose();
        Lighting.setupFor3DItems();
    }

    private static void pose(PlayerModel<LivingEntity> model, Look look) {
        //? if <1.21.4 {
        // EntityModel starts as a child model; without an entity nobody resets it, so do it here
        model.young = false;
        model.riding = false;
        model.crouching = false;
        model.attackTime = 0f;
        //?}
        model.setAllVisible(true);
        model.head.resetPose();
        model.head.yRot = (float) Math.toRadians(look.headYaw());
        model.head.xRot = (float) Math.toRadians(look.headPitch());
        //? if <1.21.4
        model.hat.copyFrom(model.head);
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
        // later the second layer of the skin hangs on the parts themselves and follows them
        //? if <1.21.4 {
        model.leftPants.copyFrom(model.leftLeg);
        model.rightPants.copyFrom(model.rightLeg);
        model.leftSleeve.copyFrom(model.leftArm);
        model.rightSleeve.copyFrom(model.rightArm);
        model.jacket.copyFrom(model.body);
        //?}
        Predicate<PlayerModelPart> shown = look.shown();
        model.hat.visible = shown.test(PlayerModelPart.HAT);
        model.jacket.visible = shown.test(PlayerModelPart.JACKET);
        model.leftSleeve.visible = shown.test(PlayerModelPart.LEFT_SLEEVE);
        model.rightSleeve.visible = shown.test(PlayerModelPart.RIGHT_SLEEVE);
        model.leftPants.visible = shown.test(PlayerModelPart.LEFT_PANTS_LEG);
        model.rightPants.visible = shown.test(PlayerModelPart.RIGHT_PANTS_LEG);
    }
}
