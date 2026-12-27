package dev.phasecore.visual;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.phasecore.Features;
import dev.phasecore.combat.ShadowPass;
import dev.phasecore.compat.GameCompat;
import dev.phasecore.compat.WorldDraw;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.module.setting.ColorSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.Motion;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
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
    private final Quaternionf flat = new Quaternionf().rotationX(Mth.HALF_PI);
    private boolean wasOnGround = true;
    private int air;
    private double groundY;

    public JumpCircles() {
        super(ModuleIds.JUMP_CIRCLES, ModuleCategory.CHARACTER, false);
    }

    public static void register() {
        WorldDraw.afterEntities(context -> {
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

    public void tick(Minecraft client) {
        LocalPlayer p = client.player;
        if (!isActive() || p == null) {
            wasOnGround = true;
            air = 0;
            return;
        }
        boolean ground = p.onGround();
        boolean free = !p.isPassenger() && !p.onClimbable() && !p.isInWater() && !p.isInLava() && !p.getAbilities().flying
                && !p.isSpectator() && !p.isInvisible();
        double now = Motion.millis();
        if (free && wasOnGround && !ground && p.getDeltaMovement().y > 0.2 && onJump()) {
            pool.spawn(p.xo, groundY, p.zo, now);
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

    private void world(WorldDraw.Frame context) {
        double now = Motion.millis();
        if (!isActive() || pool.live(now) == 0) {
            return;
        }
        Vec3 cam = GameCompat.position(context.camera());
        PoseStack m = context.matrices();
        VertexConsumer v = context.consumers().getBuffer(WorldLayers.QUADS);
        int accent = color.argb();
        float k = size.value();
        int lead = Math.floorMod(Math.round(MoonLight.azimuth() / Mth.TWO_PI * WorldLayers.SEGMENTS) + 7, WorldLayers.SEGMENTS);
        for (int i = 0; i < pool.capacity(); i++) {
            if (!pool.alive(i, now)) {
                continue;
            }
            float p = pool.progress(i, now);
            float grow = Motion.reduced() ? 1f : CirclePool.grow(p);
            float r = RADIUS * k * (0.18f + 0.82f * grow);
            float thick = 0.07f * k * (1f - 0.45f * grow);
            float alpha = CirclePool.fade(p);
            m.pushPose();
            m.translate(pool.x(i) - cam.x, pool.y(i) + 0.02 - cam.y, pool.z(i) - cam.z);
            m.mulPose(flat);
            if (arc.on()) {
                TargetMarks.orbit(v, m.last(), r, thick, lead, alpha, accent);
            } else {
                ring(v, m.last(), r, thick, alpha, accent);
            }
            m.popPose();
        }
        context.consumers().endBatch(WorldLayers.QUADS);
    }

    /** A thin ring, brighter and warmer on the side that faces the light. */
    static void ring(VertexConsumer v, PoseStack.Pose e, float r, float thick, float alpha, int accent) {
        float az = MoonLight.azimuth();
        for (int s = 0; s < WorldLayers.SEGMENTS; s++) {
            int c0 = shade(s, az, alpha, accent);
            int c1 = shade(s + 1, az, alpha, accent);
            v.addVertex(e, WorldLayers.COS[s] * (r - thick), WorldLayers.SIN[s] * (r - thick), 0f).setColor(c0);
            v.addVertex(e, WorldLayers.COS[s] * r, WorldLayers.SIN[s] * r, 0f).setColor(c0);
            v.addVertex(e, WorldLayers.COS[s + 1] * r, WorldLayers.SIN[s + 1] * r, 0f).setColor(c1);
            v.addVertex(e, WorldLayers.COS[s + 1] * (r - thick), WorldLayers.SIN[s + 1] * (r - thick), 0f).setColor(c1);
        }
    }

    private static int shade(int s, float az, float alpha, int accent) {
        float a = Mth.TWO_PI * s / WorldLayers.SEGMENTS;
        float lit = MoonLight.terminator(Mth.cos(a - az));
        return Colors.withAlpha(MoonLight.shade(accent, 0.25f + 0.75f * lit), alpha * (0.45f + 0.55f * lit));
    }
}
