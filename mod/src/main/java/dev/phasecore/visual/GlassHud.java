package dev.phasecore.visual;

import dev.phasecore.compat.GuiPose;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Txt;
//? if <1.21
/*import net.minecraft.ChatFormatting;*/
import net.minecraft.client.GuiMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
//? if >=1.21
import net.minecraft.network.chat.numbers.StyledFormat;
import net.minecraft.world.BossEvent;
import net.minecraft.world.scores.Objective;
//? if >=1.21 {
import net.minecraft.world.scores.PlayerScoreEntry;
//?} else
/*import net.minecraft.world.scores.Score;*/
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Scoreboard, chat and boss bars on the same dark glass as the Phase HUD. The text stays the server's own. */
public final class GlassHud extends Module {
    private static final int MAX_LINES = 15;
    private static final Comparator<PlayerScoreEntry> ORDER = Comparator.comparing(PlayerScoreEntry::value).reversed()
            .thenComparing(PlayerScoreEntry::owner, String.CASE_INSENSITIVE_ORDER);

    //? if <1.21 {
    /*/^* A line of the sidebar, as newer versions of the game hand it out. ^/
    private record PlayerScoreEntry(String owner, int value) {
        Component ownerName() {
            return Component.literal(owner);
        }
    }
    *///?}

    private final BoolSetting scoreboard = add(new BoolSetting("glass_scoreboard", true));
    private final ChoiceSetting scores = add(new ChoiceSetting("glass_scores", "auto", "auto", "show", "hide"));
    private final BoolSetting chat = add(new BoolSetting("glass_chat", true));
    private final BoolSetting bossBar = add(new BoolSetting("glass_bossbar", true));
    private final FloatSetting opacity = add(new FloatSetting("glass_opacity", 0.6f, 0.2f, 1f, 0.05f, FloatSetting.Format.PERCENT));

    private final List<PlayerScoreEntry> entries = new ArrayList<>();
    private final Component[] names = new Component[MAX_LINES];
    private final Component[] numbers = new Component[MAX_LINES];
    private final int[] numberW = new int[MAX_LINES];
    private final int[] values = new int[MAX_LINES];
    private Objective seen;
    private int seenTick = -1;
    private String seenMode = "";
    private int count;
    private int boardW;
    private Component title = Component.empty();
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
    public boolean sidebar(GuiGraphics context, Minecraft client, Objective objective) {
        if (!isActive() || !scoreboard.on()) {
            return false;
        }
        Font font = Txt.font();
        int tick = client.gui.getGuiTicks();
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
        int right = context.guiWidth() - 6;
        int bottom = context.guiHeight() / 2 + count * 9 / 3;
        int left = right - boardW;
        int top = bottom - count * 9 - 12;
        Gfx g = Gfx.begin(context, (float) client.getWindow().getGuiScale());
        g.glass(left - 5, top - 3, boardW + 10, bottom - top + 6, 4f, opacity.value());
        g.hline(left, top + 9.5f, boardW, Colors.LINE);
        g.beforeOther();
        context.drawString(font, title, left + (boardW - titleW) / 2, top, Colors.BONE, false);
        for (int i = 0; i < count; i++) {
            int y = bottom - (count - i) * 9;
            context.drawString(font, names[i], left, y, Colors.BONE, false);
            if (numberW[i] > 0) {
                context.drawString(font, numbers[i], right - numberW[i], y, Colors.BONE, false);
            }
        }
        g.flush();
        return true;
    }

    private void collect(Minecraft client, Objective objective, Font font) {
        Scoreboard board = objective.getScoreboard();
        entries.clear();
        //? if >=1.21 {
        for (PlayerScoreEntry e : board.listPlayerScores(objective)) {
            if (!e.isHidden()) {
                entries.add(e);
            }
        }
        //?} else {
        /*for (Score e : board.getPlayerScores(objective)) {
            if (e.getOwner() != null && !e.getOwner().startsWith("#")) {
                entries.add(new PlayerScoreEntry(e.getOwner(), e.getScore()));
            }
        }
        *///?}
        entries.sort(ORDER);
        count = Math.min(MAX_LINES, entries.size());
        boolean people = false;
        for (int i = 0; i < count; i++) {
            values[i] = entries.get(i).value();
            people |= client.getConnection() != null && client.getConnection().getPlayerInfo(entries.get(i).owner()) != null;
        }
        //? if >=1.21 {
        var format = objective.numberFormatOrDefault(StyledFormat.SIDEBAR_DEFAULT);
        boolean ownFormat = format != StyledFormat.SIDEBAR_DEFAULT;
        //?} else
        /*boolean ownFormat = false;*/
        boolean hide = scores.is("hide") || scores.is("auto") && !ownFormat && !people && lineNumbers(values, count);
        title = objective.getDisplayName();
        titleW = font.width(title);
        boardW = titleW;
        int gap = font.width(": ");
        for (int i = 0; i < count; i++) {
            PlayerScoreEntry e = entries.get(i);
            names[i] = PlayerTeam.formatNameForTeam(board.getPlayersTeam(e.owner()), e.ownerName());
            //? if >=1.21 {
            numbers[i] = hide ? null : e.formatValue(format);
            //?} else
            /*numbers[i] = hide ? null : Component.literal(Integer.toString(e.value())).withStyle(ChatFormatting.RED);*/
            numberW[i] = hide ? 0 : font.width(numbers[i]);
            boardW = Math.max(boardW, font.width(names[i]) + (numberW[i] > 0 ? gap + numberW[i] : 0));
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
    public void chatPlate(GuiGraphics context, Minecraft client, ChatComponent hud, List<GuiMessage.Line> lines,
                          int scrolled, int lineHeight, int tick, boolean focused) {
        int max = hud.getLinesPerPage();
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
        float f = client.options.chatScale().get().floatValue();
        float w = (float) Math.ceil(ChatComponent.getWidth(client.options.chatWidth().get()) / f);
        float bottom = (float) Math.floor((context.guiHeight() - 40) / f);
        float h = rows * lineHeight;
        Gfx g = Gfx.begin(context, (float) client.getWindow().getGuiScale() * f);
        GuiPose.push(context);
        GuiPose.scale(context, f, f);
        g.pushAlpha(strongest);
        g.glass(1f, bottom - h - 1.5f, w + 9f, h + 3f, 3.5f, opacity.value());
        g.popAlpha();
        g.flush();
        GuiPose.pop(context);
    }

    /** The game's own fade of a chat line over its ten seconds. */
    static float lineOpacity(int age) {
        double d = Math.max(0.0, Math.min(1.0, (1.0 - age / 200.0) * 10.0));
        return age >= 200 ? 0f : (float) (d * d);
    }

    // ---- boss bar -------------------------------------------------------------------------------

    public void bossBar(GuiGraphics context, Minecraft client, int x, int y, BossEvent bar) {
        Gfx g = Gfx.begin(context, (float) client.getWindow().getGuiScale());
        int color = bossColor(bar.getColor());
        g.glass(x, y, 182, 5, 2.5f, Math.min(1f, opacity.value() + 0.2f));
        float w = Math.max(0f, Math.min(1f, bar.getProgress())) * 180f;
        if (w > 0.2f) {
            g.roundGradient(x + 1, y + 1, Math.max(3f, w), 3, 1.5f, Colors.lerp(color, Colors.BONE, 0.18f), color);
        }
        int notches = switch (bar.getOverlay()) {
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

    private static int bossColor(BossEvent.BossBarColor color) {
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
