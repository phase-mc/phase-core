package dev.phasecore.hud;

import dev.phasecore.config.HudPosition;
import dev.phasecore.config.Positioned;
import dev.phasecore.module.Module;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.ui.render.Gfx;
import net.minecraft.client.MinecraftClient;

/**
 * One draggable HUD element. Content is drawn in local units at (0, 0); the manager applies position
 * and scale. Subclasses cache their strings and only rebuild them when the shown value changes.
 */
public abstract class HudElement implements Positioned {
    private final String id;
    private final Module owner;
    protected final HudStyle style;
    private final HudPosition defaultPosition;
    private HudPosition position;
    /** Scale as a slider in the module settings; mirrors the position's scale. */
    public final FloatSetting scale = new FloatSetting("scale", 1f, HudPosition.MIN_SCALE, HudPosition.MAX_SCALE, 0.05f,
            FloatSetting.Format.PERCENT);

    protected HudElement(String id, Module owner, HudStyle style, HudPosition defaultPosition) {
        this.id = id;
        this.owner = owner;
        this.style = style;
        this.defaultPosition = defaultPosition.copy();
        this.position = defaultPosition.copy();
        scale.onChange(() -> {
            position = position.withScale(scale.value());
            Module.changed();
        });
    }

    @Override
    public String id() {
        return id;
    }

    public String nameKey() {
        return "phase-core.hud." + id;
    }

    public Module owner() {
        return owner;
    }

    public HudStyle style() {
        return style;
    }

    @Override
    public HudPosition position() {
        return position;
    }

    @Override
    public void setPosition(HudPosition value) {
        position = value.copy();
        if (Math.abs(scale.value() - position.scale) > 1e-4f) {
            scale.set(position.scale);
        }
    }

    @Override
    public HudPosition defaultPosition() {
        return defaultPosition.copy();
    }

    public float scaleValue() {
        return position.scale;
    }

    /** Whether there is something to show; asked after {@link #update}. */
    protected boolean hasContent(MinecraftClient client) {
        return true;
    }

    /** Refreshes cached values; called once per frame before measuring and drawing. */
    public abstract void update(MinecraftClient client, boolean preview);

    /** Width in local units (before scale). */
    public abstract float width();

    public abstract float height();

    public abstract void render(Gfx g, MinecraftClient client, boolean preview);

    public int scaledWidth() {
        return Math.round(width() * position.scale);
    }

    public int scaledHeight() {
        return Math.round(height() * position.scale);
    }

    public int x(int screenWidth) {
        return position.resolveX(screenWidth, scaledWidth());
    }

    public int y(int screenHeight) {
        return position.resolveY(screenHeight, scaledHeight());
    }
}
