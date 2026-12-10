package dev.phasecore.visual;

import dev.phasecore.Features;
import dev.phasecore.combat.ParticlePool;
import dev.phasecore.combat.ShadowPass;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.Motion;
import dev.phasecore.ui.core.ThemeAccent;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Vector3f;

import java.util.SplittableRandom;

/**
 * «Частицы вокруг»: soft motes drifting around the player — moon dust, warm fireflies at night, snow or ash. At most
 * {@link AmbientField#MAX} at once, flat shapes facing the camera, tested against depth, never in a shadow pass; with
 * the game paused they stand still. Only the picture: the world knows nothing of them.
 */
public final class Ambient extends Module {
    public static final int DUST = 0;
    public static final int FIREFLY = 1;
    public static final int SNOW = 2;
    public static final int ASH = 3;
    private static final int RING = 8;
    private static final float[] RING_COS = new float[RING + 1];
    private static final float[] RING_SIN = new float[RING + 1];

    static {
        for (int i = 0; i <= RING; i++) {
            RING_COS[i] = (float) Math.cos(2 * Math.PI * i / RING);
            RING_SIN[i] = (float) Math.sin(2 * Math.PI * i / RING);
        }
    }

    private final ChoiceSetting kind = add(new ChoiceSetting("amb_kind", "dust", "dust", "fireflies", "snow", "ash"));
    private final FloatSetting density = add(new FloatSetting("amb_density", 0.5f, 0.1f, 1f, 0.05f, FloatSetting.Format.PERCENT));
    private final FloatSetting radius = add(new FloatSetting("amb_radius", 8f, 4f, 16f, 1f, FloatSetting.Format.INTEGER));

    private final AmbientField field = new AmbientField();
    private final SplittableRandom random = new SplittableRandom();
    private final BlockPos.Mutable at = new BlockPos.Mutable();
    private final Vector3f right = new Vector3f();
    private final Vector3f up = new Vector3f();
    private int shown = -1;
    private double cx;
    private double cy;
    private double cz;

    public Ambient() {
        super(ModuleIds.AMBIENT, ModuleCategory.WORLD, false);
    }

    public static void register() {
        WorldRenderEvents.AFTER_ENTITIES.register(context -> {
            if (Features.ambient != null && !ShadowPass.active()) {
                Features.ambient.world(context);
            }
        });
    }

    @Override
    protected void onDisable() {
        field.clear();
    }

    public int kindIndex() {
        return switch (kind.get()) {
            case "fireflies" -> FIREFLY;
            case "snow" -> SNOW;
            case "ash" -> ASH;
            default -> DUST;
        };
    }

    public float density() {
        return density.value();
    }

    /** Average life of a mote of this kind, seconds. */
    private static float life(int k) {
        return switch (k) {
            case FIREFLY -> 5.5f;
            case SNOW, ASH -> 7.5f;
            default -> 6.5f;
        };
    }

    /** Fireflies come out between dusk and dawn of the time the player sees. */
    private static boolean night(ClientWorld world) {
        long t = Math.floorMod(world.getTimeOfDay(), 24000L);
        return t >= 12600L && t <= 23400L;
    }

    private void world(WorldRenderContext context) {
        if (!isActive() || !(context.consumers() instanceof VertexConsumerProvider.Immediate consumers) || context.matrixStack() == null) {
            return;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        ClientWorld world = client.world;
        if (world == null || client.player == null) {
            return;
        }
        boolean paused = client.isPaused();
        float dt = Motion.frameSeconds();
        field.advance(dt, paused);
        int k = kindIndex();
        if (k != shown) {
            field.clear();
            shown = k;
        }
        Vec3d cam = context.camera().getPos();
        if (!paused) {
            int wanted = AmbientField.wanted(density.value());
            if (k == FIREFLY) {
                wanted = night(world) ? wanted / 2 : 0;
            }
            int n = field.due(dt, wanted, life(k));
            for (int i = 0; i < n; i++) {
                spawn(world, cam, k);
            }
        }
        double now = field.now();
        ParticlePool pool = field.pool;
        if (pool.live(now) == 0) {
            return;
        }
        right.set(1f, 0f, 0f).rotate(context.camera().getRotation());
        up.set(0f, 1f, 0f).rotate(context.camera().getRotation());
        MatrixStack.Entry e = context.matrixStack().peek();
        VertexConsumer v = consumers.getBuffer(WorldLayers.QUADS);
        float far = radius.value() * 1.8f;
        boolean still = Motion.reduced();
        for (int i = 0; i < pool.capacity(); i++) {
            if (!pool.alive(i, now)) {
                continue;
            }
            float p = pool.progress(i, now);
            float age = (float) ((now - pool.born(i)) / 1000.0);
            float seed = pool.seed(i);
            double t = still ? pool.born(i) : now;
            cx = pool.x(i, t) - cam.x;
            cy = pool.y(i, t) - cam.y;
            cz = pool.z(i, t) - cam.z;
            if (cx * cx + cy * cy + cz * cz > far * far) {
                continue;
            }
            int kindOf = pool.kind(i);
            if (!still && (kindOf == SNOW || kindOf == ASH)) {
                cx += 0.22f * MathHelper.sin(age * 1.1f + seed * 6.3f);
                cz += 0.22f * MathHelper.cos(age * 0.9f + seed * 4.1f);
            } else if (!still && kindOf == FIREFLY) {
                cx += 0.35f * MathHelper.sin(age * 0.8f + seed * 9f);
                cy += 0.2f * MathHelper.sin(age * 1.3f + seed * 5f);
                cz += 0.35f * MathHelper.cos(age * 0.7f + seed * 7f);
            }
            float fade = Math.min(1f, p / 0.15f) * (p < 0.7f ? 1f : 1f - (p - 0.7f) / 0.3f);
            if (kindOf == FIREFLY) {
                fade *= still ? 0.8f : 0.45f + 0.55f * (0.5f + 0.5f * MathHelper.sin(age * 3.1f + seed * 11f));
            }
            int color = Colors.fade(pool.color(i), fade);
            float size = pool.size(i);
            if (kindOf == ASH) {
                flake(v, e, size, still ? seed * 6f : age * (1.2f + seed) + seed * 6f, color);
            } else {
                dot(v, e, size, color);
            }
        }
        consumers.draw(WorldLayers.QUADS);
    }

    private void spawn(ClientWorld world, Vec3d cam, int k) {
        float r = radius.value();
        double a = random.nextDouble() * Math.PI * 2;
        double d = Math.sqrt(random.nextDouble()) * r;
        double x = cam.x + Math.cos(a) * d;
        double z = cam.z + Math.sin(a) * d;
        double y = switch (k) {
            case SNOW -> cam.y + 2.0 + random.nextDouble() * r * 0.5;
            case ASH -> cam.y - 1.0 + random.nextDouble() * r * 0.6;
            case FIREFLY -> cam.y - 1.8 + random.nextDouble() * 3.6;
            default -> cam.y - 2.5 + random.nextDouble() * 5.5;
        };
        at.set(x, y, z);
        if (!world.getBlockState(at).isAir()) {
            return;
        }
        // snow and ash fall from the sky, so not in caves or under a roof
        if ((k == SNOW || k == ASH) && !world.isSkyVisible(at)) {
            return;
        }
        float seed = (float) random.nextDouble();
        float lifeMs = life(k) * (0.75f + 0.5f * seed) * 1000f;
        double now = field.now();
        switch (k) {
            case FIREFLY -> field.pool.spawn(now, x, y, z, drift(0.18f), drift(0.06f), drift(0.18f), 0f, 0f, lifeMs,
                    0.035f + 0.015f * seed, FIREFLY, Colors.withAlpha(Colors.lerp(Colors.SUN, Colors.MOONLIGHT, 0.3f), 0.9f), seed);
            case SNOW -> field.pool.spawn(now, x, y, z, drift(0.12f), -(0.7f + 0.4f * seed), drift(0.12f), 0f, 0f, lifeMs,
                    0.03f + 0.022f * seed, SNOW, Colors.withAlpha(0xFFF4F2EC, 0.85f), seed);
            case ASH -> {
                boolean ember = random.nextInt(10) == 0;
                int c = ember ? Colors.withAlpha(Colors.lerp(Colors.SUN, Colors.CORAL, 0.35f), 0.85f)
                        : Colors.withAlpha(Colors.lerp(Colors.ASH, Colors.DUST, seed), 0.75f);
                field.pool.spawn(now, x, y, z, drift(0.2f), -(0.15f + 0.2f * seed), drift(0.2f), 0f, 0f, lifeMs,
                        0.028f + 0.02f * seed, ASH, c, seed);
            }
            default -> field.pool.spawn(now, x, y, z, drift(0.1f), 0.02f + 0.06f * seed, drift(0.1f), 0f, 0f, lifeMs,
                    0.018f + 0.016f * seed, DUST, Colors.withAlpha(Colors.lerp(Colors.BONE, ThemeAccent.current(), 0.3f), 0.6f), seed);
        }
    }

    private float drift(float max) {
        return (float) (random.nextDouble() * 2 - 1) * max;
    }

    private void put(VertexConsumer v, MatrixStack.Entry e, float u, float w, int color) {
        v.vertex(e, (float) (cx + right.x * u + up.x * w), (float) (cy + right.y * u + up.y * w),
                (float) (cz + right.z * u + up.z * w)).color(color);
    }

    /** A soft round mote: full in the middle, clear at the edge. */
    private void dot(VertexConsumer v, MatrixStack.Entry e, float r, int color) {
        int clear = color & 0x00FFFFFF;
        for (int s = 0; s < RING; s++) {
            put(v, e, 0f, 0f, color);
            put(v, e, RING_COS[s] * r, RING_SIN[s] * r, clear);
            put(v, e, RING_COS[s + 1] * r, RING_SIN[s + 1] * r, clear);
            put(v, e, 0f, 0f, color);
        }
    }

    /** A small tumbling flake split by a terminator: a lit half and a night half. */
    private void flake(VertexConsumer v, MatrixStack.Entry e, float r, float angle, int color) {
        float c = MathHelper.cos(angle);
        float s = MathHelper.sin(angle);
        float h = r * (0.55f + 0.45f * Math.abs(MathHelper.cos(angle * 0.7f)));
        int night = (Colors.lerp(color, Colors.NIGHT, 0.5f) & 0x00FFFFFF) | (color & 0xFF000000);
        // corners of a diamond: top, right, bottom, left in the flake's own turn
        float tx = -s * h, ty = c * h;
        float rx = c * r * 0.7f, ry = s * r * 0.7f;
        put(v, e, tx, ty, color);
        put(v, e, rx, ry, color);
        put(v, e, -tx, -ty, color);
        put(v, e, 0f, 0f, color);
        put(v, e, tx, ty, night);
        put(v, e, 0f, 0f, night);
        put(v, e, -tx, -ty, night);
        put(v, e, -rx, -ry, night);
    }
}
