package dev.phasecore.hud;

import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ColorSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.render.Gfx;

/**
 * Shared look of a HUD element: plate on/off, plate opacity and the accent colour. The plate itself is drawn in the
 * {@link HudLook} chosen for the whole HUD.
 */
public final class HudStyle {
    public final BoolSetting background = new BoolSetting("background", true);
    public final FloatSetting opacity = new FloatSetting("opacity", HudLook.BASE_DENSITY, 0.1f, 1f, 0.05f, FloatSetting.Format.PERCENT);
    public final ColorSetting accent = ColorSetting.themed("accent", ColorSetting.THEME);

    public HudStyle() {
        opacity.visibleWhen(background::on);
    }

    public int accent() {
        return accent.argb();
    }

    /** Plate behind a HUD element, in local units. */
    public void plate(Gfx g, float w, float h) {
        plate(g, 0f, 0f, w, h, false);
    }

    /** The same with the larger radius of cards (coordinates, the target card). */
    public void card(Gfx g, float w, float h) {
        plate(g, 0f, 0f, w, h, true);
    }

    public void plate(Gfx g, float x, float y, float w, float h, boolean card) {
        if (!background.on()) {
            return;
        }
        HudLook look = HudLook.active();
        float density = opacity.value();
        float r = look.radius(card);
        switch (look) {
            case PLATE -> g.round(x, y, w, h, r, look.fill(density));
            case GLASS -> {
                g.round(x, y, w, h, r, look.fill(density));
                g.rim(x, y, w, h, r, accent());
            }
            case LINE -> g.rect(g.snap(x), y, g.px() * HudLook.BAR_PX, h, Colors.withAlpha(accent(), look.barAlpha(density)));
        }
    }

    /** Text needs a soft shadow where the world shows through. */
    public boolean textShadow() {
        return HudLook.active().textShadow(background.on());
    }
}
