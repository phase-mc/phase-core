package dev.phasecore.visual;

import dev.phasecore.Features;
import dev.phasecore.combat.ShadowPass;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.module.setting.ColorSetting;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.Easing;
import dev.phasecore.ui.core.Motion;
import dev.phasecore.ui.render.Gfx;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.math.Vec3d;

import java.util.Arrays;

/**
 * Feedback for a hit of the player that the game has confirmed: a mark around the crosshair and a short ring of
 * light at the point of the hit (the sound lives in «Hit sounds»). Nothing is shown before the damage is real.
 */
public final class HitEffects extends Module {
    private static final int CONFIRM_TICKS = 12;
    private static final int POOL = 6;
    private static final double MARK_MS = 260;
    private static final double BURST_MS = 380;

    private final ColorSetting color = add(ColorSetting.themed("hit_fx_color", ColorSetting.THEME));
    private final BoolSetting mark = add(new BoolSetting("hit_fx_mark", true));
    private final ChoiceSetting burst = add(new ChoiceSetting("hit_fx_burst", "moon", "moon", "ring", "off"));

    private Entity pending;
    private int pendingTicks;
    private int hurtBefore;
    private Vec3d pendingAt = Vec3d.ZERO;
    private double markAt = -1e9;
    private boolean killed;

    private final double[] bx = new double[POOL];
    private final double[] by = new double[POOL];
    private final double[] bz = new double[POOL];
    private final double[] born = new double[POOL];
    private int next;

    public HitEffects() {
        super(ModuleIds.HIT_EFFECTS, ModuleCategory.COMBAT, false);
        Arrays.fill(born, -1e9);
    }

    @Override
    protected void onDisable() {
        pending = null;
    }

    public static void register() {
        WorldRenderEvents.AFTER_ENTITIES.register(context -> {
            if (Features.on(Features.hitEffects) && !ShadowPass.active()) {
                Features.hitEffects.world(context);
            }
        });
    }

    /** The player attacks; the effect waits for the game to confirm the damage. */
    public void attacked(MinecraftClient client, Entity target) {
        if (!isActive() || !(target instanceof LivingEntity living) || !living.isAlive()) {
            return;
        }
        pending = target;
        pendingTicks = CONFIRM_TICKS;
        hurtBefore = living.hurtTime;
        pendingAt = client.crosshairTarget instanceof EntityHitResult hit && hit.getEntity() == target
                ? hit.getPos() : target.getBoundingBox().getCenter();
    }

    public void tick(MinecraftClient client) {
        if (!(pending instanceof LivingEntity living)) {
            return;
        }
        if (confirmed(hurtBefore, living.hurtTime, living.isDead())) {
            boolean seen = client.player != null && !living.isInvisibleTo(client.player);
            killed = living.isDead();
            pending = null;
            show(client, seen);
        } else if (--pendingTicks <= 0 || living.isRemoved()) {
            pending = null;
        } else {
            hurtBefore = living.hurtTime;
        }
    }

    /** The hurt timer jumps up when damage arrives; between hits it only counts down. */
    static boolean confirmed(int before, int now, boolean dead) {
        return now > before || dead;
    }

    private void show(MinecraftClient client, boolean seen) {
        if (mark.on()) {
            markAt = Motion.millis();
        }
        if (seen && !burst.is("off")) {
            bx[next] = pendingAt.x;
            by[next] = pendingAt.y;
            bz[next] = pendingAt.z;
            born[next] = Motion.millis();
            next = (next + 1) % POOL;
        }
    }

    /** Four short strokes that open from the crosshair. */
    public void hud(DrawContext context, MinecraftClient client) {
        float t = (float) ((Motion.millis() - markAt) / MARK_MS);
        if (!mark.on() || t < 0f || t >= 1f) {
            return;
        }
        Gfx g = Gfx.begin(context, (float) client.getWindow().getScaleFactor());
        float cx = context.getScaledWindowWidth() / 2f;
        float cy = context.getScaledWindowHeight() / 2f;
        float out = Motion.reduced() ? 6f : 4.5f + 2.5f * Easing.house(t);
        float len = 3.5f;
        int c = Colors.withAlpha(killed ? Colors.DANGER : color.argb(), 1f - t * t);
        float w = Math.max(1f, g.px());
        for (int i = 0; i < 4; i++) {
            float sx = (i & 1) == 0 ? -0.7071f : 0.7071f;
            float sy = (i & 2) == 0 ? -0.7071f : 0.7071f;
            g.line(cx + sx * out, cy + sy * out, cx + sx * (out + len), cy + sy * (out + len), w, c);
        }
        g.flush();
    }

    private void world(WorldRenderContext context) {
        double now = Motion.millis();
        boolean any = false;
        for (double b : born) {
            any |= now - b < BURST_MS;
        }
        if (!any || burst.is("off") || !(context.consumers() instanceof VertexConsumerProvider.Immediate consumers)
                || context.matrixStack() == null) {
            return;
        }
        Vec3d camera = context.camera().getPos();
        VertexConsumer v = consumers.getBuffer(WorldLayers.QUADS);
        MatrixStack m = context.matrixStack();
        for (int i = 0; i < POOL; i++) {
            float t = (float) ((now - born[i]) / BURST_MS);
            if (t >= 1f) {
                continue;
            }
            float e = Motion.reduced() ? 0.6f : Easing.house(t);
            m.push();
            m.translate(bx[i] - camera.x, by[i] - camera.y, bz[i] - camera.z);
            m.multiply(context.camera().getRotation());
            boolean moon = burst.is("moon");
            WorldLayers.ring(v, m.peek(), 0.08f + 0.26f * e, 0.05f * (1f - t * 0.8f) * (moon ? 1f : 0.6f), moon,
                    Colors.withAlpha(color.argb(), (1f - t) * 0.9f));
            m.pop();
        }
        consumers.draw(WorldLayers.QUADS);
    }
}
