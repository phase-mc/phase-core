package dev.phasecore.visual;

import dev.phasecore.Features;
import dev.phasecore.compat.FrameBlend;
import dev.phasecore.compat.GameCompat;
import dev.phasecore.hud.Notices;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.ref.WeakReference;

/**
 * «Размытие»: the drawn world is mixed with the frames before it, before the HUD and menus are drawn, so
 * they stay sharp. It rests while a screen is open.
 */
public final class MotionBlur extends Module {
    private static final Logger LOGGER = LoggerFactory.getLogger("phase-core");
    private static final float NANOS_PER_MS = 1_000_000f;

    private final FloatSetting strength = add(new FloatSetting("blur_strength", 0.5f, 0.1f, 1f, 0.05f, FloatSetting.Format.PERCENT));

    private FrameBlend blend;
    private WeakReference<ClientLevel> level = new WeakReference<>(null);
    private long lastFrame;
    private boolean fresh = true;
    /** The graphics card refused; tried again when the player switches the module on anew. */
    private boolean broken;

    public MotionBlur() {
        super(ModuleIds.MOTION_BLUR, ModuleCategory.WORLD, false);
    }

    @Override
    protected void onEnable() {
        broken = false;
    }

    /** Called after the world is drawn, on the render thread. */
    public static void worldDrawn(Minecraft client) {
        MotionBlur module = Features.motionBlur;
        if (module != null) {
            module.frame(client);
        }
    }

    private void frame(Minecraft client) {
        if (!isActive() || broken) {
            free();
            return;
        }
        if (client.screen != null || client.level == null) {
            fresh = true;
            return;
        }
        long now = System.nanoTime();
        float passed = (now - lastFrame) / NANOS_PER_MS;
        lastFrame = now;
        if (level.get() != client.level) {
            level = new WeakReference<>(client.level);
            fresh = true;
        }
        try {
            if (blend == null) {
                blend = new FrameBlend();
            }
            blend.blend(GameCompat.frame(client), BlurRules.keep(passed, strength.value()), fresh || BlurRules.stale(passed));
            fresh = false;
        } catch (RuntimeException e) {
            LOGGER.warn("Phase Core: motion blur stopped", e);
            broken = true;
            Notices.show(Notices.Kind.WARN, Txt.tr("phase-core.blur.broken"), 3000);
            free();
        }
    }

    private void free() {
        fresh = true;
        if (blend != null) {
            blend.close();
            blend = null;
        }
    }
}
