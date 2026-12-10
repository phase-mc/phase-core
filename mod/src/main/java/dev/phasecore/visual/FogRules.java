package dev.phasecore.visual;

/**
 * Which fogs «Туман и свет» may change. Fogs that protect or warn the player are never touched: blindness, darkness,
 * lava and powder snow; water only when the player allows it. The order of {@link #classify} is the game's own (see
 * BackgroundRenderer.applyFog): lava and powder snow first, then the status effects, then water, the thick fog of the
 * dimension or a boss, the sky and at last the open air.
 */
public final class FogRules {
    public enum Fog { AIR, THICK, SKY, WATER, LAVA, POWDER_SNOW, BLINDNESS, DARKNESS }

    /** Submersion of the camera, as the game knows it, without its classes. */
    public enum Medium { AIR, WATER, LAVA, POWDER_SNOW }

    private FogRules() {
    }

    public static Fog classify(Medium medium, boolean blind, boolean dark, boolean sky, boolean thick) {
        if (medium == Medium.LAVA) {
            return Fog.LAVA;
        }
        if (medium == Medium.POWDER_SNOW) {
            return Fog.POWDER_SNOW;
        }
        if (blind) {
            return Fog.BLINDNESS;
        }
        if (dark) {
            return Fog.DARKNESS;
        }
        if (medium == Medium.WATER) {
            return Fog.WATER;
        }
        if (thick) {
            return Fog.THICK;
        }
        return sky ? Fog.SKY : Fog.AIR;
    }

    /** Whether the distance of this fog may be moved. The sky keeps its own fog, or the horizon would break. */
    public static boolean distance(Fog fog, boolean waterAllowed) {
        return switch (fog) {
            case AIR, THICK -> true;
            case WATER -> waterAllowed;
            default -> false;
        };
    }

    /** Whether the colour of this fog may be tinted (the sky shares the colour of the air). */
    public static boolean color(Fog fog, boolean waterAllowed) {
        return switch (fog) {
            case AIR, THICK, SKY -> true;
            case WATER -> waterAllowed;
            default -> false;
        };
    }

    /** Fogs the module never changes, whatever the player allows. */
    public static boolean protective(Fog fog) {
        return fog == Fog.LAVA || fog == Fog.POWDER_SNOW || fog == Fog.BLINDNESS || fog == Fog.DARKNESS;
    }

    /** The brightness lift stays off while blindness or darkness is on, so both keep their full effect. */
    public static boolean lightAllowed(boolean blind, boolean dark) {
        return !blind && !dark;
    }

    /** Gamma for the lightmap: the player's own plus the lift (0..1 adds up to four steps of brightness). */
    public static double gamma(double own, float lift) {
        return lift <= 0f ? own : own + Math.min(1f, lift) * 4.0;
    }
}
