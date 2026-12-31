package dev.phasecore.module.impl.hud;

import dev.phasecore.config.HudPosition;
import dev.phasecore.hud.HudModule;
import dev.phasecore.hud.ValueElement;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.impl.ChatModule;
import dev.phasecore.module.setting.BoolSetting;
import net.minecraft.client.Minecraft;

import java.time.ZoneId;

/** The time on this computer and, when wanted, how long the game has been running. */
public final class ClockModule extends HudModule {
    /** In the right corner, under the two rows of effect icons the game draws there. */
    static final HudPosition PLACE = new HudPosition(1f, 0f, -4, 54);
    private static final long STARTED = System.nanoTime();

    private final BoolSetting seconds = add(new BoolSetting("clock_seconds", false));
    private final BoolSetting played = add(new BoolSetting("clock_played", false));

    public ClockModule() {
        super(ModuleIds.CLOCK, false);
        addPlate();
        hud(new Element());
    }

    /** Hours and minutes of a stretch of time: "0:07", "12:30". */
    static String span(long seconds) {
        long minutes = Math.max(0, seconds) / 60;
        return minutes / 60 + (minutes % 60 < 10 ? ":0" : ":") + minutes % 60;
    }

    private final class Element extends ValueElement {
        private long shown = Long.MIN_VALUE;
        private boolean withSeconds;
        private boolean withPlayed;
        private String text = "";

        Element() {
            super(ModuleIds.CLOCK, ClockModule.this, ClockModule.this.style, PLACE, null);
        }

        @Override
        protected String value(Minecraft client, boolean preview) {
            long now = System.currentTimeMillis();
            if (now / 1000 != shown || withSeconds != seconds.on() || withPlayed != played.on()) {
                shown = now / 1000;
                withSeconds = seconds.on();
                withPlayed = played.on();
                text = ChatModule.clock(now, withSeconds, ZoneId.systemDefault())
                        + (withPlayed ? " · " + span((System.nanoTime() - STARTED) / 1_000_000_000L) : "");
            }
            return text;
        }
    }
}
