package dev.phasecore.hud;

import dev.phasecore.Features;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleManager;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Txt;
import dev.phasecore.ui.screen.HudEditorScreen;
import dev.phasecore.visual.PhaseIsland;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

import java.util.ArrayList;
import java.util.List;

/** Draws HUD elements of enabled modules every frame, and owns the frame and click statistics. */
public final class HudManager {
    private final ModuleManager modules;
    private final FrameStats frames = new FrameStats();
    private final ClickCounter leftClicks = new ClickCounter();
    private final ClickCounter rightClicks = new ClickCounter();
    private List<HudElement> elements = List.of();

    public HudManager(ModuleManager modules) {
        this.modules = modules;
    }

    /** Collects elements once all modules are registered. */
    public void collect() {
        List<HudElement> list = new ArrayList<>();
        for (Module module : modules.all()) {
            list.addAll(module.hudElements());
        }
        elements = List.copyOf(list);
    }

    public List<HudElement> elements() {
        return elements;
    }

    public FrameStats frames() {
        return frames;
    }

    public ClickCounter leftClicks() {
        return leftClicks;
    }

    public ClickCounter rightClicks() {
        return rightClicks;
    }

    public void register() {
        HudRenderCallback.EVENT.register((context, tickCounter) -> render(context));
    }

    private void render(DrawContext context) {
        long now = System.nanoTime();
        frames.frame(now);
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.options.hudHidden || client.player == null || client.currentScreen instanceof HudEditorScreen) {
            return;
        }
        int sw = context.getScaledWindowWidth();
        int sh = context.getScaledWindowHeight();
        if (Features.on(Features.hitEffects) && client.options.getPerspective().isFirstPerson()) {
            Features.hitEffects.hud(context, client);
        }
        boolean debug = client.inGameHud.getDebugHud().shouldShowDebugHud();
        for (HudElement element : elements) {
            if (!element.owner().isActive() || debug && underDebug(element)) {
                continue;
            }
            Txt.beginHud((float) client.getWindow().getScaleFactor() * element.scaleValue());
            element.update(client, false);
            Txt.endHud();
            if (!element.hasContent(client)) {
                continue;
            }
            draw(context, element, client, element.x(sw), element.y(sh), false);
        }
        if (!PhaseIsland.on()) {
            Gfx g = Gfx.begin(context, (float) client.getWindow().getScaleFactor());
            Txt.beginHud(g.pxPerUnit());
            HudToast.render(g, sw);
            Txt.endHud();
            g.flush();
        }
    }

    /** The debug screen fills the left and the right side from the top; only the bottom row stays readable. */
    private static boolean underDebug(HudElement element) {
        return element.position().ax != 0.5f && element.position().ay < 1f;
    }

    /** Draws one element with its scale at a GUI position. */
    public static void draw(DrawContext context, HudElement element, MinecraftClient client, float x, float y, boolean preview) {
        Gfx g = Gfx.begin(context, (float) client.getWindow().getScaleFactor());
        draw(g, element, client, x, y, preview);
    }

    /** Same, reusing an active drawing pass; restores its pixel density afterwards. */
    public static void draw(Gfx g, HudElement element, MinecraftClient client, float x, float y, boolean preview) {
        float s = element.scaleValue();
        float before = g.pxPerUnit();
        g.flush();
        g.ctx().getMatrices().push();
        g.ctx().getMatrices().translate(x, y, 0f);
        g.ctx().getMatrices().scale(s, s, 1f);
        g.setPxPerUnit((float) client.getWindow().getScaleFactor() * s);
        Txt.beginHud(g.pxPerUnit());
        element.render(g, client, preview);
        Txt.endHud();
        g.flush();
        g.ctx().getMatrices().pop();
        g.setPxPerUnit(before);
    }
}
