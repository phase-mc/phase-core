package dev.phasecore.visual;

import dev.phasecore.combat.ParticlePool;
import dev.phasecore.combat.ShadowPass;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.Motion;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Vector3f;

/**
 * One light renderer for the particles of the hits and the totem: flat shapes facing the camera, tested against depth,
 * in the shared pool of at most {@link ParticlePool#MAX}. Nothing is allocated per frame; nothing is drawn in the
 * shadow pass of a shader mod.
 */
public final class MoonParticles {
    public static final int SHARD = 0;
    public static final int SPARK = 1;
    public static final int BUBBLE = 2;
    public static final int STAR = 3;

    public static final ParticlePool POOL = new ParticlePool(ParticlePool.MAX);

    /** The lit half of a moon, in seven steps from the top to the bottom. */
    private static final int ARC = 6;
    private static final float[] ARC_COS = new float[ARC + 1];
    private static final float[] ARC_SIN = new float[ARC + 1];
    private static final int RING = 12;
    private static final float[] RING_COS = new float[RING + 1];
    private static final float[] RING_SIN = new float[RING + 1];

    static {
        for (int i = 0; i <= ARC; i++) {
            double a = -Math.PI / 2 + Math.PI * i / ARC;
            ARC_COS[i] = (float) Math.cos(a);
            ARC_SIN[i] = (float) Math.sin(a);
        }
        for (int i = 0; i <= RING; i++) {
            double a = Math.PI * 2 * i / RING;
            RING_COS[i] = (float) Math.cos(a);
            RING_SIN[i] = (float) Math.sin(a);
        }
    }

    private static final Vector3f RIGHT = new Vector3f();
    private static final Vector3f UP = new Vector3f();
    private static double cx;
    private static double cy;
    private static double cz;
    private static float ax;
    private static float ay;
    private static float bx;
    private static float by;

    private MoonParticles() {
    }

    public static void register() {
        WorldRenderEvents.AFTER_ENTITIES.register(MoonParticles::world);
    }

    private static void world(WorldRenderContext context) {
        double now = Motion.millis();
        if (POOL.live(now) == 0 || ShadowPass.active() || !(context.consumers() instanceof VertexConsumerProvider.Immediate consumers)
                || context.matrixStack() == null) {
            return;
        }
        Vec3d camera = context.camera().getPos();
        RIGHT.set(1f, 0f, 0f).rotate(context.camera().getRotation());
        UP.set(0f, 1f, 0f).rotate(context.camera().getRotation());
        MatrixStack.Entry e = context.matrixStack().peek();
        VertexConsumer v = consumers.getBuffer(WorldLayers.QUADS);
        for (int i = 0; i < POOL.capacity(); i++) {
            if (!POOL.alive(i, now)) {
                continue;
            }
            float p = POOL.progress(i, now);
            float fade = Math.min(1f, p / 0.08f) * (p < 0.6f ? 1f : 1f - (p - 0.6f) / 0.4f);
            int color = Colors.withAlpha(POOL.color(i), Colors.alpha(POOL.color(i)) / 255f * fade);
            cx = POOL.x(i, now) - camera.x;
            cy = POOL.y(i, now) - camera.y;
            cz = POOL.z(i, now) - camera.z;
            float size = POOL.size(i);
            float seed = POOL.seed(i);
            float age = (float) ((now - POOL.born(i)) / 1000.0);
            switch (POOL.kind(i)) {
                case SPARK -> spark(v, e, i, now, size, color);
                case BUBBLE -> bubble(v, e, size, p, color);
                case STAR -> star(v, e, size * (0.8f + 0.25f * MathHelper.sin(age * 14f + seed * 6f)), seed, color);
                default -> shard(v, e, size, seed * MathHelper.TAU + age * (2f + 3f * seed), color);
            }
        }
        consumers.draw(WorldLayers.QUADS);
    }

    /** Sets the 2D frame of a shape: {@code a} is its local x axis, {@code b} its local y axis. */
    private static void frame(float angle) {
        float c = MathHelper.cos(angle);
        float s = MathHelper.sin(angle);
        ax = c;
        ay = s;
        bx = -s;
        by = c;
    }

    private static void put(VertexConsumer v, MatrixStack.Entry e, float u, float w, int color) {
        float px = u * ax + w * bx;
        float py = u * ay + w * by;
        v.vertex(e, (float) (cx + RIGHT.x * px + UP.x * py), (float) (cy + RIGHT.y * px + UP.y * py),
                (float) (cz + RIGHT.z * px + UP.z * py)).color(color);
    }

    /** A small crescent: the lit half of a moon between its edge and a bent terminator. */
    private static void shard(VertexConsumer v, MatrixStack.Entry e, float r, float angle, int color) {
        frame(angle);
        float k = 0.38f;
        for (int i = 0; i < ARC; i++) {
            put(v, e, ARC_COS[i] * r * k, ARC_SIN[i] * r, color);
            put(v, e, ARC_COS[i] * r, ARC_SIN[i] * r, color);
            put(v, e, ARC_COS[i + 1] * r, ARC_SIN[i + 1] * r, color);
            put(v, e, ARC_COS[i + 1] * r * k, ARC_SIN[i + 1] * r, color);
        }
    }

    /** A thin streak along the path on screen. */
    private static void spark(VertexConsumer v, MatrixStack.Entry e, int i, double now, float size, int color) {
        float sx = POOL.speedX(i, now);
        float sy = POOL.speedY(i, now);
        float sz = POOL.speedZ(i, now);
        float u = sx * RIGHT.x + sy * RIGHT.y + sz * RIGHT.z;
        float w = sx * UP.x + sy * UP.y + sz * UP.z;
        float len = MathHelper.sqrt(u * u + w * w);
        if (len < 1e-4f) {
            u = 1f;
            w = 0f;
            len = 1f;
        }
        ax = u / len;
        ay = w / len;
        bx = -ay;
        by = ax;
        float l = size * (0.9f + Math.min(2.2f, len * 0.6f));
        float t = size * 0.26f;
        put(v, e, l * 0.6f, 0f, color);
        put(v, e, 0f, t, Colors.withAlpha(color, Colors.alpha(color) / 255f * 0.7f));
        put(v, e, -l, 0f, Colors.withAlpha(color, 0f));
        put(v, e, 0f, -t, Colors.withAlpha(color, Colors.alpha(color) / 255f * 0.7f));
    }

    /** A soft ring that rises; in the last fifth of its life it widens, thins and is gone. */
    private static void bubble(VertexConsumer v, MatrixStack.Entry e, float size, float p, int color) {
        frame(0f);
        float pop = p < 0.8f ? 0f : (p - 0.8f) / 0.2f;
        float r = size * (0.7f + 0.4f * p) * (1f + 0.9f * pop);
        float t = size * 0.16f * (1f - 0.8f * pop);
        for (int s = 0; s < RING; s++) {
            put(v, e, RING_COS[s] * (r - t), RING_SIN[s] * (r - t), color);
            put(v, e, RING_COS[s] * r, RING_SIN[s] * r, color);
            put(v, e, RING_COS[s + 1] * r, RING_SIN[s + 1] * r, color);
            put(v, e, RING_COS[s + 1] * (r - t), RING_SIN[s + 1] * (r - t), color);
        }
    }

    /** Four thin rays: two long diamonds crossed. */
    private static void star(VertexConsumer v, MatrixStack.Entry e, float r, float seed, int color) {
        frame(seed * 0.8f);
        float t = r * 0.18f;
        put(v, e, 0f, r, color);
        put(v, e, t, 0f, color);
        put(v, e, 0f, -r, color);
        put(v, e, -t, 0f, color);
        put(v, e, r * 0.8f, 0f, color);
        put(v, e, 0f, -t, color);
        put(v, e, -r * 0.8f, 0f, color);
        put(v, e, 0f, t, color);
    }
}
