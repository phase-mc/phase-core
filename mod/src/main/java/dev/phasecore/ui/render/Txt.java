package dev.phasecore.ui.render;

import com.mojang.blaze3d.platform.Window;
import dev.phasecore.compat.GuiPose;
import dev.phasecore.ui.UiScale;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.render.FontTiers.Family;
import dev.phasecore.ui.render.FontTiers.Weight;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
//? if >=1.21.11
/*import net.minecraft.network.chat.FontDescription;*/
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

/**
 * Text of the Phase UI in three families (see {@link FontTiers}): Onest for interface text, Unbounded for
 * headings and the word mark, JetBrains Mono for numbers, versions and keys. The game's own text keeps the
 * vanilla font.
 *
 * <p>Sizes are relative: 1 is body text (an em of {@link #EM} units, 14 px at the launcher's density).
 * Every draw picks the definition rasterized at exactly the em size in physical pixels and draws it one
 * texel per pixel, on the pixel grid, so glyphs are hinted and sharp without blur or resampling. All families
 * share the cap height of Onest at the same size ({@link Family#emScale}), so capitals of mixed text line up.
 *
 * <p>Bold text from {@link #HEADING} up is a heading and is set in the display face (Unbounded SemiBold);
 * {@link #display} and {@link #mono} pick a family explicitly.
 *
 * <p>The {@code y} of a draw is the top of the capitals and {@link #height} is the cap height, so
 * vertical centering in boxes works the same way in every family.
 */
public final class Txt {
    /** Display (hero) text: 28 px. */
    public static final float DISPLAY = 2f;
    /** Screen and section titles: 21 px. */
    public static final float TITLE = 1.5f;
    /** Body and controls: 14 px. */
    public static final float BODY = 1f;
    /** Captions and descriptions: 13 px at standard density (12–13 px Medium per design system). */
    public static final float SMALL = 0.90f;
    /** Bold text from this size up (about 20 px at standard density) is set in the display face. */
    public static final float HEADING = 1.4f;
    /** Floor for readable captions/descriptions in physical pixels so small windows never drop stems. */
    private static final float MIN_READABLE_PX = 11f;

    /** Em size in UI units at size 1. */
    public static final float EM = 7f;
    /** Vanilla puts the baseline of every font 7 font units below the draw origin. */
    private static final float BASELINE = 7f;
    private static int epoch;

    /** Em size in GUI pixels at size 1 inside HUD widgets: the cap height matches the vanilla font there. */
    public static final float EM_HUD = 9.9f;

    private static final TextCache CACHE = new TextCache();
    private static final Family[] FAMILIES = Family.values();
    private static final Weight[] WEIGHTS = Weight.values();

    private static float em = EM;
    private static float measurePpu = 2f;

    private static final ResourceLocation[][][] FONTS = new ResourceLocation[FAMILIES.length][WEIGHTS.length][FontTiers.MAX + 1];

    private Txt() {
    }

    public static Font font() {
        return Minecraft.getInstance().font;
    }

    /** Translated string; a missing key falls back to English through the vanilla language chain. */
    public static String tr(String key, Object... args) {
        return I18n.get(key, args);
    }

    // ---- HUD scope --------------------------------------------------------------------------------

    /**
     * Enters HUD text sizing at a pixel density (GUI scale × widget scale): used while HUD widgets lay
     * out and draw, so {@link #measure} works before a draw pass exists.
     */
    public static void beginHud(float pxPerGuiPixel) {
        em = EM_HUD;
        measurePpu = Math.max(0.5f, pxPerGuiPixel);
    }

    public static void endHud() {
        em = EM;
    }

    /** Width at the HUD density set by {@link #beginHud}, in GUI pixels of the widget. */
    public static float measure(String text, float size) {
        return measure(text, size, face(Family.TEXT, autoAt(measurePpu, size, false), size));
    }

    public static float measure(Component text, float size) {
        return measure(text.getString(), size, face(Family.TEXT, autoAt(measurePpu, size, isBold(text)), size));
    }

    /** Same as {@link #measure(String, float)} for text drawn with {@link #drawBold}. */
    public static float measureBold(String text, float size) {
        return measure(text, size, face(Family.TEXT, autoAt(measurePpu, size, true), size));
    }

    /** Same as {@link #measure(String, float)} for text drawn with {@link #mono}. */
    public static float measureMono(String text, float size, Weight weight) {
        return measure(text, size, face(Family.MONO, weight, size));
    }

    private static float measure(String text, float size, int face) {
        if (text == null || text.isEmpty()) {
            return 0f;
        }
        int px = tierAt(measurePpu, size, face);
        TextCache.Entry e = entry(text, face, px);
        return (e.covered ? e.width : e.width * fallbackScale(px, face)) / measurePpu;
    }

    // ---- font choice ----------------------------------------------------------------------------

    /** A family and a shipped weight of it, packed into one int so a draw allocates nothing. */
    private static int face(Family family, Weight weight, float size) {
        if (family == Family.TEXT && (weight == Weight.SEMIBOLD || weight == Weight.BOLD) && size >= HEADING) {
            return Family.DISPLAY.ordinal() << 2 | Weight.SEMIBOLD.ordinal();
        }
        return family.ordinal() << 2 | family.weight(weight).ordinal();
    }

    private static Family familyOf(int face) {
        return FAMILIES[face >>> 2];
    }

    private static Weight weightOf(int face) {
        return WEIGHTS[face & 3];
    }

    /** Em size in physical pixels for a relative size, keeping captions above the legibility floor. */
    private static float emPxAt(float ppu, float size, Family family) {
        float px = em * size * ppu * family.emScale();
        if (size >= SMALL && px < MIN_READABLE_PX) {
            return MIN_READABLE_PX;
        }
        return px;
    }

    private static Weight auto(Gfx g, float size, boolean bold) {
        return autoAt(g.pxPerUnit(), size, bold);
    }

    private static Weight autoAt(float ppu, float size, boolean bold) {
        float px = emPxAt(ppu, size, Family.TEXT);
        if (bold) {
            return px >= 24f ? Weight.BOLD : Weight.SEMIBOLD;
        }
        return px <= 13.5f ? Weight.MEDIUM : Weight.REGULAR;
    }

    private static ResourceLocation fontId(int face, int px) {
        Family family = familyOf(face);
        Weight weight = weightOf(face);
        ResourceLocation id = FONTS[family.ordinal()][weight.ordinal()][px];
        if (id == null) {
            id = ResourceLocation.fromNamespaceAndPath("phase-core", FontTiers.path(family, weight, px));
            FONTS[family.ordinal()][weight.ordinal()][px] = id;
        }
        return id;
    }

    private static int tierAt(float ppu, float size, int face) {
        Family family = familyOf(face);
        return FontTiers.nearest(family, weightOf(face), emPxAt(ppu, size, family));
    }

    private static int tier(Gfx g, float size, int face) {
        return tierAt(g.pxPerUnit(), size, face);
    }

    /** Text ready to draw (in its face, or plain for the vanilla font when a character is missing) and its width. */
    private static TextCache.Entry entry(String s, int face, int px) {
        TextCache.Entry e = CACHE.get(s, face << 8 | px);
        if (e.styled == null) {
            e.styled = e.covered ? Component.literal(plainSpaces(s)).setStyle(inFont(fontId(face, px)))
                    : Component.literal(s);
            e.width = font().width(e.styled);
        }
        return e;
    }

    private static Style inFont(ResourceLocation font) {
        //? if >=1.21.11 {
        /*return Style.EMPTY.withFont(new FontDescription.Resource(font));
        *///?} else {
        return Style.EMPTY.withFont(font);
        //?}
    }

    /** Forgets styled texts and widths; called when fonts and translations are reloaded. */
    public static void clearCache() {
        CACHE.clear();
        epoch++;
    }

    /**
     * Changes when translations are reloaded. Widgets that keep translated strings compare this and not the
     * language option: the option changes first, the new strings arrive with the reload.
     */
    public static int epoch() {
        return epoch;
    }

    /** Dates and numbers from the JDK use narrow and thin spaces; the shipped glyph set has the no-break one. */
    private static String plainSpaces(String s) {
        if (s.indexOf('\u202F') >= 0 || s.indexOf('\u2009') >= 0 || s.indexOf('\u2007') >= 0) {
            return s.replace('\u202F', '\u00A0').replace('\u2009', '\u00A0').replace('\u2007', '\u00A0');
        }
        return s;
    }

    private static boolean isBold(Component text) {
        return text.getStyle().isBold();
    }

    // ---- measuring ------------------------------------------------------------------------------

    public static float width(Gfx g, String text, float size) {
        return width(g, text, size, auto(g, size, false));
    }

    /** Width of text drawn with {@link #drawBold}. */
    public static float widthBold(Gfx g, String text, float size) {
        return width(g, text, size, auto(g, size, true));
    }

    public static float width(Gfx g, Component text, float size) {
        return width(g, text.getString(), size, auto(g, size, isBold(text)));
    }

    public static float width(Gfx g, String text, float size, Weight weight) {
        return width(g, text, size, face(Family.TEXT, weight, size));
    }

    /** Width in an explicit family. */
    public static float width(Gfx g, Family family, String text, float size, Weight weight) {
        return width(g, text, size, face(family, weight, size));
    }

    private static float width(Gfx g, String text, float size, int face) {
        if (text == null || text.isEmpty()) {
            return 0f;
        }
        int px = tier(g, size, face);
        TextCache.Entry e = entry(text, face, px);
        return (e.covered ? e.width : e.width * fallbackScale(px, face)) / g.pxPerUnit();
    }

    /** Width of text drawn with {@link #mono(Gfx, String, float, float, float, int)}. */
    public static float monoWidth(Gfx g, String text, float size) {
        return width(g, Family.MONO, text, size, Weight.MEDIUM);
    }

    /** Width of text drawn with {@link #display(Gfx, String, float, float, float, int)}. */
    public static float displayWidth(Gfx g, String text, float size) {
        return width(g, Family.DISPLAY, text, size, Weight.SEMIBOLD);
    }

    /**
     * Physical pixels per vanilla font unit for text the Phase faces cannot draw: the vanilla capitals
     * (7 units) get the cap height of the face at the same size.
     */
    private static float fallbackScale(int px, int face) {
        return Math.max(1f, Math.round(familyOf(face).cap * px)) / BASELINE;
    }

    /** Cap height (the box text is centered in); the same in every family up to rounding. */
    public static float height(Gfx g, float size) {
        return height(g, size, Family.TEXT);
    }

    /** Cap height of a family. */
    public static float height(Gfx g, float size, Family family) {
        int face = face(family, Weight.REGULAR, size);
        int px = tier(g, size, face);
        return Math.round(family.cap * px) / g.pxPerUnit();
    }

    // ---- drawing --------------------------------------------------------------------------------

    public static Component bold(String s) {
        MutableComponent t = Component.literal(s);
        return t.withStyle(ChatFormatting.BOLD);
    }

    public static void draw(Gfx g, String text, float x, float y, float size, int color) {
        draw(g, text, x, y, size, color, auto(g, size, false));
    }

    public static void draw(Gfx g, Component text, float x, float y, float size, int color) {
        if (text != null) {
            draw(g, text.getString(), x, y, size, color, auto(g, size, isBold(text)));
        }
    }

    public static void draw(Gfx g, String text, float x, float y, float size, int color, boolean shadow) {
        draw(g, text, x, y, size, color, auto(g, size, false), shadow);
    }

    public static void draw(Gfx g, Component text, float x, float y, float size, int color, boolean shadow) {
        if (text != null) {
            draw(g, text.getString(), x, y, size, color, auto(g, size, isBold(text)), shadow);
        }
    }

    public static void draw(Gfx g, String text, float x, float y, float size, int color, Weight weight) {
        draw(g, text, x, y, size, color, weight, false);
    }

    /**
     * Builds an orthographic 1:1 texel-to-pixel matrix whose origin is snapped to a whole physical
     * framebuffer pixel, eliminating fractional scaling over the glyph atlas at any window resolution
     * (including non-1080p windowed heights such as 1920×1009 or 1600×900).
     */
    public static void snapTextMatrix(Matrix4f current, float x, float y, int yPixelOffset, float glyphScale,
                                      int fbW, int fbH, double guiScale, Matrix4f out) {
        double pxToGuiX = UiScale.pxToGui(fbW, guiScale);
        double pxToGuiY = UiScale.pxToGui(fbH, guiScale);
        double guiToPxX = 1.0 / pxToGuiX;
        double guiToPxY = 1.0 / pxToGuiY;
        double gx = current.m00() * x + current.m10() * y + current.m30();
        double gy = current.m01() * x + current.m11() * y + current.m31();
        long physX = Math.round(gx * guiToPxX);
        long physY = Math.round(gy * guiToPxY) + yPixelOffset;
        out.identity();
        out.m00((float) (pxToGuiX * glyphScale));
        out.m11((float) (pxToGuiY * glyphScale));
        out.m30((float) (physX * pxToGuiX));
        out.m31((float) (physY * pxToGuiY));
        out.m32(current.m32());
    }

    public static void draw(Gfx g, String text, float x, float y, float size, int color, Weight weight, boolean shadow) {
        draw(g, text, x, y, size, color, face(Family.TEXT, weight, size), shadow);
    }

    /** Draws in an explicit family. */
    public static void draw(Gfx g, Family family, String text, float x, float y, float size, int color, Weight weight,
                            boolean shadow) {
        draw(g, text, x, y, size, color, face(family, weight, size), shadow);
    }

    /** Numbers, versions, addresses and keys: JetBrains Mono Medium. */
    public static void mono(Gfx g, String text, float x, float y, float size, int color) {
        draw(g, text, x, y, size, color, face(Family.MONO, Weight.MEDIUM, size), false);
    }

    public static void mono(Gfx g, String text, float x, float y, float size, int color, Weight weight, boolean shadow) {
        draw(g, text, x, y, size, color, face(Family.MONO, weight, size), shadow);
    }

    /** Headings and names: Unbounded SemiBold. */
    public static void display(Gfx g, String text, float x, float y, float size, int color) {
        draw(g, text, x, y, size, color, face(Family.DISPLAY, Weight.SEMIBOLD, size), false);
    }

    /** Letter spacing of {@link #caps} labels, in em. */
    private static final float CAPS_TRACKING = 0.1f;

    /**
     * Small caps label of a group ("CONTINUE", "MINECRAFT") in JetBrains Mono with open tracking, upper-cased in
     * the current language. Returns the width.
     */
    public static float caps(Gfx g, String text, float x, float y, float size, int color) {
        String s = text.toUpperCase(java.util.Locale.ROOT);
        float tracking = g.snap(CAPS_TRACKING * EM * size);
        float cx = x;
        for (int i = 0; i < s.length(); i++) {
            String ch = s.substring(i, i + 1);
            mono(g, ch, cx, y, size, color);
            cx += monoWidth(g, ch, size) + tracking;
        }
        return s.isEmpty() ? 0f : cx - x - tracking;
    }

    public static float capsWidth(Gfx g, String text, float size) {
        String s = text.toUpperCase(java.util.Locale.ROOT);
        float tracking = g.snap(CAPS_TRACKING * EM * size);
        float w = 0f;
        for (int i = 0; i < s.length(); i++) {
            w += monoWidth(g, s.substring(i, i + 1), size) + tracking;
        }
        return s.isEmpty() ? 0f : w - tracking;
    }

    private static void draw(Gfx g, String text, float x, float y, float size, int color, int face, boolean shadow) {
        int c = g.tint(color);
        if (Colors.alpha(c) < 6 || text == null || text.isEmpty()) {
            return;
        }
        g.beforeOther();
        int px = tier(g, size, face);
        int cap = Math.round(familyOf(face).cap * px);
        Window win = Minecraft.getInstance().getWindow();
        int fbW = win.getWidth();
        int fbH = win.getHeight();
        double gui = win.getGuiScale();
        TextCache.Entry e = entry(text, face, px);
        if (!e.covered) {
            // the vanilla font has every script; its capitals start at the draw origin
            GuiPose.pushText(g.ctx(), x, y, 0, fallbackScale(px, face), fbW, fbH, gui);
            g.ctx().drawString(font(), e.styled, 0, 0, c, shadow);
            GuiPose.pop(g.ctx());
            return;
        }
        // lock origin to whole physical pixels and draw the face 1:1 texel-to-pixel with zero atlas resampling
        GuiPose.pushText(g.ctx(), x, y, cap - (int) BASELINE, 1f, fbW, fbH, gui);
        g.ctx().drawString(font(), e.styled, 0, 0, c, shadow);
        GuiPose.pop(g.ctx());
    }

    public static void drawBold(Gfx g, String text, float x, float y, float size, int color) {
        draw(g, text, x, y, size, color, auto(g, size, true));
    }

    public static void drawBold(Gfx g, String text, float x, float y, float size, int color, boolean shadow) {
        draw(g, text, x, y, size, color, auto(g, size, true), shadow);
    }

    public static void drawRight(Gfx g, String text, float right, float y, float size, int color) {
        draw(g, text, right - width(g, text, size), y, size, color);
    }

    public static void drawCenter(Gfx g, String text, float cx, float y, float size, int color) {
        draw(g, text, cx - width(g, text, size) / 2f, y, size, color);
    }

    public static void drawCenter(Gfx g, Component text, float cx, float y, float size, int color) {
        draw(g, text, cx - width(g, text, size) / 2f, y, size, color);
    }

    /** Cuts the string with an ellipsis so it fits {@code maxWidth}. */
    public static String fit(Gfx g, String text, float size, float maxWidth) {
        return fit(g, text, size, maxWidth, auto(g, size, false));
    }

    public static String fit(Gfx g, String text, float size, float maxWidth, Weight weight) {
        return fit(g, text, size, maxWidth, face(Family.TEXT, weight, size));
    }

    public static String fit(Gfx g, Family family, String text, float size, float maxWidth, Weight weight) {
        return fit(g, text, size, maxWidth, face(family, weight, size));
    }

    private static String fit(Gfx g, String text, float size, float maxWidth, int face) {
        if (text == null) {
            return "";
        }
        if (width(g, text, size, face) <= maxWidth) {
            return text;
        }
        String ell = "…";
        float limit = maxWidth - width(g, ell, size, face);
        int end = text.length();
        while (end > 0 && width(g, text.substring(0, end), size, face) > limit) {
            end--;
        }
        return end <= 0 ? ell : text.substring(0, end).stripTrailing() + ell;
    }

    /** Wraps text into lines no wider than maxWidth. */
    public static java.util.List<String> wrap(Gfx g, String text, float size, float maxWidth, int maxLines) {
        java.util.List<String> lines = new java.util.ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            String candidate = line.isEmpty() ? word : line + " " + word;
            if (width(g, candidate, size) <= maxWidth || line.isEmpty()) {
                line.setLength(0);
                line.append(candidate);
            } else {
                lines.add(line.toString());
                line.setLength(0);
                line.append(word);
            }
        }
        if (!line.isEmpty()) {
            lines.add(line.toString());
        }
        if (lines.size() > maxLines) {
            java.util.List<String> cut = new java.util.ArrayList<>(lines.subList(0, maxLines));
            cut.set(maxLines - 1, fit(g, cut.get(maxLines - 1) + " " + lines.get(maxLines), size, maxWidth));
            return cut;
        }
        return lines;
    }

    // ---- word mark ------------------------------------------------------------------------------

    private static final String[] MARK_LIT = {"P", "H", "A", "S", "E"};
    private static final String[] MARK_DIM = {"C", "O", "R", "E"};
    /** Letter spacing of the word mark, in em. */
    private static final float MARK_TRACKING = 0.14f;

    private static float markTracking(Gfx g, float size) {
        return g.snap(MARK_TRACKING * EM * size * Family.DISPLAY.emScale());
    }

    /**
     * The PHASE CORE word mark in Unbounded SemiBold capitals with wide tracking: PHASE in bone, CORE in ash.
     * The only caps text in the client. Returns the width.
     */
    public static float wordmark(Gfx g, float x, float y, float size) {
        float tracking = markTracking(g, size);
        float cx = markWord(g, MARK_LIT, x, y, size, tracking, Colors.BONE);
        cx += width(g, Family.DISPLAY, " ", size, Weight.SEMIBOLD) + tracking;
        cx = markWord(g, MARK_DIM, cx, y, size, tracking, Colors.ASH);
        return cx - x - tracking;
    }

    private static float markWord(Gfx g, String[] letters, float x, float y, float size, float tracking, int color) {
        float cx = x;
        for (String ch : letters) {
            draw(g, Family.DISPLAY, ch, cx, y, size, color, Weight.SEMIBOLD, false);
            cx += width(g, Family.DISPLAY, ch, size, Weight.SEMIBOLD) + tracking;
        }
        return cx;
    }

    public static float wordmarkWidth(Gfx g, float size) {
        float tracking = markTracking(g, size);
        float w = width(g, Family.DISPLAY, " ", size, Weight.SEMIBOLD) + tracking;
        for (String ch : MARK_LIT) {
            w += width(g, Family.DISPLAY, ch, size, Weight.SEMIBOLD) + tracking;
        }
        for (String ch : MARK_DIM) {
            w += width(g, Family.DISPLAY, ch, size, Weight.SEMIBOLD) + tracking;
        }
        return w - tracking;
    }
}
