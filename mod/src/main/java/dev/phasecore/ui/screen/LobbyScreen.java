package dev.phasecore.ui.screen;

import dev.phasecore.PhaseCoreClient;
import dev.phasecore.PhaseKeys;
import dev.phasecore.compat.GameCompat;
import dev.phasecore.compat.Keys;
import dev.phasecore.config.PhaseConfig;
import dev.phasecore.lan.LanStatus;
import dev.phasecore.skin.LocalSkin;
import dev.phasecore.sync.LanguageSync;
import dev.phasecore.sync.LauncherSync;
import dev.phasecore.ui.KeyLabels;
import dev.phasecore.ui.W;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.render.Brand;
import dev.phasecore.ui.render.Controls;
import dev.phasecore.ui.render.FontTiers.Family;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Icons;
import dev.phasecore.ui.render.Icons.Icon;
import dev.phasecore.ui.render.MoonPhase;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.storage.LevelSummary;
import org.lwjgl.glfw.GLFW;

import java.util.Optional;

/**
 * The lobby «Horizon» in place of the vanilla title screen: the sky or the panorama under a night veil, the arc of
 * the horizon with a warm lit rim, the mark at the top, the «Continue» card (the last world or server, straight in),
 * three tiles (singleplayer, multiplayer, Phase LAN) and one row of links. No big player here: the wardrobe opens
 * from the name at the bottom.
 */
public final class LobbyScreen extends PhaseScreen {
    private static final float CARD_W = 320f;
    private static final float CARD_H = 75f;
    private static final float CARD_R = 9f;
    /** World icons are 64 texels: one texel per unit keeps them whole pixels at every scale. */
    private static final float THUMB = 64f;
    private static final float TILE_W = 125f;
    private static final float TILE_H = 58f;
    private static final float TILE_GAP = 8f;
    private static final float TILE_R = 7f;
    private static final float LINK_H = 15f;
    /** Columns of the horizon disc. */
    private static final int ARC = 64;

    private final QuickPlay quick = new QuickPlay();
    private boolean loaded;
    private final float[] arcX = new float[ARC + 1];
    private final float[] arcY = new float[ARC + 1];
    private final float[] arcUp = new float[ARC + 1];
    private final Runnable openSingle = () -> minecraft.setScreen(new SelectWorldScreen(this));
    private final Runnable openMulti = () -> minecraft.setScreen(new JoinMultiplayerScreen(this));
    private final Runnable openLan = () -> minecraft.setScreen(new NetworkScreen(this));
    private final Runnable openPult = () -> minecraft.setScreen(new ModulesScreen(this));
    private final Runnable openSettings = () -> minecraft.setScreen(new OptionsScreen(this, minecraft.options));
    private final Runnable openWardrobe = () -> minecraft.setScreen(new WardrobeScreen(this));
    private final Runnable switchLanguage = () -> LanguageSync.choose(minecraft, ru() ? LauncherSync.EN : LauncherSync.RU);
    private final Runnable quit = () -> minecraft.stop();
    private final Runnable continueNow = this::continueNow;

    public LobbyScreen() {
        super(Component.translatable("phase-core.name"), null);
    }

    @Override
    protected void init() {
        super.init();
        if (!loaded) {
            quick.load();
            loaded = true;
        }
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public void removed() {
        super.removed();
        quick.close();
        loaded = false;
    }

    @Override
    public void tick() {
        quick.tick();
    }

    private static PhaseConfig.Lobby prefs() {
        return PhaseCoreClient.get().config().data().lobby;
    }

    private boolean ru() {
        return LauncherSync.RU.equals(LanguageSync.currentSyncLanguage(minecraft));
    }

    // ---- backdrop -------------------------------------------------------------------------------

    private float horizonY() {
        return uh * 0.755f;
    }

    @Override
    protected void renderBackdrop(GuiGraphics context, Gfx g, float delta) {
        renderSky(context, g, delta, 0f);
        // night veil, as on the mockup: lighter in the middle, deep under the content and the horizon
        float a = uh * 0.4f;
        float b = uh * 0.7f;
        g.gradientV(0, 0, uw, a, Colors.withAlpha(Colors.NIGHT, 0.55f), Colors.withAlpha(Colors.NIGHT, 0.35f));
        g.gradientV(0, a, uw, b - a, Colors.withAlpha(Colors.NIGHT, 0.35f), Colors.withAlpha(Colors.NIGHT, 0.7f));
        g.rect(0, b, uw, uh - b, Colors.withAlpha(Colors.NIGHT, 0.7f));
        horizon(g);
    }

    /**
     * The horizon: a disc far larger than the screen whose top runs across the lower part, lit from behind by
     * the accent: two soft glows above it, a graphite fill that darkens away from the apex and a thin warm rim.
     */
    private void horizon(Gfx g) {
        float r = uw * 1.0625f;
        float cx = uw / 2f;
        float apex = horizonY();
        float cy = apex + r;
        for (int i = 0; i <= ARC; i++) {
            float x = uw * i / ARC;
            float dx = x - cx;
            arcX[i] = x;
            arcY[i] = cy - (float) Math.sqrt(Math.max(0f, r * r - dx * dx));
        }
        int accent = ThemeAccent.current();
        int clear = accent & 0x00FFFFFF;
        // the wide glow, then the near one
        for (int i = 0; i <= ARC; i++) {
            arcUp[i] = arcY[i] - 140f;
        }
        g.strip(arcX, arcUp, arcX, arcY, ARC + 1, clear, Colors.withAlpha(accent, 0.075f));
        for (int i = 0; i <= ARC; i++) {
            arcUp[i] = arcY[i] - 34f;
        }
        g.strip(arcX, arcUp, arcX, arcY, ARC + 1, clear, Colors.withAlpha(accent, 0.15f));
        // the disc: a radial gradient centred just under the apex, column by column
        float gx = cx;
        float gy = apex + 0.04f * r;
        float reach = 2.2f * r;
        float[] xs = new float[2];
        float[] tops = new float[2];
        float[] bottoms = {uh, uh};
        for (int i = 0; i < ARC; i++) {
            float xm = (arcX[i] + arcX[i + 1]) / 2f;
            float ym = (arcY[i] + arcY[i + 1]) / 2f;
            int top = disc(dist(xm - gx, ym - gy) / reach);
            int bottom = disc(dist(xm - gx, uh - gy) / reach);
            xs[0] = arcX[i];
            xs[1] = arcX[i + 1];
            tops[0] = arcY[i];
            tops[1] = arcY[i + 1];
            g.strip(xs, tops, xs, bottoms, 2, top, bottom);
        }
        // the lit edge: one physical pixel, warm, a little lighter than the accent
        float px = g.px();
        for (int i = 0; i <= ARC; i++) {
            arcUp[i] = arcY[i] - px;
        }
        int rim = Colors.withAlpha(Colors.lerp(accent, Colors.BONE, 0.45f), 0.7f);
        g.strip(arcX, arcUp, arcX, arcY, ARC + 1, rim, rim);
    }

    private static float dist(float dx, float dy) {
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    /** Colour of the disc at a share of the gradient reach: #1B1A1C at the apex, #0E0E10 at 14 %, night at 40 %. */
    private static int disc(float t) {
        if (t < 0.14f) {
            return Colors.lerp(0xFF1B1A1C, 0xFF0E0E10, t / 0.14f);
        }
        if (t < 0.40f) {
            return Colors.lerp(0xFF0E0E10, Colors.NIGHT, (t - 0.14f) / 0.26f);
        }
        return Colors.NIGHT;
    }

    // ---- content --------------------------------------------------------------------------------

    @Override
    protected void renderUi(Gfx g, float mx, float my, float delta) {
        float brandSize = 1.2f;
        float brandCy = g.snap(Math.max(22f, uh * 0.079f));
        float bw = Brand.lockupWidth(g, brandSize);
        Brand.lockup(g, g.snap((uw - bw) / 2f), brandCy, brandSize);

        boolean card = prefs().quickPlay && (quick.world() != null || quick.server() != null);
        float tilesW = TILE_W * 3 + TILE_GAP * 2;
        float block = (card ? CARD_H + 16f : 0f) + TILE_H + 18f + LINK_H;
        float top = brandCy + 20f;
        float bottom = horizonY() - 16f;
        float y = g.snap(top + Math.max(0f, (bottom - top - block) * 0.42f));
        if (card) {
            continueCard(g, g.snap((uw - CARD_W) / 2f), y);
            y += CARD_H + 16f;
        }
        float tx = g.snap((uw - tilesW) / 2f);
        tiles(g, tx, y);
        y += TILE_H + 18f;
        links(g, y);
        footer(g);
    }

    // ---- continue -------------------------------------------------------------------------------

    private void continueNow() {
        LevelSummary world = quick.world();
        ServerData server = quick.server();
        if (world != null) {
            quick.play(this, world);
        } else if (server != null) {
            quick.connect(this, server);
        }
    }

    private void continueCard(Gfx g, float x, float y) {
        LevelSummary world = quick.world();
        ServerData server = quick.server();
        String id = "lobby#continue";
        float hv = ui.hover(id);
        int accent = ThemeAccent.current();
        // the card rises a little under the pointer; it is hit where it rests, so the edge never flickers
        ui.click(id, x, y, CARD_W, CARD_H, continueNow);
        y = g.snap(y - hv);
        g.shadow(x, y, CARD_W, CARD_H, CARD_R, 6f, 18f, 6f, 26f, Colors.withAlpha(0xFF000000, 0.32f));
        g.round(x, y, CARD_W, CARD_H, CARD_R, Colors.withAlpha(Colors.SURFACE_1, 0.70f + 0.12f * hv));
        g.rim(x, y, CARD_W, CARD_H, CARD_R, accent);

        // the world or server icon, one texel per unit
        float inset = (CARD_H - THUMB) / 2f;
        float ix = g.snap(x + inset);
        float iy = g.snap(y + inset);
        ResourceLocation icon = world != null ? quick.worldIcon() : quick.serverIcon();
        if (icon != null) {
            int side = world != null ? quick.worldIconSide() : 64;
            g.texture(icon, ix, iy, THUMB, THUMB, 0, 0, side, side, side, side);
        } else {
            g.round(ix, iy, THUMB, THUMB, 5f, Colors.SURFACE_2);
            g.moonPhase(ix + THUMB / 2f, iy + THUMB / 2f, 14f, MoonPhase.MARK, false, Colors.withAlpha(Colors.BONE, 0.85f),
                    Colors.MARK_DARK);
        }
        g.stroke(ix, iy, THUMB, THUMB, 0f, g.px(), Colors.LINE);

        float tx = ix + THUMB + 14f;
        float tw = x + CARD_W - 14f - tx;
        float labelSize = 0.79f;
        float nameSize = 1.6f;
        float bh = 20f;
        float labelH = Txt.height(g, labelSize, Family.MONO);
        float nameH = Txt.height(g, nameSize, Family.DISPLAY);
        float content = labelH + 7f + nameH + 9f + bh;
        float cy = g.snap(y + (CARD_H - content) / 2f);
        Txt.caps(g, Txt.tr("phase-core.lobby.continue"), tx, cy, labelSize, Colors.ASH);
        cy += labelH + 7f;
        String name = world != null ? world.getLevelName() : server.name;
        Txt.draw(g, Family.DISPLAY, Txt.fit(g, Family.DISPLAY, name, nameSize, tw, Weight.SEMIBOLD), tx, cy, nameSize,
                Colors.BONE, Weight.SEMIBOLD, false);
        cy += nameH + 9f;

        // the one main action of the lobby, in the accent; the whole card does the same
        String action = Txt.tr(world != null ? "phase-core.lobby.enter_world" : "phase-core.lobby.connect");
        float aw = Txt.width(g, action, Txt.BODY, Weight.SEMIBOLD);
        float bw = 9f + 8f + 4f + aw + 9f;
        float bx = tx;
        float by = g.snap(cy);
        int text = Controls.primary(g, bx, by, bw, bh, 5f, hv);
        float mcy = by + bh / 2f;
        g.moonPhase(bx + 9f + 4f, mcy, 4f, MoonPhase.MARK, false, text, Colors.withAlpha(text, 0.22f));
        Txt.draw(g, action, bx + 9f + 8f + 4f, by + (bh - Txt.height(g, Txt.BODY)) / 2f, Txt.BODY, text, Weight.SEMIBOLD);

        float mx = bx + bw + 9f;
        float room = x + CARD_W - 14f - mx;
        float my = by + (bh - Txt.height(g, Txt.SMALL)) / 2f;
        if (world != null) {
            String meta = worldMeta(world);
            Txt.draw(g, Txt.fit(g, meta, Txt.SMALL, room), mx, my, Txt.SMALL, Colors.DUST);
        } else {
            ServerLine line = serverLine(server);
            g.circle(mx + 2.2f, mcy, 2.2f, line.dot());
            Txt.draw(g, Txt.fit(g, line.text(), Txt.SMALL, room - 8f), mx + 8f, my, Txt.SMALL, Colors.DUST);
        }
    }

    private String worldMeta(LevelSummary world) {
        long day = quick.worldDay();
        long last = world.getLastPlayed();
        String when = last > 0 ? QuickPlay.ago(last) : "";
        if (day > 0) {
            String d = Txt.tr("phase-core.lobby.world_day", day);
            return when.isEmpty() ? d : d + " · " + when;
        }
        String mode = world.isHardcore() ? Txt.tr("selectWorld.gameMode.hardcore") : Txt.tr("gameMode." + world.getGameMode().getName());
        return when.isEmpty() ? mode : mode + " · " + when;
    }

    private record ServerLine(String text, int dot) {
    }

    private static ServerLine serverLine(ServerData info) {
        return switch (info.state()) {
            case SUCCESSFUL -> new ServerLine(Txt.tr("phase-core.qp.server_online",
                    info.players != null ? info.players.online() : 0, info.ping), Colors.OK);
            case INCOMPATIBLE -> new ServerLine(Txt.tr("phase-core.qp.server_incompatible", info.version.getString()), Colors.CORAL);
            case UNREACHABLE -> new ServerLine(Txt.tr("phase-core.qp.server_offline"), Colors.DANGER);
            default -> new ServerLine(Txt.tr("phase-core.qp.server_pinging"), Colors.ASH);
        };
    }

    // ---- tiles ----------------------------------------------------------------------------------

    private void tiles(Gfx g, float x, float y) {
        boolean ru = QuickPlay.russian();
        int worlds = quick.totalWorlds();
        String single = worlds < 0 ? Txt.tr("phase-core.lobby.loading") : worlds == 0 ? Txt.tr("phase-core.lobby.no_worlds")
                : Txt.tr("phase-core.lobby.worlds." + LobbyRules.plural(ru, worlds), worlds);
        tile(g, "lobby#single", x, y, Icon.CUBE, Txt.tr("phase-core.lobby.single"), single, 0, openSingle);
        int servers = quick.totalServers();
        String multi = servers == 0 ? Txt.tr("phase-core.lobby.no_servers")
                : Txt.tr("phase-core.lobby.servers." + LobbyRules.plural(ru, servers), servers);
        tile(g, "lobby#multi", x + TILE_W + TILE_GAP, y, Icon.GLOBE, Txt.tr("phase-core.lobby.multi"), multi, 0, openMulti);
        String lan;
        int dot;
        if (!prefs().lanStatus) {
            lan = Txt.tr("phase-core.lobby.lan_hint");
            dot = 0;
        } else {
            Optional<String> companion = LanStatus.companionVersion();
            LanStatus.Desktop desktop = LanStatus.desktop();
            if (companion.isPresent()) {
                lan = Txt.tr("phase-core.lobby.companion_on");
                dot = Colors.OK;
            } else if (desktop == LanStatus.Desktop.RUNNING) {
                lan = Txt.tr("phase-core.lobby.desktop_on");
                dot = Colors.OK;
            } else {
                // no bridge to play with friends: said plainly, the tile still opens what is missing and how to get it
                lan = Txt.tr(switch (desktop) {
                    case STOPPED -> "phase-core.lobby.lan_stopped";
                    case UNKNOWN -> "phase-core.lobby.lan_checking";
                    default -> "phase-core.lobby.lan_unavailable";
                });
                dot = Colors.ASH;
            }
        }
        tile(g, "lobby#lan", x + (TILE_W + TILE_GAP) * 2, y, Icon.PEOPLE, "Phase LAN", lan, dot, openLan);
    }

    private void tile(Gfx g, String id, float x, float y, Icon icon, String title, String sub, int dot, Runnable action) {
        float hv = ui.hover(id);
        ui.click(id, x, y, TILE_W, TILE_H, action);
        y = g.snap(y - hv);
        g.round(x, y, TILE_W, TILE_H, TILE_R, Colors.withAlpha(Colors.lerp(Colors.SURFACE_1, Colors.SURFACE_2, hv), 0.62f + 0.14f * hv));
        g.rim(x, y, TILE_W, TILE_H, TILE_R, ThemeAccent.current());
        float pad = 10f;
        float iy = y + 9f + 5.5f;
        Icons.draw(g, icon, x + pad + 5.5f, iy, 11f, Colors.BONE);
        if (dot != 0) {
            W.dot(g, x + pad + 11f + 6f, iy, dot, false);
        }
        float subH = Txt.height(g, Txt.SMALL);
        float titleSize = 1.14f;
        float titleH = Txt.height(g, titleSize);
        float sy = y + TILE_H - 9f - subH;
        float ty = sy - 6f - titleH;
        Txt.draw(g, Txt.fit(g, title, titleSize, TILE_W - pad * 2f, Weight.SEMIBOLD), x + pad, ty, titleSize, Colors.BONE,
                Weight.SEMIBOLD);
        Txt.draw(g, Txt.fit(g, sub, Txt.SMALL, TILE_W - pad * 2f), x + pad, sy, Txt.SMALL, Colors.DUST);
    }

    // ---- links and footer -----------------------------------------------------------------------

    private void links(Gfx g, float y) {
        String pult = Txt.tr("phase-core.lobby.link.pult");
        String key = KeyLabels.of(PhaseKeys.modules);
        String settings = Txt.tr("phase-core.lobby.link.settings");
        String language = Txt.tr("phase-core.lobby.link.language", ru() ? "RU" : "EN");
        String quitLabel = Txt.tr("phase-core.lobby.link.quit");
        float keySize = 0.79f;
        float pad = 7f;
        float gap = 3f;
        float pw = Txt.width(g, pult, Txt.BODY) + 5f + Txt.monoWidth(g, key, keySize) + pad * 2f;
        float sw = Txt.width(g, settings, Txt.BODY) + pad * 2f;
        float lw = Txt.width(g, language, Txt.BODY) + pad * 2f;
        float qw = Txt.width(g, quitLabel, Txt.BODY) + pad * 2f;
        float x = g.snap((uw - (pw + sw + lw + qw + gap * 3f)) / 2f);
        x = link(g, "lobby#pult", x, y, pw, pult, key, keySize, openPult) + gap;
        x = link(g, "lobby#settings", x, y, sw, settings, null, 0f, openSettings) + gap;
        x = link(g, "lobby#language", x, y, lw, language, null, 0f, switchLanguage) + gap;
        link(g, "lobby#quit", x, y, qw, quitLabel, null, 0f, quit);
    }

    private float link(Gfx g, String id, float x, float y, float w, String label, String key, float keySize, Runnable action) {
        float hv = ui.hover(id);
        g.round(x, y, w, LINK_H, 4f, Colors.withAlpha(Colors.BONE, 0.07f * hv));
        float ty = y + (LINK_H - Txt.height(g, Txt.BODY)) / 2f;
        Txt.draw(g, label, x + 7f, ty, Txt.BODY, Colors.lerp(Colors.DUST, Colors.BONE, hv));
        if (key != null) {
            float kx = x + 7f + Txt.width(g, label, Txt.BODY) + 5f;
            Txt.mono(g, key, kx, y + (LINK_H - Txt.height(g, keySize, Family.MONO)) / 2f, keySize, Colors.ASH);
        }
        ui.click(id, x, y, w, LINK_H, action);
        return x + w;
    }

    /** The player on the left (opens the wardrobe), versions on the right. */
    private void footer(Gfx g) {
        float side = Math.max(16f, Math.min(32f, uw * 0.04f));
        float cy = g.snap(uh - Math.max(14f, uh * 0.044f) - 6f);
        String nick = minecraft.getUser().getName();
        boolean offline = GameCompat.offline(minecraft);
        String note = offline ? Txt.tr("phase-core.lobby.offline") : "";
        float head = 12f;
        float nw = Txt.width(g, nick, Txt.SMALL, Weight.SEMIBOLD);
        float ow = note.isEmpty() ? 0f : 5f + Txt.width(g, note, Txt.SMALL);
        float w = 4f + head + 5f + nw + ow + 6f;
        float x = side - 4f;
        String id = "lobby#me";
        float hv = ui.hover(id);
        g.round(x, cy - 9f, w, 18f, 5f, Colors.withAlpha(Colors.BONE, 0.07f * hv));
        ResourceLocation skin = LocalSkin.get().skinTexture();
        float hx = x + 4f;
        float hy = g.snap(cy - head / 2f);
        g.texture(skin, hx, hy, head, head, 8, 8, 8, 8, 64, 64);
        g.texture(skin, hx, hy, head, head, 40, 8, 8, 8, 64, 64);
        float ty = cy - Txt.height(g, Txt.SMALL) / 2f;
        float tx = hx + head + 5f;
        Txt.draw(g, nick, tx, ty, Txt.SMALL, Colors.BONE, Weight.SEMIBOLD);
        if (!note.isEmpty()) {
            Txt.draw(g, note, tx + nw + 5f, ty, Txt.SMALL, Colors.DUST);
        }
        ui.click(id, x, cy - 9f, w, 18f, openWardrobe);

        String version = "Phase Core " + PhaseCoreClient.version() + " · Minecraft " + GameCompat.version();
        float vs = 0.82f;
        Txt.mono(g, version, uw - side - Txt.monoWidth(g, version, vs), cy - Txt.height(g, vs, Family.MONO) / 2f, vs, Colors.ASH);
    }

    @Override
    protected boolean onKey(int keyCode, int scanCode, int modifiers) {
        // key bindings do not fire while a screen is open, so the Pult key is handled here
        if (Keys.matches(PhaseKeys.modules, keyCode, scanCode)) {
            openPult.run();
            return true;
        }
        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && prefs().quickPlay) {
            continueNow();
            return true;
        }
        return false;
    }
}
