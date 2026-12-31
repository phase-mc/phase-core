package dev.phasecore.module.impl.hud;

import dev.phasecore.config.HudPosition;
import dev.phasecore.hud.HudModule;
import dev.phasecore.hud.ValueElement;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

import java.util.Locale;

/** How fast the player moves, in blocks per second: on foot, in a boat, on wings. */
public final class SpeedModule extends HudModule {
    /** Under the clock. */
    static final HudPosition PLACE = new HudPosition(1f, 0f, -4, 72);
    private final BoolSetting vertical = add(new BoolSetting("speed_vertical", false));

    public SpeedModule() {
        super(ModuleIds.SPEED, false);
        addPlate();
        hud(new Element());
    }

    private final class Element extends ValueElement {
        private final SpeedMeter meter = new SpeedMeter();
        private LocalPlayer owner;
        private int tick = -1;
        private double shown = -1;
        private String text = "";

        Element() {
            super(ModuleIds.SPEED, SpeedModule.this, SpeedModule.this.style, PLACE, "phase-core.hud.blocks_per_second");
        }

        @Override
        protected String value(Minecraft client, boolean preview) {
            LocalPlayer player = client.player;
            double speed = preview && player == null ? 5.6 : 0;
            if (player != null) {
                if (player != owner) {
                    owner = player;
                    tick = -1;
                    meter.clear();
                }
                if (player.tickCount != tick) {
                    tick = player.tickCount;
                    meter.at(tick, player.getX(), player.getY(), player.getZ());
                }
                speed = meter.speed(vertical.on());
            } else {
                owner = null;
            }
            double rounded = Math.round(speed * 10) / 10.0;
            if (rounded != shown) {
                shown = rounded;
                text = String.format(Locale.ROOT, "%.1f", rounded);
            }
            return text;
        }
    }
}
