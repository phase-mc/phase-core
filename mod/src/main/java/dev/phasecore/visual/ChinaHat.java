package dev.phasecore.visual;

import dev.phasecore.Features;
import dev.phasecore.combat.ShadowPass;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ColorSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.ui.core.Colors;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;

/**
 * «Шляпа»: a shallow cone over the head that follows its turn and tilt. Lit from the side like the moon: the side that
 * faces the fixed light is bright, the other one sinks into the night colour, and a thin rim of the accent runs along
 * the brim, warmer where the light falls. Seen only by the player, on friends if asked; never through walls.
 * Under a shader pack the fill and the rim keep at least 85% opacity, or a bright sky would wash the hat out, and the hat
 * also writes its depth, or the pack would lay clouds and distance fog over it.
 */
public final class ChinaHat extends Module {
    private static final int SEG = WorldLayers.SEGMENTS;
    /** Height of the neck pivot over the feet, standing and sneaking (the model's 24 px at its 0.9375 scale). */
    private static final float NECK = 1.40625f;
    private static final float NECK_SNEAK = 1.16f;
    /** From the neck to the top of the head. */
    private static final float HEAD = 0.47f;
    /** Brim radius, cone height and the drop of the brim below the top of the head, at size 1. */
    public static final float RADIUS = 0.62f;
    public static final float HEIGHT = 0.26f;
    private static final float DROP = 0.04f;
    private static final float RIM = 0.035f;

    private final ColorSetting color = add(ColorSetting.themed("hat_color", ColorSetting.THEME));
    private final FloatSetting opacity = add(new FloatSetting("hat_opacity", 0.55f, 0.15f, 0.9f, 0.05f, FloatSetting.Format.PERCENT));
    private final FloatSetting size = add(new FloatSetting("hat_size", 1f, 0.6f, 1.6f, 0.1f, FloatSetting.Format.MULTIPLIER));
    private final BoolSetting firstPerson = add(new BoolSetting("hat_first_person", false));
    private final BoolSetting friends = add(new BoolSetting("hat_friends", false));
    private final BoolSetting hideHud = add(new BoolSetting("hat_hide_hud", false));

    private final Quaternionf turn = new Quaternionf();
    private final Vector3f normal = new Vector3f();
    private final int[] fill = new int[SEG + 1];
    private final int[] rim = new int[SEG + 1];

    public ChinaHat() {
        super(ModuleIds.CHINA_HAT, ModuleCategory.CHARACTER, false);
    }

    public static void register() {
        WorldRenderEvents.AFTER_ENTITIES.register(context -> {
            if (Features.on(Features.chinaHat) && !ShadowPass.active()) {
                Features.chinaHat.world(context);
            }
        });
    }

    public int color() {
        return color.argb();
    }

    public float opacity() {
        return opacity.value();
    }

    public float size() {
        return size.value();
    }

    private void world(WorldRenderContext context) {
        if (!(context.consumers() instanceof VertexConsumerProvider.Immediate consumers) || context.matrixStack() == null) {
            return;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null || client.player == null || hideHud.on() && client.options.hudHidden) {
            return;
        }
        hats(context, consumers, client, WorldLayers.QUADS);
        if (ShadowPass.shaderPackInUse()) {
            // after all the colour, so the far side of the cone still shows through the near one
            hats(context, consumers, client, WorldLayers.QUADS_DEPTH);
        }
    }

    private void hats(WorldRenderContext context, VertexConsumerProvider.Immediate consumers, MinecraftClient client,
                      RenderLayer layer) {
        Camera camera = context.camera();
        float delta = context.tickCounter().getTickDelta(false);
        boolean friendsToo = friends.on() && Features.on(Features.friends);
        List<AbstractClientPlayerEntity> players = client.world.getPlayers();
        VertexConsumer v = null;
        for (int i = 0; i < players.size(); i++) {
            AbstractClientPlayerEntity p = players.get(i);
            boolean self = p == client.player;
            if (!self && !(friendsToo && Features.friends.isFriend(p)) || !shows(client, camera, p, self)) {
                continue;
            }
            if (v == null) {
                v = consumers.getBuffer(layer);
            }
            draw(v, context.matrixStack(), camera.getPos(), p, delta);
        }
        if (v != null) {
            consumers.draw(layer);
        }
    }

    private boolean shows(MinecraftClient client, Camera camera, AbstractClientPlayerEntity p, boolean self) {
        if (self ? p.isInvisible() : p.isInvisibleTo(client.player)) {
            return false;
        }
        // lying, swimming, gliding or asleep the head is not upright; a hat would float beside it
        if (p.isSpectator() || p.isInSwimmingPose() || p.isFallFlying() || p.isSleeping()) {
            return false;
        }
        return firstPerson.on() || camera.isThirdPerson() || camera.getFocusedEntity() != p;
    }

    private void draw(VertexConsumer v, MatrixStack m, Vec3d cam, AbstractClientPlayerEntity p, float delta) {
        float scale = p.getScale();
        double x = MathHelper.lerp(delta, p.lastRenderX, p.getX());
        double y = MathHelper.lerp(delta, p.lastRenderY, p.getY());
        double z = MathHelper.lerp(delta, p.lastRenderZ, p.getZ());
        float yaw = MathHelper.lerpAngleDegrees(delta, p.prevHeadYaw, p.headYaw);
        float pitch = p.getPitch(delta);
        float neck = (p.isInSneakingPose() ? NECK_SNEAK : NECK) * scale;
        turn.rotationY(-yaw * MathHelper.RADIANS_PER_DEGREE).rotateX(pitch * MathHelper.RADIANS_PER_DEGREE);
        m.push();
        m.translate(x - cam.x, y + neck - cam.y, z - cam.z);
        m.multiply(turn);
        m.translate(0f, HEAD * scale, 0f);
        cone(v, m.peek(), size.value() * scale);
        m.pop();
    }

    /** The cone in the head's frame: the brim at the top of the head, the tip above it. */
    private void cone(VertexConsumer v, MatrixStack.Entry e, float k) {
        int accent = color.argb();
        float a = opacity.value();
        if (ShadowPass.shaderPackInUse()) {
            a = Math.max(a, 0.85f);
        }
        float r = RADIUS * k;
        float h = HEIGHT * k;
        float y0 = -DROP * k;
        float len = (float) Math.sqrt(h * h + r * r);
        for (int s = 0; s <= SEG; s++) {
            float c = WorldLayers.COS[s];
            float sn = WorldLayers.SIN[s];
            normal.set(c * h / len, r / len, sn * h / len).rotate(turn);
            float lit = MoonLight.lit(normal.x, normal.y, normal.z);
            fill[s] = Colors.withAlpha(MoonLight.shade(accent, lit), a * (0.62f + 0.38f * lit));
            rim[s] = Colors.withAlpha(TargetMarks.edge(accent, 0.2f + 0.5f * lit), Math.min(1f, a + 0.35f) * (0.4f + 0.6f * lit));
        }
        int tip = Colors.withAlpha(MoonLight.shade(accent, 0.55f), a * 0.85f);
        float ty = y0 + h;
        for (int s = 0; s < SEG; s++) {
            float x0 = WorldLayers.COS[s] * r;
            float z0 = WorldLayers.SIN[s] * r;
            float x1 = WorldLayers.COS[s + 1] * r;
            float z1 = WorldLayers.SIN[s + 1] * r;
            v.vertex(e, 0f, ty, 0f).color(tip);
            v.vertex(e, x0, y0, z0).color(fill[s]);
            v.vertex(e, x1, y0, z1).color(fill[s + 1]);
            v.vertex(e, 0f, ty, 0f).color(tip);
        }
        // the brim: a thin flat band just outside the cone, sloping on with it
        float ro = r + RIM * k;
        float yo = y0 - RIM * k * h / r;
        for (int s = 0; s < SEG; s++) {
            float c0 = WorldLayers.COS[s];
            float s0 = WorldLayers.SIN[s];
            float c1 = WorldLayers.COS[s + 1];
            float s1 = WorldLayers.SIN[s + 1];
            v.vertex(e, c0 * r, y0, s0 * r).color(rim[s]);
            v.vertex(e, c0 * ro, yo, s0 * ro).color(rim[s]);
            v.vertex(e, c1 * ro, yo, s1 * ro).color(rim[s + 1]);
            v.vertex(e, c1 * r, y0, s1 * r).color(rim[s + 1]);
        }
    }
}
