package dev.phasecore.visual;

import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.module.setting.ColorSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.ui.core.Anim;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.render.Gfx;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.AttackIndicator;
import net.minecraft.entity.LivingEntity;
import net.minecraft.world.GameMode;

/**
 * Own crosshair in place of the vanilla one, drawn on whole physical pixels. The attack cooldown can grow
 * around it as a moon, which shows exactly what the vanilla indicator shows.
 */
public final class Crosshair extends Module {
    private final ChoiceSetting shape = add(new ChoiceSetting("crosshair_shape", "cross", "cross", "dot", "ring", "tee"));
    private final FloatSetting size = add(new FloatSetting("crosshair_size", 4f, 1f, 12f, 0.5f, FloatSetting.Format.NUMBER));
    private final FloatSetting gap = add(new FloatSetting("crosshair_gap", 2f, 0f, 8f, 0.5f, FloatSetting.Format.NUMBER));
    private final FloatSetting thickness = add(new FloatSetting("crosshair_thickness", 1f, 0.5f, 3f, 0.5f, FloatSetting.Format.NUMBER));
    private final BoolSetting dot = add(new BoolSetting("crosshair_dot", false));
    private final BoolSetting outline = add(new BoolSetting("crosshair_outline", true));
    private final ColorSetting color = add(ColorSetting.themed("crosshair_color", Colors.BONE));
    private final BoolSetting tint = add(new BoolSetting("crosshair_target", true));
    private final ChoiceSetting cooldown = add(new ChoiceSetting("crosshair_cooldown", "moon", "moon", "line", "off"));

    private final Anim target = Anim.hud(0f, 120f);

    public Crosshair() {
        super(ModuleIds.CROSSHAIR, ModuleCategory.INTERFACE, false);
        gap.visibleWhen(() -> !shape.is("dot"));
        dot.visibleWhen(() -> !shape.is("dot"));
    }

    /** Whether the vanilla crosshair would be drawn now and may be replaced (not the F3 axes, not a spectator). */
    public static boolean replaces(MinecraftClient client) {
        return client.player != null && client.options.getPerspective().isFirstPerson()
                && client.interactionManager != null && client.interactionManager.getCurrentGameMode() != GameMode.SPECTATOR
                && !(client.getDebugHud().shouldShowDebugHud() && !client.player.hasReducedDebugInfo()
                && !client.options.getReducedDebugInfo().getValue());
    }

    public void render(DrawContext context, MinecraftClient client) {
        float gui = (float) client.getWindow().getScaleFactor();
        Gfx g = Gfx.begin(context, gui);
        float cx = g.snap(context.getScaledWindowWidth() / 2f);
        float cy = g.snap(context.getScaledWindowHeight() / 2f);
        boolean aimed = tint.on() && client.targetedEntity instanceof LivingEntity e && e.isAlive()
                && !e.isInvisibleTo(client.player);
        target.set(aimed);
        float charge = client.player.getAttackCooldownProgress(0f);
        boolean indicator = client.options.getAttackIndicator().getValue() == AttackIndicator.CROSSHAIR;
        draw(g, cx, cy, target.get(), indicator ? charge : 1f);
        g.flush();
    }

    /** Draws the crosshair around a point; {@code charge} below 1 shows the cooldown. */
    public void draw(Gfx g, float cx, float cy, float aimed, float charge) {
        int c = Colors.lerp(color.argb(), Colors.DANGER, aimed);
        float t = Math.max(g.px(), g.snap(thickness.value()));
        float half = t / 2f;
        // an odd number of pixels is centred on a pixel, an even one on the line between two
        if (Math.round(t * g.pxPerUnit()) % 2 != 0) {
            cx += g.px() / 2f;
            cy += g.px() / 2f;
        }
        float in = g.snap(gap.value());
        float len = g.snap(size.value());
        if (shape.is("dot")) {
            float r = Math.max(t, len / 2f);
            if (outline.on()) {
                g.circle(cx, cy, r + g.px(), OUTLINE);
            }
            g.circle(cx, cy, r, c);
        } else if (shape.is("ring")) {
            float r = in + len;
            if (outline.on()) {
                g.ring(cx, cy, r + g.px(), t + g.px() * 2f, OUTLINE);
            }
            g.ring(cx, cy, r, t, c);
        } else {
            boolean top = !shape.is("tee");
            if (outline.on()) {
                arms(g, cx, cy, in, len, half, g.px(), top, OUTLINE);
            }
            arms(g, cx, cy, in, len, half, 0f, top, c);
        }
        if (dot.on() && !shape.is("dot")) {
            if (outline.on()) {
                g.rect(cx - half - g.px(), cy - half - g.px(), t + g.px() * 2f, t + g.px() * 2f, OUTLINE);
            }
            g.rect(cx - half, cy - half, t, t, c);
        }
        if (charge < 1f && !cooldown.is("off")) {
            float y = cy + in + len + 6f;
            // the cooldown carries the client's colour: the accent of the theme
            int accent = ThemeAccent.current();
            if (cooldown.is("moon")) {
                MoonDial.draw(g, cx, y, 3.5f, charge, accent);
            } else {
                g.round(cx - 7f, y - 1f, 14f, 2f, 1f, Colors.withAlpha(Colors.NIGHT, 0.55f));
                g.round(cx - 7f, y - 1f, Math.max(2f, 14f * charge), 2f, 1f, accent);
            }
        }
    }

    private static final int OUTLINE = Colors.withAlpha(Colors.NIGHT, 0.65f);

    private static void arms(Gfx g, float cx, float cy, float in, float len, float half, float grow, boolean top, int c) {
        float t = half * 2f + grow * 2f;
        float l = len + grow * 2f;
        g.rect(cx - in - len - grow - half, cy - half - grow, l, t, c);
        g.rect(cx + in - grow + half, cy - half - grow, l, t, c);
        g.rect(cx - half - grow, cy + in - grow + half, t, l, c);
        if (top) {
            g.rect(cx - half - grow, cy - in - len - grow - half, t, l, c);
        }
    }
}
