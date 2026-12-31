package dev.phasecore.ui.screen;

import dev.phasecore.Features;
import dev.phasecore.PhaseCoreClient;
import dev.phasecore.PhaseKeys;
import dev.phasecore.compat.GameCompat;
import dev.phasecore.compat.Keys;
import dev.phasecore.config.PhaseConfig;
import dev.phasecore.lan.FriendInvite;
import dev.phasecore.lan.LanRoom;
import dev.phasecore.lan.LanStatus;
import dev.phasecore.module.Module;
import dev.phasecore.module.impl.StreamerModule;
import dev.phasecore.ui.Ui;
import dev.phasecore.ui.W;
import dev.phasecore.ui.core.Anim;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.Motion;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.render.Brand;
import dev.phasecore.ui.render.Controls;
import dev.phasecore.ui.render.FontTiers.Family;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Icons;
import dev.phasecore.ui.render.Icons.Icon;
import dev.phasecore.ui.render.Txt;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.achievement.StatsScreen;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundChangeDifficultyPacket;
import net.minecraft.network.protocol.game.ServerboundLockDifficultyPacket;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.player.Player;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Pause as a sheet on the left (440 launcher px), the world dimmed only a little on the right: the moon of the world
 * and where the player is, «Back to game» in the accent, tiles of quick actions, a few switches and leaving the
 * world, styled as danger. The vanilla pause menu stays one click away for everything it offers besides.
 */
public final class PauseScreen extends PhaseScreen {
    /** Width of the sheet: 440 launcher px. */
    public static final float SHEET_W = 220f;
    private static final float PAD_X = 18f;
    private static final float SWITCH_W = 20f;
    private static final float SWITCH_H = 11f;
    /** The HUD was hidden by the «clean frame» switch: it comes back with the next pause. */
    private static boolean cleanFrame;

    private final Popover difficultyPopover = new DifficultyPopover();
    private final Popover lockPopover = new LockPopover();
    private float difficultyY;

    private record Tile(String id, Icon icon, String label, int dot, String corner, Runnable action) {
    }

    public PauseScreen() {
        super(Component.translatable("menu.game"), null);
        Minecraft mc = Minecraft.getInstance();
        if (cleanFrame) {
            cleanFrame = false;
            GameCompat.hideHud(mc, false);
        }
    }

    /** True when the local singleplayer world is currently published on a LAN port. */
    public static boolean isLanOpen(int openPort) {
        return openPort > 0;
    }

    /**
     * Label of the LAN tile: the host of a local world invites friends, an open world is told by the dot; everyone
     * else gets Phase LAN, the status of playing with friends.
     */
    public static String lanTileKey(boolean host) {
        return host ? "phase-core.pause.tile.invite" : "phase-core.pause.tile.lan";
    }

    /**
     * Whether the pause menu offers the world difficulty: only the host of a local world may change it,
     * and never in Hardcore or once the difficulty is locked. Multiplayer servers (and players who joined
     * a LAN world) get no difficulty at all.
     */
    public static boolean difficultyAvailable(boolean hostOfLocalWorld, boolean hardcore, boolean locked) {
        return hostOfLocalWorld && !hardcore && !locked;
    }

    private boolean host() {
        return minecraft.hasSingleplayerServer() && minecraft.getSingleplayerServer() != null;
    }

    private boolean showDifficulty() {
        if (minecraft == null || minecraft.level == null || minecraft.player == null) {
            return false;
        }
        return difficultyAvailable(host(), minecraft.level.getLevelData().isHardcore(),
                minecraft.level.getLevelData().isDifficultyLocked());
    }

    private String place() {
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server != null) {
            return server.getWorldData().getLevelName();
        }
        ServerData info = minecraft.getCurrentServer();
        return info != null ? info.name : Txt.tr("phase-core.pause.multiplayer");
    }

    private static PhaseConfig.Pause prefs() {
        return PhaseCoreClient.get().config().data().pause;
    }

    private boolean compact() {
        return uh < 430f;
    }

    // ---- backdrop and sheet ---------------------------------------------------------------------

    @Override
    protected void renderBackdrop(GuiGraphics context, Gfx g, float delta) {
        if (!inWorld()) {
            super.renderBackdrop(context, g, delta);
            return;
        }
        if (prefs().blur && !Motion.instant()) {
            blurBehind(context, delta);
        }
        // the world stays in view on the right, deeper only behind the sheet
        float a = uw * 0.32f;
        float b = uw * 0.6f;
        g.gradientH(0, 0, a, uh, Colors.withAlpha(Colors.NIGHT, 0.82f), Colors.withAlpha(Colors.NIGHT, 0.5f));
        g.gradientH(a, 0, b - a, uh, Colors.withAlpha(Colors.NIGHT, 0.5f), Colors.withAlpha(Colors.NIGHT, 0.12f));
        g.rect(b, 0, uw - b, uh, Colors.withAlpha(Colors.NIGHT, 0.12f));
        // the sheet itself stays put while its content fades in
        float w = g.snap(SHEET_W);
        g.rect(0, 0, w, uh, Colors.withAlpha(Colors.GLASS, 0.78f));
        g.rect(w - g.px(), 0, g.px(), uh, Colors.withAlpha(ThemeAccent.current(), 0.40f));
    }

    @Override
    protected void renderUi(Gfx g, float mx, float my, float delta) {
        if (minecraft.level == null || minecraft.player == null) {
            return;
        }
        boolean compact = compact();
        float x = PAD_X;
        float w = SHEET_W - PAD_X * 2f;
        ui.block("pause#sheet", 0, 0, SHEET_W, uh);
        float y = compact ? 16f : 20f;
        header(g, x, y, w);
        y += 11f + (compact ? 12f : 17f);
        y = world(g, x, y, w, compact);
        y += compact ? 10f : 14f;

        float bh = compact ? 23f : 25f;
        resume(g, x, g.snap(y), w, bh);
        y += bh + (compact ? 8f : 11f);
        y = tiles(g, x, g.snap(y), w, compact ? 34f : 43f);
        y += compact ? 8f : 10f;
        rows(g, x, y, w, compact);

        float lh = compact ? 22f : 23f;
        float ly = g.snap(uh - (compact ? 16f : 18f) - lh);
        boolean single = minecraft.isLocalServer();
        String leave = Txt.tr(single ? "phase-core.pause.save_quit" : "phase-core.pause.disconnect");
        leaveButton(g, x, ly, w, lh, leave);
    }

    // ---- header and the world -------------------------------------------------------------------

    private void header(Gfx g, float x, float y, float w) {
        float cy = y + 5.5f;
        Brand.emblem(g, x + 5.5f, cy, 5.5f);
        Txt.draw(g, Txt.tr("phase-core.pause.title"), x + 17f, cy - Txt.height(g, Txt.BODY) / 2f, Txt.BODY, Colors.DUST);
        float ks = 0.79f;
        String esc = "Esc";
        float ew = Txt.monoWidth(g, esc, ks);
        Txt.mono(g, esc, x + w - ew, cy - Txt.height(g, ks, Family.MONO) / 2f, ks, Colors.ASH);
        // everything else of the vanilla pause menu (feedback, reports, server links) is one click away
        String vanilla = Txt.tr("phase-core.pause.vanilla_menu");
        float vw = Txt.width(g, vanilla, Txt.SMALL) + 12f;
        float vx = x + w - ew - 8f - vw;
        String id = "pause#vanilla";
        float hv = ui.hover(id);
        g.round(vx, cy - 7f, vw, 14f, 4f, Colors.withAlpha(Colors.BONE, 0.07f * hv));
        Txt.draw(g, vanilla, vx + 6f, cy - Txt.height(g, Txt.SMALL) / 2f, Txt.SMALL, Colors.lerp(Colors.ASH, Colors.BONE, hv));
        ui.click(id, vx, cy - 7f, vw, 14f, () -> {
            ScreenReplacer.allowVanillaPauseOnce();
            minecraft.setScreen(new net.minecraft.client.gui.screens.PauseScreen(true));
        });
    }

    /** The moon of the world, its name, day, clock and phase; coordinates and biome where the game allows them. */
    private float world(Gfx g, float x, float y, float w, boolean compact) {
        ClientLevel world = minecraft.level;
        Player player = minecraft.player;
        boolean fixed = world.dimensionType().hasFixedTime();
        long time = GameCompat.dayTime(world);
        int phase = fixed ? PauseInfo.moonPhase(time) : GameCompat.moonPhase(world);
        float r = compact ? 12f : 14f;
        float mcx = x + r;
        float mcy = y + r;
        g.moonPhase(mcx, mcy, r, PauseInfo.fullness(phase), PauseInfo.waning(phase), Colors.BONE,
                Colors.withAlpha(Colors.BONE, 0.10f));

        float tx = x + r * 2f + 9f;
        float tw = x + w - tx;
        float nameSize = compact ? 1.43f : 1.6f;
        float nameH = Txt.height(g, nameSize, Family.DISPLAY);
        float subH = Txt.height(g, Txt.SMALL);
        float top = g.snap(mcy - (nameH + 6f + subH) / 2f);
        String name = Txt.fit(g, Family.DISPLAY, place(), nameSize, tw, Weight.SEMIBOLD);
        Txt.draw(g, Family.DISPLAY, name, tx, top, nameSize, Colors.BONE, Weight.SEMIBOLD, false);
        StringBuilder sub = new StringBuilder(Txt.tr("phase-core.pause.day", PauseInfo.day(time)));
        if (!fixed) {
            sub.append(" · ").append(PauseInfo.clock(time)).append(" · ").append(Txt.tr(PauseInfo.moonKey(phase)));
        }
        Txt.draw(g, Txt.fit(g, sub.toString(), Txt.SMALL, tw), tx, top + nameH + 6f, Txt.SMALL, Colors.DUST);
        y += r * 2f;

        if (PauseInfo.showCoordinates(minecraft.showOnlyReducedInfo(), StreamerModule.hidesCoords())) {
            y += compact ? 7f : 9f;
            float cs = 0.86f;
            float cx = x;
            String[] parts = {"X " + PauseInfo.coordinate(player.getX()), "Y " + PauseInfo.coordinate(player.getY()),
                    "Z " + PauseInfo.coordinate(player.getZ())};
            for (String part : parts) {
                Txt.mono(g, part, cx, y, cs, Colors.DUST);
                cx += Txt.monoWidth(g, part, cs) + 8f;
            }
            String biome = biome();
            if (!biome.isEmpty()) {
                Txt.draw(g, Txt.fit(g, biome, Txt.SMALL, x + w - cx), cx, y + (Txt.height(g, cs, Family.MONO) - Txt.height(g, Txt.SMALL)),
                        Txt.SMALL, Colors.ASH);
            }
            y += Txt.height(g, cs, Family.MONO);
        }
        return y;
    }

    private String biome() {
        return minecraft.level.getBiome(minecraft.player.blockPosition()).unwrapKey().map(key -> {
            String k = Util.makeDescriptionId("biome", GameCompat.id(key));
            if (Language.getInstance().has(k)) {
                return Txt.tr(k);
            }
            return GameCompat.id(key).getPath().replace('_', ' ');
        }).orElse("");
    }

    // ---- actions --------------------------------------------------------------------------------

    private void resume(Gfx g, float x, float y, float w, float h) {
        String id = "pause#resume";
        float hv = ui.hover(id);
        int text = Controls.primary(g, x, y, w, h, 6f, hv);
        String label = Txt.tr("phase-core.pause.resume");
        float size = 1.07f;
        float lw = Txt.width(g, label, size, Weight.SEMIBOLD);
        Txt.draw(g, label, x + (w - lw) / 2f, y + (h - Txt.height(g, size)) / 2f, size, text, Weight.SEMIBOLD);
        ui.click(id, x, y, w, h, () -> minecraft.setScreen(null));
    }

    /** Leaving the world: the danger style, the label centred with its icon. */
    private void leaveButton(Gfx g, float x, float y, float w, float h, String label) {
        String id = "pause#leave";
        float hv = ui.hover(id);
        int text = Controls.danger(g, x, y, w, h, 6f, hv);
        float lw = Txt.width(g, label, Txt.BODY, Weight.SEMIBOLD);
        float total = 10f + 6f + lw;
        float sx = x + (w - total) / 2f;
        Icons.draw(g, Icon.EXIT, sx + 5f, y + h / 2f, 10f, text);
        Txt.draw(g, Txt.fit(g, label, Txt.BODY, w - 30f, Weight.SEMIBOLD), sx + 16f, y + (h - Txt.height(g, Txt.BODY)) / 2f,
                Txt.BODY, text, Weight.SEMIBOLD);
        ui.click(id, x, y, w, h, this::leave);
    }

    private float tiles(Gfx g, float x, float y, float w, float h) {
        List<Tile> list = new ArrayList<>(6);
        list.add(new Tile("pause#pult", Icon.SLIDERS, Txt.tr("phase-core.pause.tile.pult"), 0, null,
                () -> minecraft.setScreen(new ModulesScreen(this))));
        list.add(new Tile("pause#shots", Icon.CAMERA, Txt.tr("phase-core.pause.tile.shots"), 0, null, this::openScreenshots));
        if (prefs().lanButton) {
            boolean host = host();
            int port = LanStatus.openPort(minecraft);
            boolean open = host && isLanOpen(port);
            LanRoom room = FriendInvite.room(minecraft);
            String corner = !open ? null : room != null && room.code() != null ? room.code() : Integer.toString(port);
            list.add(new Tile("pause#lan", host ? Icon.PERSON_ADD : Icon.PEOPLE, Txt.tr(lanTileKey(host)),
                    open ? Colors.OK : 0, corner, () -> minecraft.setScreen(new NetworkScreen(this))));
        }
        list.add(new Tile("pause#adv", Icon.TROPHY, Txt.tr("phase-core.pause.tile.advancements"), 0, null, () -> {
            if (minecraft.player != null) {
                //? if >=1.21 {
                minecraft.setScreen(new AdvancementsScreen(minecraft.player.connection.getAdvancements(), this));
                //?} else {
                /*minecraft.setScreen(new AdvancementsScreen(minecraft.player.connection.getAdvancements()));
                *///?}
            }
        }));
        list.add(new Tile("pause#stats", Icon.CHART, Txt.tr("phase-core.pause.tile.stats"), 0, null, () -> {
            if (minecraft.player != null) {
                minecraft.setScreen(new StatsScreen(this, minecraft.player.getStats()));
            }
        }));
        list.add(new Tile("pause#options", Icon.GEAR, Txt.tr("phase-core.pause.tile.settings"), 0, null,
                () -> minecraft.setScreen(options(minecraft))));

        float gap = 5f;
        int cols = 3;
        int rows = (list.size() + cols - 1) / cols;
        for (int row = 0; row < rows; row++) {
            int from = row * cols;
            int n = Math.min(cols, list.size() - from);
            // a short last row shares the whole width
            float tw = (w - gap * (n - 1)) / n;
            for (int i = 0; i < n; i++) {
                tile(g, list.get(from + i), g.snap(x + i * (tw + gap)), y, tw, h);
            }
            y += h + gap;
        }
        return y - gap;
    }

    private void tile(Gfx g, Tile t, float x, float y, float w, float h) {
        float hv = ui.hover(t.id());
        g.round(x, y, w, h, 6f, Colors.withAlpha(Colors.BONE, 0.045f + 0.035f * hv));
        float pad = 7f;
        float is = 9f;
        Icons.draw(g, t.icon(), x + pad + is / 2f, y + pad + is / 2f, is, Colors.BONE);
        if (t.dot() != 0) {
            W.dot(g, x + pad + is + 5f, y + pad + is / 2f, t.dot(), true);
        }
        if (t.corner() != null) {
            float cs = 0.72f;
            Txt.mono(g, t.corner(), x + w - pad - Txt.monoWidth(g, t.corner(), cs), y + pad + is / 2f - Txt.height(g, cs, Family.MONO) / 2f,
                    cs, Colors.ASH);
        }
        float room = w - pad * 2f;
        float size = 0.96f;
        // a long word («Advancements») steps down a pixel or two before it gets trimmed;
        // text snaps to whole pixel sizes, so measure each step
        while (size > 0.86f && Txt.width(g, t.label(), size, Weight.SEMIBOLD) > room) {
            size -= 0.04f;
        }
        Txt.draw(g, Txt.fit(g, t.label(), size, room, Weight.SEMIBOLD), x + pad, y + h - pad - Txt.height(g, size), size,
                Colors.BONE, Weight.SEMIBOLD);
        ui.click(t.id(), x, y, w, h, t.action());
    }

    private void openScreenshots() {
        File dir = new File(minecraft.gameDirectory, "screenshots");
        if (!dir.isDirectory() && !dir.mkdirs()) {
            toast(Txt.tr("phase-core.pause.shots_failed"));
            return;
        }
        GameCompat.openFolder(dir.toPath());
    }

    // ---- switches -------------------------------------------------------------------------------

    private void rows(Gfx g, float x, float y, float w, boolean compact) {
        float h = compact ? 19f : 24f;
        y = moduleRow(g, "pause#streamer", x, y, w, h, Features.streamer, "phase-core.pause.streamer", compact);
        y = moduleRow(g, "pause#island", x, y, w, h, Features.island, "phase-core.pause.island", compact);
        boolean hidden = GameCompat.hudHidden(minecraft);
        y = row(g, "pause#clean", x, y, w, h, Txt.tr("phase-core.pause.clean"), compact ? null : Txt.tr("phase-core.pause.clean.note"),
                Colors.ASH, hidden, false, () -> {
                    GameCompat.hideHud(minecraft, !GameCompat.hudHidden(minecraft));
                    cleanFrame = GameCompat.hudHidden(minecraft);
                });
        if (showDifficulty()) {
            difficultyY = y;
            difficultyRow(g, x, y, w, h, compact);
        }
    }

    private float moduleRow(Gfx g, String id, float x, float y, float w, float h, Module m, String key, boolean compact) {
        if (m == null) {
            return y;
        }
        boolean held = m.blocked() != null;
        String note = held ? Txt.tr(m.blocked().translationKey()) : compact ? null : Txt.tr(key + ".note");
        return row(g, id, x, y, w, h, Txt.tr(key), note, held ? Colors.DANGER_TEXT : Colors.ASH, m.isActive(), held, () -> {
            if (m.blocked() != null) {
                toast(Txt.tr("phase-core.pult.limited_toast", Txt.tr(m.nameKey()), Txt.tr(m.blocked().translationKey())));
                return;
            }
            m.toggle();
        });
    }

    /** One switch row under a hairline: the name, a short note and the phase switch on the right. */
    private float row(Gfx g, String id, float x, float y, float w, float h, String name, String note, int noteColor, boolean on,
                      boolean held, Runnable flip) {
        float hv = ui.hover(id);
        g.rect(x, g.snap(y), w, g.px(), Colors.withAlpha(Colors.BONE, 0.06f));
        if (hv > 0.01f) {
            g.round(x - 4f, y + 1f, w + 8f, h - 1f, 4f, Colors.withAlpha(Colors.BONE, 0.03f * hv));
        }
        float nameH = Txt.height(g, Txt.BODY);
        float noteSize = 0.86f;
        float noteH = note == null ? 0f : Txt.height(g, noteSize);
        float block = nameH + (note == null ? 0f : 4f + noteH);
        float ty = g.snap(y + (h - block) / 2f + 0.5f);
        float room = w - SWITCH_W - 12f;
        Txt.draw(g, Txt.fit(g, name, Txt.BODY, room), x + 2f, ty, Txt.BODY, Colors.BONE);
        if (note != null) {
            Txt.draw(g, Txt.fit(g, note, noteSize, room), x + 2f, ty + nameH + 4f, noteSize, noteColor);
        }
        Anim a = ui.anim(id + "#sw", () -> Anim.move(on ? 1f : 0f, Controls.SWITCH_MS));
        a.set(on);
        g.pushAlpha(held ? 0.45f : 1f);
        Controls.phaseSwitch(g, x + w - SWITCH_W - 2f, g.snap(y + (h - SWITCH_H) / 2f + 0.5f), SWITCH_W, SWITCH_H, a.get(), hv);
        g.popAlpha();
        ui.click(id, x - 4f, y, w + 8f, h, flip);
        return y + h;
    }

    private void difficultyRow(Gfx g, float x, float y, float w, float h, boolean compact) {
        String id = "pause#difficulty";
        float hv = Math.max(ui.hover(id), popoverOpen(difficultyPopover) ? 1f : 0f);
        g.rect(x, g.snap(y), w, g.px(), Colors.withAlpha(Colors.BONE, 0.06f));
        if (hv > 0.01f) {
            g.round(x - 4f, y + 1f, w + 8f, h - 1f, 4f, Colors.withAlpha(Colors.BONE, 0.03f * hv));
        }
        String name = Txt.tr("phase-core.pause.difficulty");
        String note = compact ? null : Txt.tr("phase-core.pause.difficulty.note");
        float nameH = Txt.height(g, Txt.BODY);
        float noteSize = 0.86f;
        float block = nameH + (note == null ? 0f : 4f + Txt.height(g, noteSize));
        float ty = g.snap(y + (h - block) / 2f + 0.5f);
        String value = difficultyName(minecraft.level.getDifficulty());
        float vw = Txt.width(g, value, Txt.SMALL, Weight.MEDIUM);
        float room = w - vw - 24f;
        Txt.draw(g, Txt.fit(g, name, Txt.BODY, room), x + 2f, ty, Txt.BODY, Colors.BONE);
        if (note != null) {
            Txt.draw(g, Txt.fit(g, note, noteSize, room), x + 2f, ty + nameH + 4f, noteSize, Colors.ASH);
        }
        float cy = y + h / 2f + 0.5f;
        Icons.draw(g, Icon.CHEVRON_RIGHT, x + w - 4f, cy, 8f, Colors.lerp(Colors.ASH, Colors.BONE, hv));
        Txt.draw(g, value, x + w - 12f - vw, cy - Txt.height(g, Txt.SMALL) / 2f, Txt.SMALL, Colors.lerp(Colors.DUST, Colors.BONE, hv),
                Weight.MEDIUM);
        ui.click(id, x - 4f, y, w + 8f, h, () -> {
            if (popoverOpen(difficultyPopover)) {
                closePopover();
            } else {
                openPopover(difficultyPopover);
            }
        });
    }

    private static String difficultyName(Difficulty d) {
        return Txt.tr("phase-core.opt.difficulty." + d.getKey());
    }

    /** The four difficulties as one segmented control, and locking it for good. */
    private final class DifficultyPopover implements Popover {
        @Override
        public float[] bounds(float screenW, float screenH) {
            float w = 248f;
            float h = 68f;
            return new float[]{SHEET_W + 8f, difficultyY - 22f, w, h};
        }

        @Override
        public void render(Gfx g, Ui ui, float x, float y, float w, float h) {
            W.popover(g, x, y, w, h);
            if (minecraft.level == null) {
                return;
            }
            Txt.draw(g, Txt.tr("phase-core.pause.difficulty"), x + 12f, y + 12f, Txt.SMALL, Colors.DUST, Weight.SEMIBOLD);
            String lockLabel = Txt.tr("phase-core.pause.difficulty_lock");
            float lw = W.labelWidth(g, lockLabel, Icon.UNLOCK, Txt.SMALL) + 14f;
            String lockId = "pause#difficulty_lock";
            float hv = ui.hover(lockId);
            float lx = x + w - 8f - lw;
            g.round(lx, y + 7f, lw, 15f, 4f, Colors.withAlpha(Colors.BONE, 0.07f * hv));
            int lc = Colors.lerp(Colors.DUST, Colors.BONE, hv);
            Icons.draw(g, Icon.UNLOCK, lx + 9f, y + 14.5f, 9f, lc);
            Txt.draw(g, lockLabel, lx + 17f, y + 14.5f - Txt.height(g, Txt.SMALL) / 2f, Txt.SMALL, lc, Weight.MEDIUM);
            ui.click(lockId, lx, y + 7f, lw, 15f, () -> openPopover(lockPopover));

            Difficulty current = minecraft.level.getDifficulty();
            String[] labels = new String[Difficulty.values().length];
            for (Difficulty d : Difficulty.values()) {
                labels[d.ordinal()] = difficultyName(d);
            }
            W.segmented(ui, g, "pause#difficulty_seg", x + 10f, y + 32f, w - 20f, 22f, labels, current.ordinal(), i -> {
                if (minecraft.level != null && i != minecraft.level.getDifficulty().ordinal() && minecraft.getConnection() != null) {
                    minecraft.getConnection().send(new ServerboundChangeDifficultyPacket(Difficulty.byId(i)));
                }
            });
        }
    }

    /** Confirmation before the difficulty of this world is locked for good. */
    private final class LockPopover implements Popover {
        @Override
        public float[] bounds(float screenW, float screenH) {
            float w = 300f;
            float h = 118f;
            return new float[]{SHEET_W + 8f, Math.max(8f, difficultyY - 60f), w, h};
        }

        @Override
        public void render(Gfx g, Ui ui, float x, float y, float w, float h) {
            W.popover(g, x, y, w, h);
            Difficulty d = minecraft.level != null ? minecraft.level.getDifficulty() : Difficulty.NORMAL;
            Txt.drawBold(g, Txt.tr("phase-core.settings.difficulty_lock.title"), x + 16f, y + 16f, Txt.BODY, Colors.BONE);
            List<String> lines = Txt.wrap(g, Txt.tr("phase-core.settings.difficulty_lock.body", difficultyName(d)), Txt.SMALL, w - 32f, 3);
            float ly = y + 32f;
            for (String line : lines) {
                Txt.draw(g, line, x + 16f, ly, Txt.SMALL, Colors.DUST);
                ly += 11f;
            }
            float bw = 120f;
            float byy = y + h - 16f - W.BUTTON_H;
            W.primary(ui, g, "pause#lock_yes", x + w - 16f - bw, byy, bw, W.BUTTON_H,
                    Txt.tr("phase-core.settings.difficulty_lock.confirm"), Icon.LOCK, true, () -> {
                        if (minecraft.getConnection() != null) {
                            minecraft.getConnection().send(new ServerboundLockDifficultyPacket(true));
                        }
                        closePopover();
                    });
            W.secondary(ui, g, "pause#lock_no", x + w - 16f - bw * 2f - 8f, byy, bw, W.BUTTON_H,
                    Txt.tr("phase-core.settings.difficulty_lock.cancel"), null, true, PauseScreen.this::closePopover);
        }
    }

    // ---- keys and leaving -----------------------------------------------------------------------

    @Override
    protected boolean onKey(int keyCode, int scanCode, int modifiers) {
        // key bindings do not fire while a screen is open, so the Pult key is handled here
        if (Keys.matches(PhaseKeys.modules, keyCode, scanCode)) {
            minecraft.setScreen(new ModulesScreen(this));
            return true;
        }
        return false;
    }

    private void leave() {
        GameCompat.leaveWorld(minecraft);
        minecraft.setScreen(new TitleScreen());
    }
}
