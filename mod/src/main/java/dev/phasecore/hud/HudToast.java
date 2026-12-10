package dev.phasecore.hud;

import dev.phasecore.ui.core.Anim;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.render.FontTiers.Family;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Txt;

/** The plain notice line at the top center, used while Phase Island is off. */
public final class HudToast {
    private static final Anim ANIM = Anim.fade(0f, 180f);
    private static final float META = 0.85f;
    private static String text = "";
    private static String meta = "";
    private static Notices.Kind kind = Notices.Kind.INFO;

    private HudToast() {
    }

    public static int color(Notices.Kind kind) {
        return switch (kind) {
            case ON -> Colors.OK;
            case WARN, BLOCKED -> Colors.WARN;
            case TOTEM -> ThemeAccent.current();
            case KILL -> Colors.CORAL;
            case SHOT -> Colors.ICE;
            case OFF, INFO -> Colors.ASH;
        };
    }

    public static void render(Gfx g, float screenWidth) {
        boolean show = Notices.update();
        if (show) {
            text = Notices.text();
            meta = Notices.meta();
            kind = Notices.kind();
        }
        ANIM.set(show);
        float t = ANIM.get();
        if (t <= 0.01f) {
            return;
        }
        float tw = Txt.width(g, text, 1f);
        float mw = meta.isEmpty() ? 0f : Txt.width(g, Family.MONO, meta, META, Weight.MEDIUM) + 5f;
        float w = tw + mw + 22f;
        float h = 15f;
        float x = (screenWidth - w) / 2f;
        float y = 6f - (1f - t) * 4f;
        g.pushAlpha(t);
        g.glass(x, y, w, h, 4f, 0.85f);
        g.circle(x + 8f, y + h / 2f, 2f, color(kind));
        Txt.draw(g, text, x + 14f, y + (h - 7f) / 2f, 1f, Colors.BONE);
        if (!meta.isEmpty()) {
            Txt.mono(g, meta, x + 14f + tw + 5f, y + (h - Txt.height(g, META, Family.MONO)) / 2f, META, Colors.DUST, Weight.MEDIUM, false);
        }
        g.popAlpha();
    }
}
