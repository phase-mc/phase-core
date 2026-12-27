package dev.phasecore.module.impl.hud;

import dev.phasecore.config.HudPosition;
import dev.phasecore.hud.HudElement;
import dev.phasecore.hud.HudModule;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;

/** Latency to the server from the player list, with a quality dot. */
public final class PingModule extends HudModule {
    /** Under the FPS. */
    static final HudPosition PLACE = new HudPosition(0f, 0f, 4, 22);
    private final BoolSetting hideSingleplayer = add(new BoolSetting("hide_singleplayer", true));

    public PingModule() {
        super(ModuleIds.PING, true);
        addPlate();
        hud(new Element());
    }

    private static int latency(Minecraft client) {
        if (client.player == null || client.isLocalServer()) {
            return -1;
        }
        ClientPacketListener handler = client.getConnection();
        if (handler == null) {
            return -1;
        }
        PlayerInfo entry = handler.getPlayerInfo(client.player.getUUID());
        return entry == null ? -1 : entry.getLatency();
    }

    private final class Element extends HudElement {
        private int ms = Integer.MIN_VALUE;
        private String value = "";
        private int epoch = -1;
        private String label = "";
        private float valueW;
        private float labelW;

        Element() {
            super(ModuleIds.PING, PingModule.this, PingModule.this.style, PLACE);
        }

        @Override
        protected boolean hasContent(Minecraft client) {
            return !(hideSingleplayer.on() && client.isLocalServer());
        }

        @Override
        public void update(Minecraft client, boolean preview) {
            int now = preview && client.player == null ? 42 : latency(client);
            if (now != ms || epoch != Txt.epoch()) {
                epoch = Txt.epoch();
                ms = now;
                value = now < 0 ? "—" : Txt.tr("phase-core.hud.ms_value", now);
                label = Txt.tr("phase-core.hud.ping");
                valueW = Txt.measureMono(value, 1f, Weight.SEMIBOLD);
                labelW = Txt.measure(label, 1f);
            }
        }

        @Override
        public float width() {
            return 10 + 7 + labelW + 4 + valueW;
        }

        @Override
        public float height() {
            return 16;
        }

        @Override
        public void render(Gfx g, Minecraft client, boolean preview) {
            style.plate(g, width(), height());
            int dot = ms < 0 ? Colors.ASH : ms < 80 ? Colors.OK : ms < 150 ? Colors.WARN : Colors.DANGER;
            g.circle(8, 8, 2f, dot);
            boolean sh = style.textShadow();
            Txt.draw(g, label, 12, 4.5f, 1f, Colors.DUST, sh);
            Txt.mono(g, value, 12 + labelW + 4, 4.5f, 1f, Colors.BONE, Weight.SEMIBOLD, sh);
        }
    }
}
