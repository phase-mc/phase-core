package dev.phasecore.waypoint;

import dev.phasecore.ui.core.Colors;

/** A place the player marked: a block of one dimension with a name and a colour. */
public record Waypoint(String name, int x, int y, int z, String dimension, int color, boolean visible, long created) {
    public static final int MAX_NAME = 32;
    /** Farther than any world border. */
    static final int LIMIT = 30_000_000;
    /** Colours told apart at a glance; the red one is left to the place of death. */
    private static final int[] PALETTE = {Colors.SUN, Colors.ICE, Colors.MINT, Colors.CORAL, Colors.BONE};

    public static int[] palette() {
        return PALETTE.clone();
    }

    public Waypoint withName(String value) {
        return new Waypoint(value, x, y, z, dimension, color, visible, created);
    }

    public Waypoint withColor(int value) {
        return new Waypoint(name, x, y, z, dimension, value, visible, created);
    }

    public Waypoint withVisible(boolean value) {
        return new Waypoint(name, x, y, z, dimension, color, value, created);
    }

    /** The name without control characters and outer spaces, cut to {@link #MAX_NAME}; null when nothing is left. */
    public static String cleanName(String raw) {
        if (raw == null) {
            return null;
        }
        StringBuilder b = new StringBuilder();
        raw.codePoints().filter(c -> !Character.isISOControl(c) && c != '§' && Character.getType(c) != Character.SURROGATE)
                .forEach(b::appendCodePoint);
        String s = b.toString().strip();
        if (s.codePointCount(0, s.length()) > MAX_NAME) {
            s = s.substring(0, s.offsetByCodePoints(0, MAX_NAME)).strip();
        }
        return s.isEmpty() ? null : s;
    }

    static boolean inWorld(int x, int y, int z) {
        return Math.abs((long) x) <= LIMIT && Math.abs((long) y) <= LIMIT && Math.abs((long) z) <= LIMIT;
    }

    /** Whole metres between a block and a point. */
    public static int distance(int x, int y, int z, double px, double py, double pz) {
        double dx = x + 0.5 - px;
        double dy = y - py;
        double dz = z + 0.5 - pz;
        return (int) Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz));
    }
}
