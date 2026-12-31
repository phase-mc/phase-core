package dev.phasecore.hud;

import dev.phasecore.config.HudPosition;
import dev.phasecore.module.Module;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.Minecraft;

/** A pill with one value and a word next to it: speed, combo, reach. An empty value hides the widget. */
public abstract class ValueElement extends HudElement {
    public static final int HEIGHT = 16;
    private static final float GAP = 3f;

    private final String labelKey;
    private String value = "";
    private String label = "";
    private int epoch = -1;
    private float valueW;
    private float labelW;

    /** @param labelKey the word after the value; null for a value that needs none */
    protected ValueElement(String id, Module owner, HudStyle style, HudPosition place, String labelKey) {
        super(id, owner, style, place);
        this.labelKey = labelKey;
    }

    /** What to show now; empty when there is nothing. */
    protected abstract String value(Minecraft client, boolean preview);

    @Override
    protected boolean hasContent(Minecraft client) {
        return !value.isEmpty();
    }

    @Override
    public void update(Minecraft client, boolean preview) {
        String now = value(client, preview);
        if (!now.equals(value) || epoch != Txt.epoch()) {
            epoch = Txt.epoch();
            value = now;
            valueW = Txt.measureMono(value, 1f, Weight.SEMIBOLD);
            label = labelKey == null ? "" : Txt.tr(labelKey);
            labelW = label.isEmpty() ? 0f : GAP + Txt.measure(label, 1f);
        }
    }

    @Override
    public float width() {
        return 10 + valueW + labelW;
    }

    @Override
    public float height() {
        return HEIGHT;
    }

    @Override
    public void render(Gfx g, Minecraft client, boolean preview) {
        style.plate(g, width(), height());
        boolean sh = style.textShadow();
        Txt.mono(g, value, 5, 4.5f, 1f, Colors.BONE, Weight.SEMIBOLD, sh);
        if (!label.isEmpty()) {
            Txt.draw(g, label, 5 + valueW + GAP, 4.5f, 1f, Colors.DUST, sh);
        }
    }
}
