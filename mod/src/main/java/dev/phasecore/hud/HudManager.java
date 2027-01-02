package dev.phasecore.hud;

import dev.phasecore.Features;
import dev.phasecore.compat.GameCompat;
import dev.phasecore.compat.GuiPose;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleManager;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Txt;
import dev.phasecore.ui.screen.HudEditorScreen;
import dev.phasecore.visual.PhaseIsland;
import dev.phasecore.visual.WaypointMarks;
//? if >=26.1 {
/*import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.resources.Identifier;
*///?} else {
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
//?}
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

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
        //? if >=26.1 {
        /*// not addLast: with a screen open the game draws its last layer, the subtitles, over that screen
        HudElementRegistry.attachElementAfter(VanillaHudElements.PLAYER_LIST, Identifier.fromNamespaceAndPath("phase-core", "hud"),
                //? if >=26.4 {
                /^this::render);
                ^///?} else {
                (context, tickCounter) -> render(context));
                //?}
        *///?} else {
        HudRenderCallback.EVENT.register((context, tickCounter) -> render(context));
        //?}
    }

    private void render(GuiGraphics context) {
        long now = System.nanoTime();
        frames.frame(now);
        Minecraft client = Minecraft.getInstance();
        if (GameCompat.hudHidden(client) || client.player == null || client.screen instanceof HudEditorScreen) {
            return;
        }
        int sw = context.guiWidth();
        int sh = context.guiHeight();
        if (Features.on(Features.hitEffects) && client.options.getCameraType().isFirstPerson()) {
            Features.hitEffects.hud(context, client);
        }
        // under the widgets: a mark behind one never covers it
        if (Features.on(Features.waypoints) || Features.chests.goal() != null) {
            WaypointMarks.render(context, client);
        }
        boolean debug = client.gui.getDebugOverlay().showDebugScreen();
        for (HudElement element : elements) {
            if (!element.owner().isActive() || debug && underDebug(element)) {
                continue;
            }
            Txt.beginHud((float) client.getWindow().getGuiScale() * element.scaleValue());
            element.update(client, false);
            Txt.endHud();
            if (!element.hasContent(client)) {
                continue;
            }
            draw(context, element, client, element.x(sw), element.y(sh), false);
        }
        if (!PhaseIsland.on()) {
            Gfx g = Gfx.begin(context, (float) client.getWindow().getGuiScale());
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
    public static void draw(GuiGraphics context, HudElement element, Minecraft client, float x, float y, boolean preview) {
        Gfx g = Gfx.begin(context, (float) client.getWindow().getGuiScale());
        draw(g, element, client, x, y, preview);
    }

    /** Same, reusing an active drawing pass; restores its pixel density afterwards. */
    public static void draw(Gfx g, HudElement element, Minecraft client, float x, float y, boolean preview) {
        float s = element.scaleValue();
        float before = g.pxPerUnit();
        g.flush();
        GuiPose.push(g.ctx());
        GuiPose.translate(g.ctx(), x, y);
        GuiPose.scale(g.ctx(), s, s);
        g.setPxPerUnit((float) client.getWindow().getGuiScale() * s);
        Txt.beginHud(g.pxPerUnit());
        element.render(g, client, preview);
        Txt.endHud();
        g.flush();
        GuiPose.pop(g.ctx());
        g.setPxPerUnit(before);
    }
}
