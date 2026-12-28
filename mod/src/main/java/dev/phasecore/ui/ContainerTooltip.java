package dev.phasecore.ui;

import dev.phasecore.compat.GuiPose;
import dev.phasecore.module.impl.ContainerPreviewModule.Contents;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.render.FontTiers.Family;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * The slots of a container item as a small grid in its tooltip: a solid surface, so nothing of the slots below shows
 * through, and stack counts in mono, right and bottom aligned inside each cell (see {@link SlotCount}). A tooltip that
 * holds this grid gets a Regolith frame instead of the game's purple one; other tooltips keep theirs.
 */
public record ContainerTooltip(Contents contents) implements ClientTooltipComponent {
    private static final int COLUMNS = 9;
    /** Like a slot of the inventory: the item with one pixel around it. */
    private static final int CELL = 18;
    private static final int STEP = CELL + 1;
    private static final int PAD = 3;
    /** Counts sit above the items, where the game draws its own. */
    private static final float COUNT_Z = 200f;
    /** Corner radius of the frame around the whole tooltip. */
    static final float FRAME_R = 6f;
    /** The game's frame reaches this far around the tooltip's content. */
    private static final int FRAME_OUT = 4;
    /** Set while the game draws a tooltip that holds a preview. */
    private static boolean framed;

    /** Called when the game starts a tooltip: its frame is ours only if it holds a preview. */
    public static void begin(List<? extends ClientTooltipComponent> components) {
        framed = false;
        for (ClientTooltipComponent c : components) {
            if (c instanceof ContainerTooltip) {
                framed = true;
                return;
            }
        }
    }

    /** Called when the game is done with a tooltip. */
    public static void end() {
        framed = false;
    }

    /**
     * Draws the frame of a tooltip that holds a preview, where the game would draw its own: a solid surface, a
     * hairline edge and light along the right side. Returns false for every other tooltip, which keeps the game's frame.
     */
    public static boolean frame(GuiGraphics context, int x, int y, int width, int height, int z) {
        if (!framed) {
            return false;
        }
        GuiPose.push(context);
        GuiPose.raise(context, z);
        Gfx g = Gfx.begin(context, (float) Minecraft.getInstance().getWindow().getGuiScale());
        float fx = x - FRAME_OUT;
        float fy = y - FRAME_OUT;
        float fw = width + FRAME_OUT * 2;
        float fh = height + FRAME_OUT * 2;
        g.round(fx, fy, fw, fh, FRAME_R, Colors.SURFACE_1);
        g.stroke(fx, fy, fw, fh, FRAME_R, g.px(), Colors.LINE);
        g.rim(fx, fy, fw, fh, FRAME_R, ThemeAccent.current());
        g.flush();
        GuiPose.pop(context);
        return true;
    }

    @Override
    //? if >=1.21.11 {
    /*public int getHeight(Font textRenderer) {
    *///?} else {
    public int getHeight() {
    //?}
        return contents.rows() * STEP - 1 + PAD * 2 + 2;
    }

    @Override
    public int getWidth(Font textRenderer) {
        return COLUMNS * STEP - 1 + PAD * 2;
    }

    @Override
    //? if >=26.1 {
    /*public void extractImage(Font textRenderer, int x, int y, int width, int height, GuiGraphics context) {
    *///?} else if >=1.21.11 {
    /*public void renderImage(Font textRenderer, int x, int y, int width, int height, GuiGraphics context) {
    *///?} else {
    public void renderImage(Font textRenderer, int x, int y, GuiGraphics context) {
    //?}
        Gfx g = Gfx.begin(context, (float) Minecraft.getInstance().getWindow().getGuiScale());
        int cells = contents.rows() * COLUMNS;
        float w = COLUMNS * STEP - 1 + PAD * 2;
        float h = contents.rows() * STEP - 1 + PAD * 2;
        // solid even where the frame is not ours (another mod drawing tooltips); in ours it blends in
        g.round(x, y, w, h, 4f, Colors.SURFACE_1);
        for (int i = 0; i < cells; i++) {
            g.round(x + PAD + i % COLUMNS * STEP, y + PAD + i / COLUMNS * STEP, CELL, CELL, 2f,
                    contents.slots().get(i).isEmpty() ? Colors.SURFACE_2 : Colors.SURFACE_3);
        }
        g.flush();
        for (int i = 0; i < cells; i++) {
            ItemStack stack = contents.slots().get(i);
            if (!stack.isEmpty()) {
                int ix = x + PAD + i % COLUMNS * STEP + 1;
                int iy = y + PAD + i / COLUMNS * STEP + 1;
                context.renderItem(stack, ix, iy, i);
                // durability and cooldown from the game; the count is ours
                context.renderItemDecorations(textRenderer, stack, ix, iy, "");
            }
        }
        counts(g, context, x, y, cells);
    }

    private void counts(Gfx g, GuiGraphics context, int x, int y, int cells) {
        GuiPose.push(context);
        GuiPose.raise(context, COUNT_Z);
        Txt.beginHud(g.pxPerUnit());
        for (int i = 0; i < cells; i++) {
            String text = SlotCount.text(contents.slots().get(i).getCount());
            if (contents.slots().get(i).isEmpty() || text.isEmpty()) {
                continue;
            }
            float cx = x + PAD + i % COLUMNS * STEP;
            float cy = y + PAD + i / COLUMNS * STEP;
            float size = SlotCount.fit(Txt.measureMono(text, 1f, Weight.SEMIBOLD), CELL, SlotCount.INSET + g.px(), SlotCount.SIZE);
            float tw = Txt.measureMono(text, size, Weight.SEMIBOLD);
            float cap = Txt.height(g, size, Family.MONO);
            // the shadow falls one pixel right and down: keep it inside too
            Txt.mono(g, text, g.snap(SlotCount.x(cx, CELL, tw + g.px(), SlotCount.INSET)),
                    g.snap(SlotCount.y(cy, CELL, cap + g.px(), SlotCount.INSET)), size, Colors.BONE, Weight.SEMIBOLD, true);
        }
        g.flush();
        Txt.endHud();
        GuiPose.pop(context);
    }
}
