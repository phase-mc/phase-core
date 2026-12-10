package dev.phasecore.visual;

import dev.phasecore.Features;
import dev.phasecore.combat.ShadowPass;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.module.setting.ColorSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.Motion;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Quaternionf;

/**
 * «Круги прыжка»: a thin ring spreads on the ground where the player jumps or lands and fades out in about 0.6 s. The
 * ring is lit from the side like everything else; with the lit arc it carries the bright arc of the target orbit,
 * turned towards the light. At most {@link CirclePool#MAX} rings at once.
 */
public final class JumpCircles extends Module {
    /** Radius of a ring at size 1, blocks. */
    public static final float RADIUS = 1.1f;
    /** Air time before a landing counts, ticks: a step down a stair is not a landing. */
    private static final int AIR_TICKS = 4;

    private final ChoiceSetting when = add(new ChoiceSetting("jc_when", "both", "jump", "land", "both"));
    private final ColorSetting color = add(ColorSetting.themed("jc_color", ColorSetting.THEME));
    private final FloatSetting size = add(new FloatSetting("jc_size", 1f, 0.5f, 2f, 0.1f, FloatSetting.Format.MULTIPLIER));
    private final BoolSetting arc = add(new BoolSetting("jc_arc", false));

    private final CirclePool pool = new CirclePool();
    private final Quaternionf flat = new Quaternionf().rotationX(MathHelper.HALF_PI);
    private boolean wasOnGround = true;
    private int air;
    private double groundY;

    public JumpCircles() {
        super(ModuleIds.JUMP_CIRCLES, ModuleCategory.CHARACTER, false);
    }

    public static void register() {
        WorldRenderEvents.AFTER_ENTITIES.register(context -> {
            if (Features.jumpCircles != null && !ShadowPass.active()) {
                Features.jumpCircles.world(context);
            }
        });
    }

    @Override
    protected void onDisable() {
        pool.clear();
    }

    public int color() {
        return color.argb();
    }

    public float size() {
        return size.value();
    }

    public boolean arc() {
        return arc.on();
    }

    public boolean onJump() {
        return !when.is("land");
    }

    public boolean onLand() {
        return !when.is("jump");
    }

    public void tick(MinecraftClient client) {
        ClientPlayerEntity p = client.player;
        if (!isActive() || p == null) {
            wasOnGround = true;
            air = 0;
            return;
        }
        boolean ground = p.isOnGround();
        boolean free = !p.hasVehicle() && !p.isClimbing() && !p.isTouchingWater() && !p.isInLava() && !p.getAbilities().flying
                && !p.isSpectator() && !p.isInvisible();
        double now = Motion.millis();
        if (free && wasOnGround && !ground && p.getVelocity().y > 0.2 && onJump()) {
            pool.spawn(p.prevX, groundY, p.prevZ, now);
        }
        if (free && !wasOnGround && ground && air >= AIR_TICKS && onLand()) {
            pool.spawn(p.getX(), p.getY(), p.getZ(), now);
        }
        air = ground ? 0 : air + 1;
        if (ground) {
            groundY = p.getY();
        }
        wasOnGround = ground;
    }

    private void world(WorldRenderContext context) {
        double now = Motion.millis();
        if (!isActive() || pool.live(now) == 0 || !(context.consumers() instanceof VertexConsumerProvider.Immediate consumers)
                || context.matrixStack() == null) {
            return;
        }
        Vec3d cam = context.camera().getPos();
        MatrixStack m = context.matrixStack();
        VertexConsumer v = consumers.getBuffer(WorldLayers.QUADS);
        int accent = color.argb();
        float k = size.value();
        int lead = Math.floorMod(Math.round(MoonLight.azimuth() / MathHelper.TAU * WorldLayers.SEGMENTS) + 7, WorldLayers.SEGMENTS);
        for (int i = 0; i < pool.capacity(); i++) {
            if (!pool.alive(i, now)) {
                continue;
            }
            float p = pool.progress(i, now);
            float grow = Motion.reduced() ? 1f : CirclePool.grow(p);
            float r = RADIUS * k * (0.18f + 0.82f * grow);
            float thick = 0.07f * k * (1f - 0.45f * grow);
            float alpha = CirclePool.fade(p);
            m.push();
            m.translate(pool.x(i) - cam.x, pool.y(i) + 0.02 - cam.y, pool.z(i) - cam.z);
            m.multiply(flat);
            if (arc.on()) {
                TargetMarks.orbit(v, m.peek(), r, thick, lead, alpha, accent);
            } else {
                ring(v, m.peek(), r, thick, alpha, accent);
            }
            m.pop();
        }
        consumers.draw(WorldLayers.QUADS);
    }

    /** A thin ring, brighter and warmer on the side that faces the light. */
    static void ring(VertexConsumer v, MatrixStack.Entry e, float r, float thick, float alpha, int accent) {
        float az = MoonLight.azimuth();
        for (int s = 0; s < WorldLayers.SEGMENTS; s++) {
            int c0 = shade(s, az, alpha, accent);
            int c1 = shade(s + 1, az, alpha, accent);
            v.vertex(e, WorldLayers.COS[s] * (r - thick), WorldLayers.SIN[s] * (r - thick), 0f).color(c0);
            v.vertex(e, WorldLayers.COS[s] * r, WorldLayers.SIN[s] * r, 0f).color(c0);
            v.vertex(e, WorldLayers.COS[s + 1] * r, WorldLayers.SIN[s + 1] * r, 0f).color(c1);
            v.vertex(e, WorldLayers.COS[s + 1] * (r - thick), WorldLayers.SIN[s + 1] * (r - thick), 0f).color(c1);
        }
    }

    private static int shade(int s, float az, float alpha, int accent) {
        float a = MathHelper.TAU * s / WorldLayers.SEGMENTS;
        float lit = MoonLight.terminator(MathHelper.cos(a - az));
        return Colors.withAlpha(MoonLight.shade(accent, 0.25f + 0.75f * lit), alpha * (0.45f + 0.55f * lit));
    }
}
