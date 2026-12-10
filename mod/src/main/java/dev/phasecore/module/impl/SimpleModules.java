package dev.phasecore.module.impl;

import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.module.setting.Setting;
import dev.phasecore.ui.core.Motion;

/** Modules whose work is done by a mixin reading their state. */
public final class SimpleModules {
    private SimpleModules() {
    }

    /** Full brightness through the lightmap gamma, so there is no night-vision flicker. */
    public static final class Fullbright extends Module {
        public Fullbright() {
            super(ModuleIds.FULLBRIGHT, ModuleCategory.WORLD, false);
        }
    }

    /**
     * Time of day and weather of the picture: a fixed hour, the local clock, or the day running at another pace. What
     * the game itself decides by the weather stays with the server, and nothing is ever sent to it.
     */
    public static final class Atmosphere extends Module {
        public final ChoiceSetting time = add(new ChoiceSetting("time", "day", "server", "day", "sunset", "night", "custom", "real", "speed"));
        public final FloatSetting custom = add(new FloatSetting("custom_time", 6000f, 0f, 23750f, 250f,
                FloatSetting.Format.TIME_OF_DAY));
        public final FloatSetting speed = add(new FloatSetting("time_speed", 4f, 0f, 24f, 0.5f, FloatSetting.Format.MULTIPLIER));
        public final ChoiceSetting weather = add(new ChoiceSetting("weather", "server", "server", "clear", "rain", "thunder", "snow"));

        /** Where the running day started: its ticks and the moment, on the monotonic clock. */
        private double anchorTicks = Double.NaN;
        private double anchorMillis;
        private float speedUsed;
        private long zoneAt = Long.MIN_VALUE;
        private int zoneOffset;

        public Atmosphere() {
            super(ModuleIds.TIME_CHANGER, ModuleCategory.WORLD, false);
            custom.visibleWhen(() -> time.is("custom"));
            speed.visibleWhen(() -> time.is("speed"));
        }

        /** Time to show, keeping the server's day count so the moon phase stays right. */
        public long timeOfDay(long serverTime) {
            if (time.is("server")) {
                return serverTime;
            }
            long epoch = time.is("real") ? System.currentTimeMillis() : 0L;
            return timeOfDay(serverTime, Motion.millis(), epoch, time.is("real") ? zone(epoch) : 0);
        }

        /** The same with the clocks given, for tests. */
        public long timeOfDay(long serverTime, double nowMillis, long epochMillis, int zoneOffsetMillis) {
            return switch (time.get()) {
                case "server" -> serverTime;
                case "real" -> TimeMath.fixed(serverTime, TimeMath.real(epochMillis, zoneOffsetMillis));
                case "speed" -> {
                    if (Double.isNaN(anchorTicks)) {
                        anchorTicks = Math.floorMod(serverTime, TimeMath.DAY);
                        anchorMillis = nowMillis;
                        speedUsed = speed.value();
                    }
                    yield TimeMath.keepDay(serverTime, (long) Math.floor(TimeMath.speed(anchorTicks, anchorMillis, nowMillis, speedUsed)));
                }
                case "sunset" -> TimeMath.fixed(serverTime, 12600L);
                case "night" -> TimeMath.fixed(serverTime, 18000L);
                case "custom" -> TimeMath.fixed(serverTime, (long) custom.value());
                default -> TimeMath.fixed(serverTime, 6000L);
            };
        }

        /** The offset of the local zone, asked once a minute (asking allocates). */
        private int zone(long epoch) {
            if (epoch - zoneAt > 60_000L || epoch < zoneAt) {
                zoneAt = epoch;
                zoneOffset = java.util.TimeZone.getDefault().getOffset(epoch);
            }
            return zoneOffset;
        }

        @Override
        protected void onSettingChanged(Setting<?> setting) {
            if (setting == time) {
                anchorTicks = Double.NaN;
            } else if (setting == speed && !Double.isNaN(anchorTicks)) {
                // a new pace goes on from the hour shown now, without a jump
                double now = Motion.millis();
                anchorTicks = TimeMath.speed(anchorTicks, anchorMillis, now, speedUsed);
                anchorMillis = now;
                speedUsed = speed.value();
            }
        }

        @Override
        protected void onEnable() {
            anchorTicks = Double.NaN;
        }

        /** Strength of the rain to draw, from the server's one. */
        public float rain(float server) {
            return switch (weather.get()) {
                case "server" -> server;
                case "clear" -> 0f;
                default -> 1f;
            };
        }

        public float thunder(float server) {
            return weather.is("server") ? server : weather.is("thunder") ? 1f : 0f;
        }

        /** Rain falls as snow where the biome has any precipitation. */
        public boolean snow() {
            return weather.is("snow");
        }
    }

    /** Caps the frame rate while the window is in the background or minimised. */
    public static final class QuietBackground extends Module {
        public final FloatSetting unfocused = add(new FloatSetting("unfocused_fps", 30f, 5f, 60f, 5f, FloatSetting.Format.INTEGER));

        public QuietBackground() {
            super(ModuleIds.QUIET_BACKGROUND, ModuleCategory.UTILITIES, true);
        }
    }

    /** Nothing in the way of the view: every overlay of the first-person screen has its own switch. */
    public static final class CleanView extends Module {
        public final BoolSetting hurtTilt = add(new BoolSetting("hide_hurt_tilt", true));
        public final BoolSetting lowFire = add(new BoolSetting("low_fire", true));
        public final FloatSetting fireOffset = add(new FloatSetting("fire_offset", 0.3f, 0.1f, 0.6f, 0.05f,
                FloatSetting.Format.PERCENT));
        public final BoolSetting safeFire = add(new BoolSetting("hide_safe_fire", true));
        public final BoolSetting vignette = add(new BoolSetting("hide_vignette", true));
        public final BoolSetting pumpkin = add(new BoolSetting("hide_pumpkin", false));
        public final BoolSetting water = add(new BoolSetting("hide_water", false));
        public final BoolSetting portal = add(new BoolSetting("hide_portal", false));
        public final BoolSetting totem = add(new BoolSetting("hide_totem", false));

        public CleanView() {
            super(ModuleIds.CLEAN_VIEW, ModuleCategory.CHARACTER, false);
            fireOffset.visibleWhen(lowFire::on);
        }
    }

    /** Screens open without transitions and menus skip the blur pass. */
    public static final class FastScreens extends Module {
        public final BoolSetting noBlur = add(new BoolSetting("no_blur", true));

        public FastScreens() {
            super(ModuleIds.FAST_SCREENS, ModuleCategory.UTILITIES, false);
        }

        @Override
        protected void onEnable() {
            Motion.setInstant(true);
        }

        @Override
        protected void onDisable() {
            Motion.setInstant(false);
        }
    }
}
