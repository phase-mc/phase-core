package dev.phasecore.ui.sky;

/** Backdrop themes of the Phase screens. Stored in config.json by id. */
public enum SkyTheme {
    /** Graphite night of the Regolith palette with a total eclipse. */
    ECLIPSE("eclipse", 0xFF070708, 0xFF0C0C0E, 0xFF1A1918, 0xFF0B0B0D, 0x1EEDE9E1, 0x00000000,
            0xFFEDE9E1, true, 0xFFF3F0EA, 0xFF111113, 0xFF0A0A0B),
    /** Cold ice-blue night with the moon. */
    MOON_ICE("moon_ice", 0xFF05080D, 0xFF0B1420, 0xFF1B3550, 0xFF070A0F, 0x389AD1FF, 0x0F9AD1FF,
            0xFFEDE9E1, false, 0xFFE6EEF5, 0xFF0D1824, 0xFF081019),
    /** Warm amber dusk with the moon. */
    DUSK("dusk", 0xFF0B0A0B, 0xFF1A1310, 0xFF4A2E1A, 0xFF0D0B0A, 0x3DF2B65A, 0x14FF8A70,
            0xFFF6E7C9, false, 0xFFF3EBDD, 0xFF1C1512, 0xFF100D0B),
    /** The game's own panorama, blurred and dimmed. */
    LIVE_WORLD("live_world", 0xFF0B0B0D, 0xFF0B0B0D, 0xFF0B0B0D, 0xFF0B0B0D, 0x00000000, 0x00000000,
            0xFFEDE9E1, false, 0xFFFFFFFF, 0xFF0B0B0D, 0xFF0B0B0D);

    public final String id;
    public final int top;
    public final int mid;
    public final int horizon;
    public final int ground;
    public final int glow;
    public final int glowWarm;
    public final int moon;
    /** A total eclipse: a dark disc with a bright ring instead of the moon in its phase. */
    public final boolean eclipse;
    public final int star;
    public final int ridgeFar;
    public final int ridgeNear;

    SkyTheme(String id, int top, int mid, int horizon, int ground, int glow, int glowWarm, int moon, boolean eclipse,
             int star, int ridgeFar, int ridgeNear) {
        this.id = id;
        this.top = top;
        this.mid = mid;
        this.horizon = horizon;
        this.ground = ground;
        this.glow = glow;
        this.glowWarm = glowWarm;
        this.moon = moon;
        this.eclipse = eclipse;
        this.star = star;
        this.ridgeFar = ridgeFar;
        this.ridgeNear = ridgeNear;
    }

    public String nameKey() {
        return "phase-core.theme." + id;
    }

    public boolean usesPanorama() {
        return this == LIVE_WORLD;
    }

    public SkyTheme next() {
        SkyTheme[] all = values();
        return all[(ordinal() + 1) % all.length];
    }

    public static SkyTheme byId(String id) {
        for (SkyTheme theme : values()) {
            if (theme.id.equals(id)) {
                return theme;
            }
        }
        return ECLIPSE;
    }
}
