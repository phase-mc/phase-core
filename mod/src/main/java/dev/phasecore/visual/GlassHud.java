package dev.phasecore.visual;

import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.ChatHud;
import net.minecraft.client.gui.hud.ChatHudLine;
import net.minecraft.entity.boss.BossBar;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardEntry;
import net.minecraft.scoreboard.ScoreboardObjective;
import net.minecraft.scoreboard.Team;
import net.minecraft.scoreboard.number.StyledNumberFormat;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Scoreboard, chat and boss bars on the same dark glass as the Phase HUD. The text stays the server's own. */
public final class GlassHud extends Module {
    private static final int MAX_LINES = 15;
    private static final Comparator<ScoreboardEntry> ORDER = Comparator.comparing(ScoreboardEntry::value).reversed()
            .thenComparing(ScoreboardEntry::owner, String.CASE_INSENSITIVE_ORDER);

    private final BoolSetting scoreboard = add(new BoolSetting("glass_scoreboard", true));
    private final ChoiceSetting scores = add(new ChoiceSetting("glass_scores", "auto", "auto", "show", "hide"));
    private final BoolSetting chat = add(new BoolSetting("glass_chat", true));
    private final BoolSetting bossBar = add(new BoolSetting("glass_bossbar", true));
    private final FloatSetting opacity = add(new FloatSetting("glass_opacity", 0.6f, 0.2f, 1f, 0.05f, FloatSetting.Format.PERCENT));

    private final List<ScoreboardEntry> entries = new ArrayList<>();
    private final Text[] names = new Text[MAX_LINES];
    private final Text[] numbers = new Text[MAX_LINES];
    private final int[] numberW = new int[MAX_LINES];
    private final int[] values = new int[MAX_LINES];
    private ScoreboardObjective seen;
    private int seenTick = -1;
    private String seenMode = "";
    private int count;
    private int boardW;
    private Text title = Text.empty();
    private int titleW;

    public GlassHud() {
        super(ModuleIds.GLASS_HUD, ModuleCategory.INTERFACE, false);
        scores.visibleWhen(scoreboard::on);
    }

    public boolean chatOn() {
        return isActive() && chat.on();
    }

    public boolean bossBarOn() {
        return isActive() && bossBar.on();
    }

    // ---- scoreboard -----------------------------------------------------------------------------

    /** Draws the sidebar; false leaves it to the game. */
    public boolean sidebar(DrawContext context, MinecraftClient client, ScoreboardObjective objective) {
        if (!isActive() || !scoreboard.on()) {
            return false;
        }
        TextRenderer font = Txt.font();
        int tick = client.inGameHud.getTicks();
        if (objective != seen || tick != seenTick || !scores.is(seenMode)) {
            seen = objective;
            seenTick = tick;
            seenMode = scores.get();
            collect(client, objective, font);
        }
        if (count == 0) {
            return true;
        }
        // the plate ends where the game's own ends: one pixel from the edge
        int right = context.getScaledWindowWidth() - 6;
        int bottom = context.getScaledWindowHeight() / 2 + count * 9 / 3;
        int left = right - boardW;
        int top = bottom - count * 9 - 12;
        Gfx g = Gfx.begin(context, (float) client.getWindow().getScaleFactor());
        g.glass(left - 5, top - 3, boardW + 10, bottom - top + 6, 4f, opacity.value());
        g.hline(left, top + 9.5f, boardW, Colors.LINE);
        g.beforeOther();
        context.drawText(font, title, left + (boardW - titleW) / 2, top, Colors.BONE, false);
        for (int i = 0; i < count; i++) {
            int y = bottom - (count - i) * 9;
            context.drawText(font, names[i], left, y, Colors.BONE, false);
            if (numberW[i] > 0) {
                context.drawText(font, numbers[i], right - numberW[i], y, Colors.BONE, false);
            }
        }
        g.flush();
        return true;
    }

    private void collect(MinecraftClient client, ScoreboardObjective objective, TextRenderer font) {
        Scoreboard board = objective.getScoreboard();
        entries.clear();
        for (ScoreboardEntry e : board.getScoreboardEntries(objective)) {
            if (!e.hidden()) {
                entries.add(e);
            }
        }
        entries.sort(ORDER);
        count = Math.min(MAX_LINES, entries.size());
        boolean people = false;
        for (int i = 0; i < count; i++) {
            values[i] = entries.get(i).value();
            people |= client.getNetworkHandler() != null && client.getNetworkHandler().getPlayerListEntry(entries.get(i).owner()) != null;
        }
        var format = objective.getNumberFormatOr(StyledNumberFormat.RED);
        boolean hide = scores.is("hide")
                || scores.is("auto") && format == StyledNumberFormat.RED && !people && lineNumbers(values, count);
        title = objective.getDisplayName();
        titleW = font.getWidth(title);
        boardW = titleW;
        int gap = font.getWidth(": ");
        for (int i = 0; i < count; i++) {
            ScoreboardEntry e = entries.get(i);
            names[i] = Team.decorateName(board.getScoreHolderTeam(e.owner()), e.name());
            numbers[i] = hide ? null : e.formatted(format);
            numberW[i] = hide ? 0 : font.getWidth(numbers[i]);
            boardW = Math.max(boardW, font.getWidth(names[i]) + (numberW[i] > 0 ? gap + numberW[i] : 0));
        }
        entries.clear();
    }

    /** True when the scores only number the lines (15, 14, 13 … or all the same), so hiding them loses nothing. */
    static boolean lineNumbers(int[] values, int n) {
        if (n < 2) {
            return false;
        }
        int step = values[0] - values[1];
        if (step != 0 && step != 1) {
            return false;
        }
        for (int i = 1; i < n; i++) {
            if (values[i - 1] - values[i] != step) {
                return false;
            }
        }
        return true;
    }

    // ---- chat -----------------------------------------------------------------------------------

    /** One plate behind all visible lines; it shrinks while the oldest ones fade. Same geometry as the game's chat. */
    public void chatPlate(DrawContext context, MinecraftClient client, ChatHud hud, List<ChatHudLine.Visible> lines,
                          int scrolled, int lineHeight, int tick, boolean focused) {
        int max = hud.getVisibleLineCount();
        float rows = 0f;
        float strongest = 0f;
        for (int r = 0; r < max && r + scrolled < lines.size(); r++) {
            int age = tick - lines.get(r + scrolled).addedTime();
            float a = focused ? 1f : lineOpacity(age);
            rows += a;
            strongest = Math.max(strongest, a);
        }
        if (strongest <= 0.02f) {
            return;
        }
        float f = (float) hud.getChatScale();
        float w = (float) Math.ceil(hud.getWidth() / f);
        float bottom = (float) Math.floor((context.getScaledWindowHeight() - 40) / f);
        float h = rows * lineHeight;
        Gfx g = Gfx.begin(context, (float) client.getWindow().getScaleFactor() * f);
        context.getMatrices().push();
        context.getMatrices().scale(f, f, 1f);
        g.pushAlpha(strongest);
        g.glass(1f, bottom - h - 1.5f, w + 9f, h + 3f, 3.5f, opacity.value());
        g.popAlpha();
        g.flush();
        context.getMatrices().pop();
    }

    /** The game's own fade of a chat line over its ten seconds. */
    static float lineOpacity(int age) {
        double d = Math.max(0.0, Math.min(1.0, (1.0 - age / 200.0) * 10.0));
        return age >= 200 ? 0f : (float) (d * d);
    }

    // ---- boss bar -------------------------------------------------------------------------------

    public void bossBar(DrawContext context, MinecraftClient client, int x, int y, BossBar bar) {
        Gfx g = Gfx.begin(context, (float) client.getWindow().getScaleFactor());
        int color = bossColor(bar.getColor());
        g.glass(x, y, 182, 5, 2.5f, Math.min(1f, opacity.value() + 0.2f));
        float w = Math.max(0f, Math.min(1f, bar.getPercent())) * 180f;
        if (w > 0.2f) {
            g.roundGradient(x + 1, y + 1, Math.max(3f, w), 3, 1.5f, Colors.lerp(color, Colors.BONE, 0.18f), color);
        }
        int notches = switch (bar.getStyle()) {
            case NOTCHED_6 -> 6;
            case NOTCHED_10 -> 10;
            case NOTCHED_12 -> 12;
            case NOTCHED_20 -> 20;
            case PROGRESS -> 1;
        };
        for (int i = 1; i < notches; i++) {
            g.rect(g.snap(x + 182f * i / notches), y + 1, g.px(), 3, Colors.withAlpha(Colors.NIGHT, 0.7f));
        }
        g.flush();
    }

    private static int bossColor(BossBar.Color color) {
        return switch (color) {
            case PINK -> Colors.DANGER_TEXT;
            case BLUE -> Colors.ICE;
            case RED -> Colors.DANGER;
            case GREEN -> Colors.OK;
            case YELLOW -> Colors.SUN;
            case PURPLE -> Colors.CORAL;
            case WHITE -> Colors.BONE;
        };
    }
}
